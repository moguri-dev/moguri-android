package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileChooserTest {
    private val origin = "https://home-mac.example.ts.net"
    private val scheme: (String) -> String? = { uri -> uri.substringBefore(':', "").ifEmpty { null } }
    private val extensions = mapOf("pdf" to "application/pdf", "png" to "image/png")

    @Test
    fun `only the page of the computer this screen shows gets a picker`() {
        assertTrue(FileChooser.allowed("$origin/", origin))
        assertTrue(FileChooser.allowed("$origin/#session=generated-session", origin))
        assertTrue(FileChooser.allowed("https://HOME-MAC.example.ts.net:443/chat", origin))
        assertFalse(FileChooser.allowed(null, origin))
        assertFalse(FileChooser.allowed("", origin))
        assertFalse(FileChooser.allowed("about:blank", origin))
        assertFalse(FileChooser.allowed("data:text/html,generated", origin))
        assertFalse(FileChooser.allowed("file:///data/generated.html", origin))
        assertFalse(FileChooser.allowed("http://home-mac.example.ts.net/", origin))
        assertFalse(FileChooser.allowed("https://home-mac.example.ts.net:8443/", origin))
        assertFalse(FileChooser.allowed("https://work-mac.example.ts.net/", origin))
        assertFalse(FileChooser.allowed("https://home-mac.example.ts.net.other.example/", origin))
        assertFalse(FileChooser.allowed("https://other.example/?next=$origin/", origin))
    }

    @Test
    fun `the picker is asked for the types the input accepts`() {
        assertEquals(listOf("image/png", "image/jpeg", "image/webp"), FileChooser.mimeTypes(listOf("image/png", "image/jpeg", "image/webp"), extensions::get))
        // Some WebViews hand the whole accept attribute over as one entry.
        assertEquals(listOf("image/png", "image/jpeg"), FileChooser.mimeTypes(listOf("image/png, IMAGE/JPEG ,image/png"), extensions::get))
        assertEquals(listOf("application/pdf", "image/*"), FileChooser.mimeTypes(listOf(".PDF", "image/*"), extensions::get))
    }

    @Test
    fun `an input without usable types gets every file`() {
        assertEquals(listOf("*/*"), FileChooser.mimeTypes(emptyList(), extensions::get))
        assertEquals(listOf("*/*"), FileChooser.mimeTypes(listOf("", " "), extensions::get))
        assertEquals(listOf("*/*"), FileChooser.mimeTypes(listOf(".generated", "not a type", "image/"), extensions::get))
    }

    @Test
    fun `a cancelled or empty pick is no files`() {
        assertNull(FileChooser.picked(ok = false, candidates = listOf("content://generated.documents/1"), multiple = true, scheme = scheme))
        assertNull(FileChooser.picked(ok = true, candidates = emptyList(), multiple = true, scheme = scheme))
        assertNull(FileChooser.picked(ok = true, candidates = listOf(null), multiple = false, scheme = scheme))
    }

    @Test
    fun `picked files reach the page once each and in order`() {
        val one = "content://generated.documents/1"
        val two = "content://generated.documents/2"
        assertEquals(listOf(one), FileChooser.picked(ok = true, candidates = listOf(one), multiple = false, scheme = scheme))
        assertEquals(listOf(one, two), FileChooser.picked(ok = true, candidates = listOf(one, null, two, one), multiple = true, scheme = scheme))
        // An input without `multiple` never gets more than one, whatever the picker returned.
        assertEquals(listOf(one), FileChooser.picked(ok = true, candidates = listOf(one, two), multiple = false, scheme = scheme))
    }

    @Test
    fun `only content the picker grants is handed over, never a path into this app's own files`() {
        val granted = "content://generated.documents/1"
        val candidates = listOf("file:///data/data/dev.moguri.android/shared_prefs/notifications.xml", granted, "https://other.example/x", "generated")
        assertEquals(listOf(granted), FileChooser.picked(ok = true, candidates = candidates, multiple = true, scheme = scheme))
        assertNull(FileChooser.picked(ok = true, candidates = listOf("file:///sdcard/generated.txt"), multiple = true, scheme = scheme))
        assertEquals(listOf("CONTENT://generated.documents/1"), FileChooser.picked(ok = true, candidates = listOf("CONTENT://generated.documents/1"), multiple = false, scheme = scheme))
    }

    @Test
    fun `every request is answered exactly once`() {
        val requests = FileChooserRequests<String>()
        val answers = mutableListOf<List<String>?>()
        assertFalse(requests.waiting)
        requests.begin(answers::add)
        assertTrue(requests.waiting)
        assertEquals(emptyList<List<String>?>(), answers)

        requests.finish(listOf("content://generated.documents/1"))
        assertFalse(requests.waiting)
        // A second result, or the screen closing afterwards, must not answer again.
        requests.finish(listOf("content://generated.documents/2"))
        requests.finish(null)
        assertEquals(listOf<List<String>?>(listOf("content://generated.documents/1")), answers)
    }

    @Test
    fun `a new request first answers the one still waiting with nothing`() {
        val requests = FileChooserRequests<String>()
        val first = mutableListOf<List<String>?>()
        val second = mutableListOf<List<String>?>()
        requests.begin(first::add)
        requests.begin(second::add)
        assertEquals(listOf<List<String>?>(null), first)
        assertEquals(emptyList<List<String>?>(), second)

        requests.finish(listOf("content://generated.documents/1"))
        assertEquals(listOf<List<String>?>(null), first)
        assertEquals(listOf<List<String>?>(listOf("content://generated.documents/1")), second)
    }

    @Test
    fun `a request made from inside an answer is not lost or answered twice`() {
        val requests = FileChooserRequests<String>()
        val later = mutableListOf<List<String>?>()
        requests.begin { requests.begin(later::add) }
        requests.finish(null)
        assertTrue(requests.waiting)
        assertEquals(emptyList<List<String>?>(), later)
        requests.finish(null)
        assertEquals(listOf<List<String>?>(null), later)
    }

    @Test
    fun `nothing happens when no request waits`() {
        FileChooserRequests<String>().finish(listOf("content://generated.documents/1"))
    }
}
