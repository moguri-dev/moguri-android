package dev.moguri.android

import android.content.Context
import android.util.Log

/** Remembers the one gateway origin this phone steers. The device token itself stays in the WebView's storage. */
class GatewayStore(context: Context) {
    private val preferences = context.getSharedPreferences("gateway", Context.MODE_PRIVATE)

    fun origin(): String? {
        val stored = preferences.getString(KEY_ORIGIN, null) ?: return null
        if (GatewayUrl.originOf(stored) == stored) return stored
        Log.w(TAG, "Discarded a stored gateway address with an unexpected shape.")
        preferences.edit().remove(KEY_ORIGIN).apply()
        return null
    }

    fun save(origin: String) {
        preferences.edit().putString(KEY_ORIGIN, origin).apply()
    }

    private companion object {
        const val TAG = "MoguriGateway"
        const val KEY_ORIGIN = "origin"
    }
}
