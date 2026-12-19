package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComputersTest {
    private val home = Computer("https://home-mac.example.ts.net", "Home")
    private val work = Computer("https://work-mac.example.ts.net:8443", "Work")

    @Test
    fun `the one address of an earlier version becomes the first computer`() {
        assertEquals(listOf(Computer(home.origin, "home-mac")), Computers.decode(null, home.origin))
        assertEquals(emptyList<Computer>(), Computers.decode(null, null))
        assertEquals(emptyList<Computer>(), Computers.decode(null, "http://home-mac.example.ts.net"))
    }

    @Test
    fun `a stored list comes back, and wins over the earlier address even when it is empty`() {
        assertEquals(listOf(home, work), Computers.decode(Computers.encode(listOf(home, work)), home.origin))
        assertEquals(emptyList<Computer>(), Computers.decode(Computers.encode(emptyList()), home.origin))
    }

    @Test
    fun `entries that are not https origins, and repeats, are dropped`() {
        val stored = """[{"origin":"http://a.ts.net","name":"A"},{"origin":"https://b.ts.net/path","name":"B"},{"name":"C"},7,{"origin":"https://d.ts.net","name":" "},{"origin":"https://d.ts.net","name":"Again"}]"""
        assertEquals(listOf(Computer("https://d.ts.net", "d")), Computers.decode(stored, null))
    }

    @Test
    fun `adding an address twice keeps one computer, and only a given name renames it`() {
        assertEquals(listOf(home, work), Computers.put(listOf(home, work), home.origin, " "))
        assertEquals(listOf(home.copy(name = "Den"), work), Computers.put(listOf(home, work), home.origin, " Den\n"))
    }

    @Test
    fun `a computer without a name is called after its host, or its address when that is taken`() {
        val one = Computers.put(emptyList(), "https://mac.home.ts.net", null)
        assertEquals(listOf("mac", "mac.work.ts.net"), Computers.put(one, "https://mac.work.ts.net", "").map(Computer::name))
        assertEquals("100.64.0.7", Computers.defaultName("https://100.64.0.7:8443", emptyList()))
    }

    @Test
    fun `names are single bounded lines`() {
        assertNull(Computers.cleanName("\n\t "))
        assertEquals(Computers.MAX_NAME_LENGTH, Computers.cleanName("n".repeat(90))?.length)
    }
}
