package dev.moguri.android

import android.util.Log
import android.webkit.JavascriptInterface

/**
 * `window.MoguriAndroid` for the mobile client of one computer. A WebView has no Web Push, so the page asks the app to hold the
 * gateway's notification connection instead. A page learns only the name of its own computer, never that others exist. Called on a
 * WebView thread: every method only stores or posts.
 */
class NotificationBridge(
    private val gatewayOrigin: String,
    private val store: NotificationStore,
    private val computers: ComputerStore,
    private val onChanged: (enabled: Boolean) -> Unit,
    private val onOpenComputers: () -> Unit,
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
        store.enable(NotificationLink(origin, token, profileId, protocolVersion))
        onChanged(true)
    }

    @JavascriptInterface
    fun disableNotifications() {
        store.disable(gatewayOrigin)
        onChanged(false)
    }

    @JavascriptInterface
    fun computerName(): String = computers.find(gatewayOrigin)?.name.orEmpty()

    @JavascriptInterface
    fun openComputers() = onOpenComputers()

    companion object {
        const val NAME = "MoguriAndroid"
        private const val TAG = "MoguriNotify"
        private const val MIN_TOKEN_LENGTH = 32
        private const val MAX_FIELD_LENGTH = 256
    }
}
