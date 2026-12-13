package dev.moguri.android

import android.content.Context

/** What the background connection needs: handed over by the paired page, kept in app-private storage, never backed up. */
data class NotificationLink(val origin: String, val token: String, val profileId: String, val protocolVersion: Int)

class NotificationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    fun link(): NotificationLink? {
        if (!preferences.getBoolean(KEY_ENABLED, false)) return null
        val origin = preferences.getString(KEY_ORIGIN, null) ?: return null
        val token = preferences.getString(KEY_TOKEN, null) ?: return null
        val profileId = preferences.getString(KEY_PROFILE, null) ?: return null
        val protocolVersion = preferences.getInt(KEY_PROTOCOL, 0)
        return if (protocolVersion > 0) NotificationLink(origin, token, profileId, protocolVersion) else null
    }

    fun enable(link: NotificationLink) {
        preferences.edit()
            .putBoolean(KEY_ENABLED, true).putString(KEY_ORIGIN, link.origin).putString(KEY_TOKEN, link.token)
            .putString(KEY_PROFILE, link.profileId).putInt(KEY_PROTOCOL, link.protocolVersion)
            .apply()
    }

    /** Forgets the credential too: a phone with notifications off keeps no token outside the WebView. */
    fun disable() {
        preferences.edit().clear().apply()
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_ORIGIN = "origin"
        const val KEY_TOKEN = "token"
        const val KEY_PROFILE = "profileId"
        const val KEY_PROTOCOL = "protocolVersion"
    }
}
