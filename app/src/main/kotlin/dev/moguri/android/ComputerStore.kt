package dev.moguri.android

import android.content.Context

/** Remembers the computers this phone steers and which one is on screen. Device tokens stay in the WebView's storage, per origin. */
class ComputerStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("gateway", Context.MODE_PRIVATE)

    // KEY_CURRENT is the key that held the only address in earlier versions, so an existing pairing carries over as it is.
    fun all(): List<Computer> = Computers.decode(preferences.getString(KEY_COMPUTERS, null), preferences.getString(KEY_CURRENT, null))

    fun current(): Computer? {
        val computers = all()
        val origin = preferences.getString(KEY_CURRENT, null)
        return computers.firstOrNull { it.origin == origin } ?: computers.firstOrNull()
    }

    fun find(origin: String): Computer? = all().firstOrNull { it.origin == origin }

    /** Adds or renames a computer. */
    fun put(origin: String, name: String?) = save(Computers.put(all(), origin, name))

    fun select(origin: String) = preferences.edit().putString(KEY_CURRENT, origin).apply()

    fun remove(origin: String) {
        val left = all().filter { it.origin != origin }
        val editor = preferences.edit().remove(KEY_PROTOCOL + origin)
        if (preferences.getString(KEY_CURRENT, null) == origin) editor.remove(KEY_CURRENT)
        editor.apply()
        save(left)
    }

    /** The phone gateway protocol version the computer's own page last reported, or null before it did. Shown in About. */
    fun protocolVersion(origin: String): Int? = preferences.getInt(KEY_PROTOCOL + origin, 0).takeIf { it > 0 }

    fun protocolVersion(origin: String, version: Int) = preferences.edit().putInt(KEY_PROTOCOL + origin, version).apply()

    private fun save(computers: List<Computer>) = preferences.edit().putString(KEY_COMPUTERS, Computers.encode(computers)).apply()

    private companion object {
        const val KEY_CURRENT = "origin"
        const val KEY_COMPUTERS = "computers"
        const val KEY_PROTOCOL = "protocol:"
    }
}
