package dev.moguri.android

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A published release this app may install: its version, signed APK and the checksum file that covers it. */
data class AppRelease(val version: String, val apkName: String, val apkUrl: String, val sumsUrl: String)

/** Who made an APK and which version it is. [history] also holds the keys that the APK proves its key replaced. */
data class ApkIdentity(val packageName: String, val versionCode: Long, val signers: Set<String>, val history: Set<String> = signers)

/** The APK must not be installed, or its download is not what the release says. */
class UpdateException(message: String) : IOException(message)

/**
 * Reads GitHub's "latest release" answer for this app. Everything is checked before use: the tag shape, the asset
 * names and that both downloads come from this repository's own releases.
 */
object AppUpdate {
    const val LATEST_URL = "https://api.github.com/repos/moguri-dev/moguri-android/releases/latest"
    private const val DOWNLOAD_PREFIX = "https://github.com/moguri-dev/moguri-android/releases/download/"
    private const val SUMS_NAME = "SHA256SUMS"
    private val VERSION = Regex("""^(\d{1,4})\.(\d{1,4})\.(\d{1,4})$""")
    private val SUM_LINE = Regex("""^([0-9a-fA-F]{64})\s+\*?(?:\./)?(\S+)$""")

    fun parse(json: String): AppRelease? {
        try {
            val release = JSONObject(json)
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
            val version = release.optString("tag_name").removePrefix("v")
            if (!VERSION.matches(version)) return null
            val assets = release.optJSONArray("assets") ?: return null
            val urls = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .associate { it.optString("name") to it.optString("browser_download_url") }
            val apkName = "moguri-$version.apk"
            val apkUrl = urls[apkName] ?: return null
            val sumsUrl = urls[SUMS_NAME] ?: return null
            val prefix = "${DOWNLOAD_PREFIX}v$version/"
            if (apkUrl != prefix + apkName || sumsUrl != prefix + SUMS_NAME) return null
            return AppRelease(version, apkName, apkUrl, sumsUrl)
        } catch (_: JSONException) {
            return null
        }
    }

    /** Obtainium updates the app itself, so a prompt here would ask twice. [installer] is Android's installer of record. */
    fun managedByObtainium(installer: String?): Boolean = installer == "dev.imranr.obtainium" || installer == "dev.imranr.obtainium.fdroid"

    /** True only when both are plain X.Y.Z versions and [candidate] is higher. */
    fun newer(candidate: String, installed: String): Boolean {
        val next = numbers(candidate) ?: return false
        val current = numbers(installed) ?: return false
        for (index in 0..2) if (next[index] != current[index]) return next[index] > current[index]
        return false
    }

    /** The SHA-256 that a `sha256sum` file lists for [fileName], in lower case. */
    fun expectedSha256(sums: String, fileName: String): String? =
        sums.lineSequence().mapNotNull { SUM_LINE.matchEntire(it.trim()) }
            .firstOrNull { it.groupValues[2] == fileName }?.groupValues?.get(1)?.lowercase()

    /** The highest version above [installed] among the names of downloaded APKs. */
    fun newestDownload(fileNames: List<String>, installed: String): String? =
        fileNames.filter { it.startsWith("moguri-") && it.endsWith(".apk") }.map { it.removeSurrounding("moguri-", ".apk") }
            .filter { newer(it, installed) }.reduceOrNull { best, next -> if (newer(next, best)) next else best }

    /** Writes [input] to [target], which exists afterwards only when its SHA-256 is [expected]. */
    fun save(input: InputStream, target: File, expected: String, maxBytes: Long) {
        val part = File(target.path + ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            part.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw UpdateException("The download is larger than any Moguri release.")
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != expected) throw UpdateException("The download does not match the release checksum.")
            if (!part.renameTo(target)) throw IOException("The download could not be stored.")
        } finally {
            part.delete()
        }
    }

    /** Throws unless [update] is a higher version of the [installed] app, signed with its key or with one that provably replaced it. */
    fun verify(installed: ApkIdentity, update: ApkIdentity?) {
        if (update == null) throw UpdateException("The download is not an Android app.")
        if (update.packageName != installed.packageName) throw UpdateException("The download is another app: ${update.packageName}.")
        if (update.versionCode <= installed.versionCode) throw UpdateException("The download is not newer than the installed version.")
        val rotated = installed.signers.size == 1 && update.signers.size == 1 && update.history.containsAll(installed.signers)
        if (installed.signers.isEmpty() || (update.signers != installed.signers && !rotated)) throw UpdateException("The download is signed with a different key than this app.")
    }

    private fun numbers(version: String): List<Int>? = VERSION.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt)
}

/** When the app looks for updates and proposes them. Pure, so it is unit tested on the JVM. */
object UpdateRules {
    const val PERIOD_HOURS = 12L

    /** Opening the app again shortly after a check does not ask GitHub again. */
    private const val START_HOURS = 1L
    private const val OFFER_HOURS = 24L
    private const val PERMISSION_MINUTES = 10L

    fun checkDue(now: Long, checkedAt: Long): Boolean = passed(now, checkedAt, TimeUnit.HOURS.toMillis(START_HOURS))

    /** After "Not now" the same version is proposed again a day later. */
    fun offerDue(version: String, now: Long, offeredVersion: String?, offeredAt: Long): Boolean =
        version != offeredVersion || passed(now, offeredAt, TimeUnit.HOURS.toMillis(OFFER_HOURS))

    fun mayDownload(asked: Boolean, metered: Boolean): Boolean = asked || !metered

    /** Whether an install goes on after the person was sent to Android's "install unknown apps" page. */
    fun resumeInstall(now: Long, askedAt: Long, allowed: Boolean): Boolean = allowed && !passed(now, askedAt, TimeUnit.MINUTES.toMillis(PERMISSION_MINUTES))

    /** A clock that was set back counts as passed. */
    private fun passed(now: Long, since: Long, span: Long): Boolean = now - since !in 0 until span
}
