package dev.moguri.android

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Offers a newer release of this app from its GitHub releases, at most once a day. The APK is streamed straight into
 * Android's installer and committed only when it matches the release checksum; Android then checks that it is signed
 * with the same key as the installed app.
 */
class AppUpdater(private val activity: Activity) {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    private val preferences = activity.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private var dialog: AlertDialog? = null

    @Volatile
    private var closed = false

    fun checkDaily() {
        executor.execute(::discardLeftovers)
        if (AppUpdate.managedByObtainium(installer())) return
        val now = System.currentTimeMillis()
        if (now - preferences.getLong(KEY_CHECKED, 0L) in 0 until DAY_MS) return
        executor.execute {
            val release = latest() ?: return@execute
            preferences.edit().putLong(KEY_CHECKED, now).apply()
            if (AppUpdate.newer(release.version, BuildConfig.VERSION_NAME)) main.post { offer(release) }
        }
    }

    private fun installer(): String? = try {
        activity.packageManager.getInstallSourceInfo(activity.packageName).installingPackageName
    } catch (error: PackageManager.NameNotFoundException) {
        Log.w(TAG, "Could not see what installed this app.", error)
        null
    }

    private fun latest(): AppRelease? = try {
        text(AppUpdate.LATEST_URL, "application/vnd.github+json")?.let(AppUpdate::parse)
    } catch (error: IOException) {
        Log.w(TAG, "Could not check for a newer version: ${error.message}")
        null
    }

    /** A download that was cut off (the app was closed mid-way) leaves a half-written install session: remove it. */
    private fun discardLeftovers() {
        val installer = activity.packageManager.packageInstaller
        for (session in installer.mySessions) {
            if (session.isActive || session.isCommitted) continue
            try {
                installer.abandonSession(session.sessionId)
            } catch (error: SecurityException) {
                Log.w(TAG, "Could not remove a leftover update download.", error)
            }
        }
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        dialog?.dismiss()
        executor.shutdownNow()
    }

    private fun offer(release: AppRelease) {
        if (closed || activity.isFinishing || activity.isDestroyed) return
        dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_title, release.version))
            .setMessage(R.string.update_body)
            .setPositiveButton(R.string.update_install) { _, _ -> install(release) }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun install(release: AppRelease) {
        Toast.makeText(activity, R.string.update_downloading, Toast.LENGTH_SHORT).show()
        executor.execute {
            try {
                download(release)
            } catch (error: IOException) {
                failed(error)
            } catch (error: SecurityException) {
                failed(error)
            }
        }
    }

    private fun failed(error: Exception) {
        Log.e(TAG, "The update was not installed.", error)
        val reason = error.message ?: error.javaClass.simpleName
        main.post { if (!closed) Toast.makeText(activity, activity.getString(R.string.update_failed, reason), Toast.LENGTH_LONG).show() }
    }

    private fun download(release: AppRelease) {
        val expected = text(release.sumsUrl, "application/octet-stream")?.let { AppUpdate.expectedSha256(it, release.apkName) }
            ?: throw IOException("The release has no checksum for ${release.apkName}.")
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(activity.packageName)
        // Android may skip its confirmation for an app that updates itself; when it will not, it asks as usual.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        var committed = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(request(release.apkUrl, "application/octet-stream")).execute().use { response ->
                if (!response.isSuccessful) throw IOException("The download answered HTTP ${response.code}.")
                session.openWrite("moguri.apk", 0, -1).use { output ->
                    response.body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_APK_BYTES) throw IOException("The download is larger than any Moguri release.")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                    session.fsync(output)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) throw IOException("The download does not match the release checksum.")
            val status = PendingIntent.getBroadcast(
                activity, sessionId, Intent(activity, UpdateReceiver::class.java),
                // Android fills in the result, so from Android 12 on the intent has to be declared mutable.
                PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
            )
            session.commit(status.intentSender)
            committed = true
        } finally {
            if (!committed) session.abandon()
            session.close()
        }
    }

    private fun request(url: String, accept: String): Request =
        Request.Builder().url(url).header("Accept", accept).header("User-Agent", AppInfo.userAgentToken(BuildConfig.VERSION_NAME)).build()

    private fun text(url: String, accept: String): String? =
        client.newCall(request(url, accept)).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "GitHub answered HTTP ${response.code} for the update check.")
                return null
            }
            val body = response.body.source()
            if (body.request(MAX_TEXT_BYTES + 1)) throw IOException("The release description is unexpectedly large.")
            body.readUtf8()
        }

    private companion object {
        const val TAG = "MoguriUpdate"
        const val KEY_CHECKED = "checkedAt"
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val TIMEOUT_SECONDS = 20L
        const val MAX_TEXT_BYTES = 1024L * 1024
        const val MAX_APK_BYTES = 64L * 1024 * 1024
    }
}
