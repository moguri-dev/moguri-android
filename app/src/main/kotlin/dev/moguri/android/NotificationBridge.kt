package dev.moguri.android

import android.util.Log
import android.webkit.JavascriptInterface

/**
 * `window.MoguriAndroid` for the mobile client. A WebView has no Web Push, so the page asks the app to hold the gateway's
 * metadata-only notification connection instead. Called on a WebView thread: every method only stores or posts.
 */
class NotificationBridge(
    private val gatewayOrigin: String,
    private val store: NotificationStore,
    private val onChanged: (enabled: Boolean) -> Unit,
) {
    @JavascriptInterface
    fun notificationsEnabled(): Boolean = store.link()?.origin == gatewayOrigin

    @JavascriptInterface
    fun enableNotifications(origin: String, token: String, profileId: String, protocolVersion: Int) {
        // Only the paired gateway's own page may hand over a credential, and only for that gateway.
        if (origin != gatewayOrigin || token.length !in MIN_TOKEN_LENGTH..MAX_FIELD_LENGTH || profileId.isEmpty() || profileId.length > MAX_FIELD_LENGTH || protocolVersion <= 0) {
            Log.w(TAG, "Ignored a notification request with an unexpected origin or shape.")
            return
        }
        store.enable(NotificationLink(origin, token, profileId, protocolVersion))
        onChanged(true)
    }

    @JavascriptInterface
    fun disableNotifications() {
        store.disable()
        onChanged(false)
    }

    companion object {
        const val NAME = "MoguriAndroid"
        private const val TAG = "MoguriNotify"
        private const val MIN_TOKEN_LENGTH = 32
        private const val MAX_FIELD_LENGTH = 256
    }
}
