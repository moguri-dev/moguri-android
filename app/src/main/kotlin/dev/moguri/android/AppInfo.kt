package dev.moguri.android

import android.content.Context
import android.os.Build
import android.webkit.WebView
import org.json.JSONObject

/** What the app knows about itself and the phone. The web client reads [userAgentToken] and [toJson]: see docs/web-client-contract.md. */
data class AppInfo(
    val versionName: String,
    val versionCode: Int,
    val buildType: String,
    val packageName: String,
    val androidRelease: String,
    val sdkInt: Int,
    val device: String,
    /** The WebView package and its version, or null when Android does not say. */
    val webView: String?,
) {
    val userAgentToken: String get() = userAgentToken(versionName)

    /** What `window.MoguriAndroid.appInfo()` returns. The phone's model stays out: the page has no use for it. */
    fun toJson(): String = JSONObject()
        .put("versionName", versionName).put("versionCode", versionCode).put("buildType", buildType).put("packageName", packageName)
        .put("androidRelease", androidRelease).put("sdkInt", sdkInt).put("webView", webView ?: JSONObject.NULL)
        .put("backgroundCheckMinutes", CheckRules.STEADY_MINUTES)
        // A file input opens the phone's picker: MainActivity's onShowFileChooser.
        .put("fileChooser", true)
        .toString()

    companion object {
        /** `MoguriAndroid/<versionName>`: how the web client and GitHub recognize this app. */
        fun userAgentToken(versionName: String): String = "MoguriAndroid/$versionName"

        /** The WebView's own user agent with this app's token at the end. */
        fun userAgent(webViewUserAgent: String, versionName: String): String = "$webViewUserAgent ${userAgentToken(versionName)}"

        fun of(context: Context): AppInfo {
            val webView = WebView.getCurrentWebViewPackage()
            return AppInfo(
                versionName = BuildConfig.VERSION_NAME, versionCode = BuildConfig.VERSION_CODE, buildType = BuildConfig.BUILD_TYPE, packageName = context.packageName,
                androidRelease = Build.VERSION.RELEASE, sdkInt = Build.VERSION.SDK_INT, device = "${Build.MANUFACTURER} ${Build.MODEL}",
                webView = webView?.let { "${it.packageName} ${it.versionName}" },
            )
        }
    }
}

/** What the app knows about the selected computer. [notifications] is already worded for the screen. */
data class AboutComputer(val name: String, val address: String, val protocolVersion: Int?, val notifications: String)

enum class AboutField { VERSION, BUILD, PACKAGE, ANDROID, DEVICE, WEBVIEW, USER_AGENT, COMPUTER, ADDRESS, PROTOCOL, NOTIFICATIONS }

/** One line of About. A null [value] is something the app does not know. */
data class AboutRow(val field: AboutField, val value: String?)

/** The content of the About screen and of its copied text. Pure, so it is unit tested on the JVM. */
object AboutDetails {
    fun rows(app: AppInfo, computer: AboutComputer?): List<AboutRow> = listOf(
        AboutRow(AboutField.VERSION, "${app.versionName} (${app.versionCode})"),
        AboutRow(AboutField.BUILD, app.buildType),
        AboutRow(AboutField.PACKAGE, app.packageName),
        AboutRow(AboutField.ANDROID, "${app.androidRelease} (API ${app.sdkInt})"),
        AboutRow(AboutField.DEVICE, app.device),
        AboutRow(AboutField.WEBVIEW, app.webView),
        AboutRow(AboutField.USER_AGENT, app.userAgentToken),
    ) + computer?.let {
        listOf(
            AboutRow(AboutField.COMPUTER, it.name),
            AboutRow(AboutField.ADDRESS, it.address),
            AboutRow(AboutField.PROTOCOL, it.protocolVersion?.toString()),
            AboutRow(AboutField.NOTIFICATIONS, it.notifications),
        )
    }.orEmpty()

    fun text(title: String, lines: List<Pair<String, String>>): String = (listOf(title) + lines.map { (label, value) -> "$label: $value" }).joinToString("\n")
}
