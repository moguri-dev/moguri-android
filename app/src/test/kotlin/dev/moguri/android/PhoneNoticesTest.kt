package dev.moguri.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneNoticesTest {
    @Test
    fun `socket URL comes only from a normalized https origin`() {
        assertEquals("wss://host.ts.net/phone/v1/notifications", PhoneNotices.socketUrl("https://host.ts.net"))
        assertEquals("wss://host.ts.net:8443/phone/v1/notifications", PhoneNotices.socketUrl("https://host.ts.net:8443"))
        assertNull(PhoneNotices.socketUrl("http://host.ts.net"))
        assertNull(PhoneNotices.socketUrl("https://host.ts.net/path"))
    }

    @Test
    fun `authenticate frame has exactly the gateway's fields`() {
        val link = NotificationLink("https://host.ts.net", "generated-token", "generated-profile", 132)
        val frame = JSONObject(PhoneNotices.authenticate(link, 41))
        assertEquals(setOf("type", "protocolVersion", "token", "after", "profileId"), frame.keys().asSequence().toSet())
        assertEquals("authenticate", frame.getString("type"))
        assertEquals(132, frame.getInt("protocolVersion"))
        assertEquals(41, frame.getInt("after"))
    }

    @Test
    fun `every kind of notification is read, with its position`() {
        for (kind in PhoneNotice.Kind.entries) {
            assertEquals(
                PhoneFrame.Notice(7, PhoneNotice("generated-attention", kind, "generated-session")),
                PhoneNotices.parse("""{"type":"notification","seq":7,"notification":{"id":"generated-attention","kind":"${kind.wire}","sessionId":"generated-session","at":"2026-01-02T09:00:00.000Z"}}"""),
            )
        }
        assertEquals(setOf("needs-input", "finished", "failed", "stopped"), PhoneNotice.Kind.entries.map { it.wire }.toSet())
        assertEquals(
            PhoneFrame.Notice(7, PhoneNotice("generated-attention", PhoneNotice.Kind.FAILED, null)),
            PhoneNotices.parse("""{"type":"notification","seq":7,"notification":{"id":"generated-attention","kind":"failed","sessionId":null}}"""),
        )
    }

    @Test
    fun `title and body are single bounded lines, and absent when the computer sends none`() {
        val frame = PhoneNotices.parse("""{"type":"notification","seq":8,"notification":{"id":"a","kind":"finished","sessionId":"s","title":" Generated\n name ","body":"${"x".repeat(900)}"}}""") as PhoneFrame.Notice
        assertEquals("Generated name", frame.notice.title)
        assertEquals(500, frame.notice.body?.length)
        val bare = PhoneNotices.parse("""{"type":"notification","seq":8,"notification":{"id":"a","kind":"finished","sessionId":"s","title":null,"body":" "}}""") as PhoneFrame.Notice
        assertNull(bare.notice.title)
        assertNull(bare.notice.body)
    }

    @Test
    fun `ready and dismiss frames are read, everything else is ignored`() {
        assertEquals(PhoneFrame.Ready(12), PhoneNotices.parse("""{"type":"ready","seq":12}"""))
        assertEquals(PhoneFrame.Dismiss(13, listOf("a", "b")), PhoneNotices.parse("""{"type":"dismiss","seq":13,"ids":["a","","b"]}"""))
        for (text in listOf("""{"type":"ready"}""", """{"type":"dismiss","seq":1}""", """{"type":"notification","seq":1,"notification":{"id":"a","kind":"renamed"}}""", """{"type":"event","seq":1}""", "not json")) {
            assertEquals(PhoneFrame.Unknown, PhoneNotices.parse(text))
        }
    }

    @Test
    fun `the same notification ID on two computers has two tags`() {
        assertNotEquals(PhoneNotices.tag("https://home.ts.net", "a"), PhoneNotices.tag("https://work.ts.net", "a"))
        // Removing a computer clears the tags that start with its own: a port must not make one computer's a prefix of another's.
        assertFalse(PhoneNotices.tag("https://home.ts.net:8443", "a").startsWith(PhoneNotices.tag("https://home.ts.net", "")))
        // A removed computer's notifications are found by the computer in their tag, also when an ID has a # of its own.
        assertEquals("https://home.ts.net:8443", PhoneNotices.originOf(PhoneNotices.tag("https://home.ts.net:8443", "a#b")))
        assertEquals("https://home.ts.net", PhoneNotices.originOf("https://home.ts.net"))
        assertNull(PhoneNotices.originOf(null))
    }

    @Test
    fun `a stored link comes back for its own computer only when it is whole`() {
        val link = NotificationLink("https://home.ts.net", "generated-token", "generated-profile", 134)
        assertEquals(link, NotificationLinks.decode(link.origin, NotificationLinks.encode(link)))
        for (stored in listOf("not json", "{}", """{"token":"","profileId":"p","protocolVersion":134}""", """{"token":"t","profileId":"p","protocolVersion":0}""")) {
            assertNull(NotificationLinks.decode(link.origin, stored))
        }
    }

    @Test
    fun `reconnects back off to five minutes, and a refusal waits the longest at once`() {
        assertEquals(listOf(2L, 4L, 8L, 16L), (1..4).map { PhoneNotices.retryDelaySeconds(it, refused = false) })
        assertEquals(300L, PhoneNotices.retryDelaySeconds(20, refused = false))
        assertEquals(300L, PhoneNotices.retryDelaySeconds(1, refused = true))
    }

    @Test
    fun `a notification opens its session in the client`() {
        assertEquals("https://host.ts.net/#session=generated%20session", GatewayUrl.sessionUrl("https://host.ts.net", "generated session"))
        val parsed = GatewayUrl.parse("https://host.ts.net/#session=generated-session") as GatewayInput.Valid
        assertEquals("https://host.ts.net/#session=generated-session", parsed.startUrl)
    }
}
