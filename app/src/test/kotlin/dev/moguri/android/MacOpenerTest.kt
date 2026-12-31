package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MacOpenerTest {
    private val asked = mutableListOf<String>()
    private val helper = 200 to """{"app":"open-on-mac","apiVersion":1}"""

    private fun opener(vararg answers: Pair<Int, String>): MacOpener {
        val left = ArrayDeque(answers.toList())
        return MacOpener(pollMs = 0) { method, path ->
            asked += "$method $path"
            left.removeFirst().let { (status, body) -> MacOpener.Answer(status, body) }
        }
    }

    private fun state(state: String) = """{"id":"moguri","name":"Moguri","state":"$state"}"""

    @Test
    fun `looks for the helper next to a Tailscale address only`() {
        assertEquals("https://mac.example.ts.net:8445", MacOpener.helperFor("https://mac.example.ts.net"))
        assertEquals("https://mac.example.ts.net:8445", MacOpener.helperFor("https://mac.example.ts.net:8443"))
        for (other in listOf("https://mac.example.com", "https://ts.net.example.com", "http://mac.example.ts.net", "no address")) assertNull(other, MacOpener.helperFor(other))
    }

    @Test
    fun `is available when the helper may open Moguri`() {
        assertTrue(opener(helper, 200 to state("stopped")).available())
        assertEquals(listOf("GET identity", "GET apps/moguri"), asked)
    }

    @Test
    fun `is not available without the helper, or when it refuses`() {
        assertFalse(opener(502 to "").available())
        assertFalse(opener(200 to "<!doctype html>").available())
        assertFalse(opener(200 to """{"app":"generated"}""").available())
        assertFalse(opener(helper, 403 to """{"error":{"code":"identity_not_allowed","message":"Generated"}}""").available())
        assertFalse(MacOpener { _, _ -> throw IOException("Generated") }.available())
    }

    @Test
    fun `waits until Moguri runs`() {
        assertNull(opener(202 to state("starting"), 200 to state("starting"), 200 to state("running")).open())
        assertEquals(listOf("POST apps/moguri/open", "GET apps/moguri", "GET apps/moguri"), asked)
    }

    @Test
    fun `says why Moguri did not open`() {
        assertEquals("Not installed", opener(202 to state("starting"), 200 to """{"state":"stopped","error":"Not installed"}""").open())
        assertEquals("Not allowed", opener(403 to """{"error":{"code":"identity_not_allowed","message":"Not allowed"}}""").open())
        assertEquals("", opener(502 to "").open())
        assertEquals("", MacOpener { _, _ -> throw IOException("Generated") }.open())
    }
}
