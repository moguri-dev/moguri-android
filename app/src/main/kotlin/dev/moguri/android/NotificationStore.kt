package dev.moguri.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject

/** What one computer's background connection needs: handed over by its paired page, kept in app-private storage, never backed up. */
data class NotificationLink(val origin: String, val token: String, val profileId: String, val protocolVersion: Int)

/** The stored form of a link. Pure, so it is unit tested on the JVM. */
object NotificationLinks {
    fun encode(link: NotificationLink): String =
        JSONObject().put("token", link.token).put("profileId", link.profileId).put("protocolVersion", link.protocolVersion).toString()

    fun decode(origin: String, stored: String): NotificationLink? = try {
        val value = JSONObject(stored)
        NotificationLink(origin, value.getString("token"), value.getString("profileId"), value.getInt("protocolVersion"))
            .takeIf { it.token.isNotEmpty() && it.profileId.isNotEmpty() && it.protocolVersion > 0 }
    } catch (_: JSONException) {
        null
    }
}

/**
 * One link and one read position per computer, each under its own key, so that no computer's change can touch another's. Also where
 * the background checks keep their place between two runs of the app's process.
 */
class NotificationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    init {
        migrate()
    }

    fun links(): List<NotificationLink> = preferences.all.keys.filter { it.startsWith(LINK) }.mapNotNull { link(it.removePrefix(LINK)) }.sortedBy(NotificationLink::origin)

    fun link(origin: String): NotificationLink? = preferences.getString(LINK + origin, null)?.let { NotificationLinks.decode(origin, it) }

    fun enable(link: NotificationLink) {
        val editor = preferences.edit().putString(LINK + link.origin, NotificationLinks.encode(link))
        // A new pairing may be another profile or a new installation, whose events are counted from elsewhere.
        val previous = link(link.origin)
        if (previous?.token != link.token || previous.profileId != link.profileId) editor.remove(AFTER + link.origin)
        // A changed link, such as a newer protocol after the computer updated, gets a fresh chance before the next alert.
        if (previous != link) editor.remove(REFUSED + link.origin)
        editor.apply()
    }

    /** Forgets the credential too: a computer with notifications off leaves no token outside the WebView. */
    fun disable(origin: String) {
        preferences.edit().remove(LINK + origin).remove(AFTER + origin).remove(REFUSED + origin).remove(CONTACT + origin).apply()
    }

    /** The last event this phone handled, or 0 to start from now. */
    fun after(origin: String): Long = preferences.getLong(AFTER + origin, 0)

    /** Ignored once the link is gone or replaced, so that a connection that is just closing cannot leave a position behind. */
    fun handled(link: NotificationLink, seq: Long) {
        if (link(link.origin) == link) preferences.edit().putLong(AFTER + link.origin, seq).apply()
    }

    /** Whether the person was already told that this computer refuses the phone. */
    fun refusalShown(origin: String): Boolean = preferences.getBoolean(REFUSED + origin, false)

    fun refusalShown(origin: String, shown: Boolean) {
        if (shown) preferences.edit().putBoolean(REFUSED + origin, true).apply() else preferences.edit().remove(REFUSED + origin).apply()
    }

    fun contact(origin: String): Contact? = preferences.getString(CONTACT + origin, null)?.let(Contacts::decode)

    /** Ignored once the link is gone or replaced, like [handled]. */
    fun contacted(link: NotificationLink, contact: Contact) {
        if (link(link.origin) == link) preferences.edit().putString(CONTACT + link.origin, Contacts.encode(contact)).apply()
    }

    /** How many background checks were scheduled since the app left the screen: see [CheckRules.delayMs]. */
    var checkStep: Int
        get() = preferences.getInt(CHECK_STEP, 0)
        set(value) = preferences.edit().putInt(CHECK_STEP, value).apply()

    /** When the last background check ended, on the wall clock. */
    var checkedAt: Long
        get() = preferences.getLong(CHECKED_AT, 0)
        set(value) = preferences.edit().putLong(CHECKED_AT, value).apply()

    /** Earlier versions kept one link in separate keys. It becomes that computer's link, without pairing again. */
    private fun migrate() {
        if (!preferences.contains(LEGACY_ENABLED)) return
        val editor: SharedPreferences.Editor = preferences.edit()
        val origin = preferences.getString("origin", null)
        val token = preferences.getString("token", null)
        val profileId = preferences.getString("profileId", null)
        val protocolVersion = preferences.getInt("protocolVersion", 0)
        if (preferences.getBoolean(LEGACY_ENABLED, false) && origin != null && token != null && profileId != null && protocolVersion > 0) {
            editor.putString(LINK + origin, NotificationLinks.encode(NotificationLink(origin, token, profileId, protocolVersion)))
        }
        for (key in listOf(LEGACY_ENABLED, "origin", "token", "profileId", "protocolVersion")) editor.remove(key)
        editor.apply()
    }

    private companion object {
        const val LINK = "link:"
        const val AFTER = "after:"
        const val REFUSED = "refused:"
        const val CONTACT = "contact:"
        const val CHECK_STEP = "checkStep"
        const val CHECKED_AT = "checkedAt"
        const val LEGACY_ENABLED = "enabled"
    }
}
