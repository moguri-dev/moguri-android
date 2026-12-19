package dev.moguri.android

import org.json.JSONException
import org.json.JSONObject

/** A published release this app may install: its version, signed APK and the checksum file that covers it. */
data class AppRelease(val version: String, val apkName: String, val apkUrl: String, val sumsUrl: String)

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

    private fun numbers(version: String): List<Int>? = VERSION.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt)
}
