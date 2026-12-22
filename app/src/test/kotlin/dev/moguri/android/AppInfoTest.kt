package dev.moguri.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppInfoTest {
    private val app = AppInfo(
        versionName = "1.2.3", versionCode = 1_002_003, buildType = "release", packageName = "dev.moguri.android",
        androidRelease = "17", sdkInt = 37, device = "Generated Phone 9", webView = "com.example.webview 140.0.1.2",
    )
    private val computer = AboutComputer(name = "Home", address = "home-mac.example.ts.net", protocolVersion = 136, notifications = "On")

    @Test
    fun `the user agent token is the contract the web client reads`() {
        assertEquals("MoguriAndroid/1.2.3", app.userAgentToken)
        assertEquals("Mozilla/5.0 (Generated) MoguriAndroid/1.2.3", AppInfo.userAgent("Mozilla/5.0 (Generated)", "1.2.3"))
    }

    @Test
    fun `the page gets the app's own details and nothing about the phone's owner`() {
        val json = JSONObject(app.toJson())
        assertEquals(setOf("versionName", "versionCode", "buildType", "packageName", "androidRelease", "sdkInt", "webView", "backgroundCheckMinutes", "fileChooser"), json.keys().asSequence().toSet())
        assertEquals("1.2.3", json.getString("versionName"))
        assertEquals(1_002_003, json.getInt("versionCode"))
        assertEquals("release", json.getString("buildType"))
        assertEquals(37, json.getInt("sdkInt"))
        assertEquals(CheckRules.STEADY_MINUTES, json.getLong("backgroundCheckMinutes"))
        // The page cannot find out by itself whether a tap on a file input opens a picker.
        assertEquals(true, json.get("fileChooser"))
        assertTrue(JSONObject(app.copy(webView = null).toJson()).isNull("webView"))
    }

    @Test
    fun `about lists the app, the phone and the selected computer`() {
        assertEquals(
            listOf(
                AboutRow(AboutField.VERSION, "1.2.3 (1002003)"), AboutRow(AboutField.BUILD, "release"), AboutRow(AboutField.PACKAGE, "dev.moguri.android"),
                AboutRow(AboutField.ANDROID, "17 (API 37)"), AboutRow(AboutField.DEVICE, "Generated Phone 9"), AboutRow(AboutField.WEBVIEW, "com.example.webview 140.0.1.2"),
                AboutRow(AboutField.USER_AGENT, "MoguriAndroid/1.2.3"), AboutRow(AboutField.COMPUTER, "Home"), AboutRow(AboutField.ADDRESS, "home-mac.example.ts.net"),
                AboutRow(AboutField.PROTOCOL, "136"), AboutRow(AboutField.NOTIFICATIONS, "On"),
            ),
            AboutDetails.rows(app, computer),
        )
    }

    @Test
    fun `what the shell does not know is left open, and no computer means no computer rows`() {
        val rows = AboutDetails.rows(app.copy(webView = null), computer.copy(protocolVersion = null))
        assertEquals(null, rows.first { it.field == AboutField.WEBVIEW }.value)
        assertEquals(null, rows.first { it.field == AboutField.PROTOCOL }.value)
        assertEquals(AboutField.USER_AGENT, AboutDetails.rows(app, null).last().field)
    }

    @Test
    fun `the copied text is one line per detail under the app's name`() {
        assertEquals("Moguri for Android\nVersion: 1.2.3 (1002003)\nGateway protocol: Not known yet", AboutDetails.text("Moguri for Android", listOf("Version" to "1.2.3 (1002003)", "Gateway protocol" to "Not known yet")))
    }
}
