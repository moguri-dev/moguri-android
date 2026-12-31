package dev.moguri.android

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Where the app's own update stands. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState

    /** Newer, but not downloaded: the network may charge for data and nobody asked. */
    data class Available(val version: String) : UpdateState
    data class Downloading(val version: String) : UpdateState

    /** Downloaded and verified. [problem] is why a later check failed. */
    data class Ready(val version: String, val apk: File, val problem: String? = null) : UpdateState
    data class Installing(val update: Ready) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/** One check that can be stopped from another thread. */
class UpdateRun {
    @Volatile
    private var stopped = false

    @Volatile
    private var call: Call? = null

    fun execute(next: Call): Response {
        call = next
        if (stopped) next.cancel()
        return next.execute()
    }

    fun stop() {
        stopped = true
        call?.cancel()
    }
}

/**
 * Keeps this app up to date from its GitHub releases: finds a newer one, downloads it, makes sure it is this app signed with the same
 * key, and hands it to Android's installer, which asks the person to confirm. Everything that changes [state] runs on [worker], in order.
 */
class AppUpdater(private val context: Context) {
    enum class Off { DEBUG, OBTAINIUM }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).followSslRedirects(false).build()
    }
    private val preferences = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, "updates")
    private val notice = UpdateNotice(context)
    private val listeners = mutableSetOf<(UpdateState) -> Unit>()

    /** Why this copy of the app does not update itself, or null when it does. */
    val off: Off? by lazy {
        when {
            BuildConfig.DEBUG -> Off.DEBUG
            AppUpdate.managedByObtainium(installer()) -> Off.OBTAINIUM
            else -> null
        }
    }

    @Volatile
    private var visible = false

    @Volatile
    private var session = NO_SESSION

    @Volatile
    private var awaitingUser = false

    @Volatile
    var state: UpdateState = UpdateState.Idle
        private set(value) {
            field = value
            main.post { listeners.toList().forEach { it(state) } }
        }

    val checkedAt: Long get() = preferences.getLong(KEY_CHECKED, 0L)

    var automatic: Boolean
        get() = preferences.getBoolean(KEY_AUTOMATIC, true)
        set(value) {
            preferences.edit().putBoolean(KEY_AUTOMATIC, value).apply()
            schedule()
        }

    /** Called with the state now and after every change, on the main thread. */
    fun watch(listener: (UpdateState) -> Unit) {
        listeners += listener
        listener(state)
    }

    fun unwatch(listener: (UpdateState) -> Unit) {
        listeners -= listener
    }

    fun start() {
        schedule()
        if (off == null) notice.createChannel()
        worker.execute(::restore)
    }

    fun appVisible(now: Boolean) {
        visible = now
        if (!now || off != null) return
        worker.execute {
            // Android's question was left without an answer, so the update can be offered again.
            (state as? UpdateState.Installing)?.takeIf { awaitingUser }?.let { state = it.update }
            val asked = preferences.getLong(KEY_PERMISSION_ASKED, 0L)
            if (asked != 0L) {
                preferences.edit().remove(KEY_PERMISSION_ASKED).apply()
                if (UpdateRules.resumeInstall(System.currentTimeMillis(), asked, context.packageManager.canRequestPackageInstalls())) return@execute installNow()
            }
            if (automatic && UpdateRules.checkDue(System.currentTimeMillis(), checkedAt)) check(asked = false, UpdateRun())
        }
    }

    fun checkNow() {
        if (off == null) worker.execute { check(asked = true, UpdateRun()) }
    }

    /** Returns null when there is nothing to do. Otherwise [done] is told whether to try again soon. */
    fun checkInBackground(done: (retry: Boolean) -> Unit): UpdateRun? {
        if (off != null || !automatic) return null
        val run = UpdateRun()
        worker.execute {
            val reached = check(asked = false, run)
            announce()
            done(!reached)
        }
        return run
    }

    fun offerDue(version: String): Boolean =
        automatic && UpdateRules.offerDue(version, System.currentTimeMillis(), preferences.getString(KEY_OFFERED, null), preferences.getLong(KEY_OFFERED_AT, 0L))

    fun offered(version: String) = preferences.edit().putString(KEY_OFFERED, version).putLong(KEY_OFFERED_AT, System.currentTimeMillis()).apply()

    /** True once, and only when this app can have updates to tell about. */
    fun shouldAskForNotices(): Boolean {
        if (off != null || !automatic || preferences.getBoolean(KEY_NOTICES_ASKED, false)) return false
        preferences.edit().putBoolean(KEY_NOTICES_ASKED, true).apply()
        return true
    }

    /** From a tap: downloads the update first when that did not happen yet. */
    fun install() {
        if (off == null) worker.execute(::installNow)
    }

    /** Android wants to ask the person. False for an install that a newer one replaced. */
    fun awaitingUser(sessionId: Int): Boolean {
        if (sessionId != session) return false
        awaitingUser = true
        return true
    }

    fun installFinished(sessionId: Int, reason: String?) {
        worker.execute {
            if (sessionId != session) return@execute
            session = NO_SESSION
            val update = (state as? UpdateState.Installing)?.update ?: return@execute
            state = if (reason == null) update else UpdateState.Failed(reason)
        }
    }

    private fun schedule() = if (off == null && automatic) UpdateJob.ensure(context) else UpdateJob.cancel(context)

    private fun installer(): String? = try {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
    } catch (error: PackageManager.NameNotFoundException) {
        Log.w(TAG, "Could not see what installed this app.", error)
        null
    }

    /** Picks up an update that was downloaded before the app was closed, and removes everything older. */
    private fun restore() {
        abandonSessions { !it.isCommitted }
        val version = if (off == null) AppUpdate.newestDownload(folder.list().orEmpty().toList(), BuildConfig.VERSION_NAME) else null
        val apk = version?.let(::apk)
        keepOnly(apk)
        if (version == null || apk == null) return notice.clear()
        try {
            AppUpdate.verify(installedIdentity(), identity(apk))
            state = UpdateState.Ready(version, apk)
        } catch (error: UpdateException) {
            Log.w(TAG, "Removed a downloaded update: ${error.message}")
            keepOnly(null)
            notice.clear()
        }
    }

    /** Returns false when a try soon after may go better. */
    private fun check(asked: Boolean, run: UpdateRun): Boolean {
        if (state is UpdateState.Installing) return true
        val downloaded = (state as? UpdateState.Ready)?.takeIf { it.apk.exists() }?.copy(problem = null)
        state = UpdateState.Checking
        try {
            val release = AppUpdate.parse(text(AppUpdate.LATEST_URL, "application/vnd.github+json", run)) ?: throw UpdateException("GitHub's latest release has no update this app can use.")
            preferences.edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply()
            state = when {
                !AppUpdate.newer(release.version, BuildConfig.VERSION_NAME) -> UpdateState.Current
                downloaded?.version == release.version -> downloaded
                UpdateRules.mayDownload(asked, context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) -> download(release, run)
                else -> downloaded ?: UpdateState.Available(release.version)
            }
            return true
        } catch (error: IOException) {
            Log.w(TAG, "The update check failed: ${error.message}", error)
            val reason = reason(error)
            state = downloaded?.copy(problem = reason) ?: UpdateState.Failed(reason)
            // A broken release does not get better by downloading it again.
            return error is UpdateException
        }
    }

    private fun download(release: AppRelease, run: UpdateRun): UpdateState.Ready {
        state = UpdateState.Downloading(release.version)
        val expected = AppUpdate.expectedSha256(text(release.sumsUrl, "application/octet-stream", run), release.apkName)
            ?: throw UpdateException("The release has no checksum for ${release.apkName}.")
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("There is no place to store the download.")
        val apk = apk(release.version)
        run.execute(client.newCall(request(release.apkUrl, "application/octet-stream"))).use { response ->
            if (!response.isSuccessful) throw IOException("The download answered HTTP ${response.code}.")
            AppUpdate.save(response.body.byteStream(), apk, expected, MAX_APK_BYTES)
        }
        try {
            AppUpdate.verify(installedIdentity(), identity(apk))
        } catch (error: UpdateException) {
            apk.delete()
            throw error
        }
        keepOnly(apk)
        return UpdateState.Ready(release.version, apk)
    }

    /** Once per version, and only while no screen can show the dialog instead. */
    private fun announce() {
        val version = (state as? UpdateState.Ready)?.version ?: return
        if (visible || preferences.getString(KEY_NOTIFIED, null) == version) return
        if (notice.show(version)) preferences.edit().putString(KEY_NOTIFIED, version).apply()
        else Log.i(TAG, "Notifications are off, so the update is offered when the app opens.")
    }

    private fun installNow() {
        if (state is UpdateState.Installing) return
        if (state !is UpdateState.Ready) {
            toast(context.getString(R.string.update_downloading))
            check(asked = true, UpdateRun())
        }
        val update = when (val now = state) {
            is UpdateState.Ready -> now
            is UpdateState.Failed -> return toast(context.getString(R.string.update_failed, now.reason))
            else -> return
        }
        notice.clear()
        if (!context.packageManager.canRequestPackageInstalls()) return askPermission()
        state = UpdateState.Installing(update)
        try {
            commit(update.apk)
        } catch (error: IOException) {
            failed(error)
        } catch (error: RuntimeException) {
            failed(error)
        }
    }

    private fun failed(error: Exception) {
        Log.e(TAG, "The update was not installed.", error)
        session = NO_SESSION
        state = UpdateState.Failed(reason(error))
        toast(context.getString(R.string.update_failed, reason(error)))
    }

    /** Android asks this once per app. The install goes on in [appVisible] when the person comes back. */
    @SuppressLint("ApplySharedPref")
    private fun askPermission() {
        // Android may end the app when the person allows it, so this has to be on disk before the page opens.
        preferences.edit().putLong(KEY_PERMISSION_ASKED, System.currentTimeMillis()).commit()
        toast(context.getString(R.string.update_allow))
        try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (error: ActivityNotFoundException) {
            failed(error)
        }
    }

    private fun commit(apk: File) {
        abandonSessions { true }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        val id = installer.createSession(params)
        awaitingUser = false
        session = id
        var committed = false
        try {
            installer.openSession(id).use { open ->
                open.openWrite("moguri.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    open.fsync(output)
                }
                val status = PendingIntent.getBroadcast(
                    context, id, Intent(context, UpdateReceiver::class.java),
                    // Android fills in the result, so from Android 12 on the intent has to be declared mutable.
                    PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
                )
                open.commit(status.intentSender)
                committed = true
            }
        } finally {
            if (!committed) abandonSessions { it.sessionId == id }
        }
    }

    private fun abandonSessions(which: (PackageInstaller.SessionInfo) -> Boolean) {
        val installer = context.packageManager.packageInstaller
        for (old in installer.mySessions.filter(which)) {
            try {
                installer.abandonSession(old.sessionId)
            } catch (error: SecurityException) {
                Log.w(TAG, "Could not remove a leftover update install.", error)
            }
        }
    }

    private fun apk(version: String) = File(folder, "moguri-$version.apk")

    private fun keepOnly(apk: File?) {
        for (file in folder.listFiles().orEmpty()) if (file != apk && !file.delete()) Log.w(TAG, "Could not delete ${file.name}.")
    }

    private fun installedIdentity(): ApkIdentity = checkNotNull(identity(context.packageManager.getPackageInfo(context.packageName, SIGNING_FLAGS)))

    private fun identity(apk: File): ApkIdentity? = context.packageManager.getPackageArchiveInfo(apk.path, SIGNING_FLAGS)?.let(::identity)

    private fun identity(info: PackageInfo): ApkIdentity {
        val signing = info.signingInfo
        val signers = signing?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
        val history = if (signing == null || signing.hasMultipleSigners()) signers else signing.signingCertificateHistory.orEmpty().map { it.toCharsString() }.toSet()
        return ApkIdentity(info.packageName, info.longVersionCode, signers, history)
    }

    private fun request(url: String, accept: String): Request =
        Request.Builder().url(url).header("Accept", accept).header("User-Agent", AppInfo.userAgentToken(BuildConfig.VERSION_NAME)).build()

    private fun text(url: String, accept: String, run: UpdateRun): String =
        run.execute(client.newCall(request(url, accept))).use { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered HTTP ${response.code}.")
            val body = response.body.source()
            if (body.request(MAX_TEXT_BYTES + 1)) throw UpdateException("The release description is unexpectedly large.")
            body.readUtf8()
        }

    private fun reason(error: Exception): String = error.message ?: error.javaClass.simpleName

    private fun toast(text: String) {
        main.post { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }

    private companion object {
        const val TAG = "MoguriUpdate"
        const val KEY_CHECKED = "checkedAt"
        const val KEY_AUTOMATIC = "automatic"
        const val KEY_OFFERED = "offered"
        const val KEY_OFFERED_AT = "offeredAt"
        const val KEY_NOTIFIED = "notified"
        const val KEY_NOTICES_ASKED = "noticesAsked"
        const val KEY_PERMISSION_ASKED = "permissionAskedAt"
        const val NO_SESSION = -1
        const val TIMEOUT_SECONDS = 20L
        const val MAX_TEXT_BYTES = 1024L * 1024
        const val MAX_APK_BYTES = 64L * 1024 * 1024

        /** The first Android 13 release reads the certificates of an APK file only when GET_SIGNATURES is set too. */
        @Suppress("DEPRECATION")
        const val SIGNING_FLAGS = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
    }
}
