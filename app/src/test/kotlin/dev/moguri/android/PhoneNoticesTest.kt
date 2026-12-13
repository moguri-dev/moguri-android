package dev.moguri.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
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
        val frame = JSONObject(PhoneNotices.authenticate("generated-token", "generated-profile", 132))
        assertEquals(setOf("type", "protocolVersion", "token", "after", "profileId"), frame.keys().asSequence().toSet())
        assertEquals("authenticate", frame.getString("type"))
        assertEquals(132, frame.getInt("protocolVersion"))
        assertEquals(0, frame.getInt("after"))
    }

    @Test
    fun `ready and notification frames are read, everything else is ignored`() {
        assertEquals(PhoneFrame.Ready, PhoneNotices.parse("""{"type":"ready"}"""))
        assertEquals(
            PhoneFrame.Notice(PhoneNotice("generated-attention", PhoneNotice.Kind.NEEDS_INPUT, "generated-session")),
            PhoneNotices.parse("""{"type":"notification","notification":{"id":"generated-attention","kind":"needs-input","sessionId":"generated-session","at":"2026-01-02T09:00:00.000Z"}}"""),
        )
        assertEquals(
            PhoneFrame.Notice(PhoneNotice("generated-attention", PhoneNotice.Kind.FAILED, null)),
            PhoneNotices.parse("""{"type":"notification","notification":{"id":"generated-attention","kind":"failed","sessionId":null}}"""),
        )
        assertEquals(PhoneFrame.Unknown, PhoneNotices.parse("""{"type":"notification","notification":{"id":"generated-attention","kind":"renamed"}}"""))
        assertEquals(PhoneFrame.Unknown, PhoneNotices.parse("""{"type":"event","event":{}}"""))
        assertEquals(PhoneFrame.Unknown, PhoneNotices.parse("not json"))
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
