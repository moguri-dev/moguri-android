package dev.moguri.android

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One computer whose Moguri this phone steers. [origin] identifies it everywhere; [name] is the person's own label. */
data class Computer(val origin: String, val name: String)

/**
 * The list of computers and its stored form. Every computer is a different https origin, so the WebView already keeps its pairing,
 * cache and service worker apart from the others. Pure, so it is unit tested on the JVM.
 */
object Computers {
    const val MAX_NAME_LENGTH = 40

    fun encode(computers: List<Computer>): String =
        JSONArray(computers.map { JSONObject().put("origin", it.origin).put("name", it.name) }).toString()

    /** The stored list. Before it existed the app remembered one address, [legacyOrigin]: that computer keeps its pairing and gets a name. */
    fun decode(stored: String?, legacyOrigin: String?): List<Computer> {
        if (stored == null) return listOfNotNull(legacyOrigin?.takeIf(::isOrigin)?.let { Computer(it, defaultName(it, emptyList())) })
        val array = try {
            JSONArray(stored)
        } catch (_: JSONException) {
            return decode(null, legacyOrigin)
        }
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { entry ->
            val origin = entry.optString("origin").takeIf(::isOrigin) ?: return@mapNotNull null
            Computer(origin, cleanName(entry.optString("name")) ?: defaultName(origin, emptyList()))
        }.distinctBy(Computer::origin)
    }

    /** Adds a computer, or renames it when it is already there. Without a [name] a new one is called after its host. */
    fun put(computers: List<Computer>, origin: String, name: String?): List<Computer> {
        val given = name?.let(::cleanName)
        if (computers.any { it.origin == origin }) return computers.map { if (it.origin == origin && given != null) it.copy(name = given) else it }
        return computers + Computer(origin, given ?: defaultName(origin, computers.map(Computer::name)))
    }

    /** "my-mac" for `https://my-mac.example.ts.net`, or the whole address when another computer already has that name. */
    fun defaultName(origin: String, taken: List<String>): String {
        val address = origin.removePrefix("https://")
        val host = address.substringBefore(':')
        val label = if (host.all { it.isDigit() || it == '.' }) host else host.substringBefore('.')
        return if (label in taken) address else label
    }

    fun cleanName(name: String): String? = name.replace(Regex("\\p{Cntrl}+"), " ").trim().take(MAX_NAME_LENGTH).trim().takeIf { it.isNotEmpty() }

    private fun isOrigin(value: String) = GatewayUrl.originOf(value) == value
}
