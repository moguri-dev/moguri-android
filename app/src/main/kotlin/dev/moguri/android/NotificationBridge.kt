package dev.moguri.android

import android.util.Log
import android.webkit.JavascriptInterface

/**
 * `window.MoguriAndroid` for the mobile client of one computer: docs/web-client-contract.md lists it. A WebView has no Web Push, so
 * the page asks the app to fetch the gateway's notifications instead. A page learns only the name of its own computer, never that
 * others exist. Called on a WebView thread: every method only stores or posts.
 */
class NotificationBridge(
    private val gatewayOrigin: String,
    private val store: NotificationStore,
    private val computers: ComputerStore,
    private val app: AppInfo,
    private val onChanged: (enabled: Boolean, turnedOn: Boolean) -> Unit,
    private val onOpenComputers: () -> Unit,
    private val onOpenAbout: () -> Unit,
) {
    @JavascriptInterface
    fun notificationsEnabled(): Boolean = store.link(gatewayOrigin) != null

    @JavascriptInterface
    fun enableNotifications(origin: String, token: String, profileId: String, protocolVersion: Int) {
        // Only the paired gateway's own page may hand over a credential, and only for that gateway.
        if (origin != gatewayOrigin || token.length !in MIN_TOKEN_LENGTH..MAX_FIELD_LENGTH || profileId.isEmpty() || profileId.length > MAX_FIELD_LENGTH || protocolVersion <= 0) {
            Log.w(TAG, "Ignored a notification request with an unexpected origin or shape.")
            return
        }
        // A page that is just closing must not bring back the credential of a computer that was removed.
        if (computers.find(origin) == null) return
        // The page hands the same link over again each time it loads; only the first time is the person's switch.
        val turnedOn = store.link(origin) == null
        store.enable(NotificationLink(origin, token, profileId, protocolVersion))
        computers.protocolVersion(origin, protocolVersion)
        onChanged(true, turnedOn)
    }

    @JavascriptInterface
    fun disableNotifications() {
        store.disable(gatewayOrigin)
        onChanged(false, false)
    }

    /** The phone gateway protocol version the page speaks, which is its computer's: the computer serves the page. Only shown in About. */
    @JavascriptInterface
    fun reportProtocolVersion(protocolVersion: Int) {
        if (protocolVersion !in 1..MAX_PROTOCOL_VERSION || computers.find(gatewayOrigin) == null) {
            Log.w(TAG, "Ignored a protocol version that is out of range or for a removed computer.")
            return
        }
        computers.protocolVersion(gatewayOrigin, protocolVersion)
    }

    /** The app's version and build as JSON, for the page's own About screen. */
    @JavascriptInterface
    fun appInfo(): String = app.toJson()

    @JavascriptInterface
    fun openAbout() = onOpenAbout()

    @JavascriptInterface
    fun computerName(): String = computers.find(gatewayOrigin)?.name.orEmpty()

    @JavascriptInterface
    fun openComputers() = onOpenComputers()

    companion object {
        const val NAME = "MoguriAndroid"
        private const val TAG = "MoguriNotify"
        private const val MIN_TOKEN_LENGTH = 32
        private const val MAX_FIELD_LENGTH = 256
        private const val MAX_PROTOCOL_VERSION = 1_000_000
    }
}
