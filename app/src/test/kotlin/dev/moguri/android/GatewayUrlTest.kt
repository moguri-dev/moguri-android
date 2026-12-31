package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GatewayUrlTest {
    private fun valid(input: String) = GatewayUrl.parse(input) as GatewayInput.Valid
    private fun reason(input: String) = (GatewayUrl.parse(input) as GatewayInput.Invalid).reason

    @Test
    fun `bare host gets https and a root start URL`() {
        val parsed = valid("  my-mac.example.ts.net  ")
        assertEquals("https://my-mac.example.ts.net", parsed.origin)
        assertEquals("https://my-mac.example.ts.net/", parsed.startUrl)
    }

    @Test
    fun `host is lower-cased and a trailing dot dropped`() {
        assertEquals("https://my-mac.example.ts.net", valid("HTTPS://My-Mac.Example.TS.NET./").origin)
    }

    @Test
    fun `default port is dropped and other ports are kept`() {
        assertEquals("https://host.ts.net", valid("https://host.ts.net:443").origin)
        assertEquals("https://host.ts.net:8443", valid("https://host.ts.net:8443/x").origin)
    }

    @Test
    fun `path and query are ignored because the client is served from the root`() {
        assertEquals("https://host.ts.net/", valid("https://host.ts.net/sessions/abc?x=1").startUrl)
    }

    @Test
    fun `pairing fragment is kept so the client pre-fills the code`() {
        assertEquals("https://host.ts.net/#pair=ABCD-2345", valid("https://host.ts.net/#pair=ABCD-2345").startUrl)
        assertEquals("https://host.ts.net/", valid("https://host.ts.net/#other").startUrl)
    }

    @Test
    fun `a scanned pairing code of a tailnet computer is taken as it is`() {
        assertEquals("https://my-mac.example.ts.net/#pair=ABCD-2345", GatewayUrl.scanned("https://my-mac.example.ts.net/#pair=ABCD-2345")?.startUrl)
        assertEquals("https://my-mac.example.ts.net:8443", GatewayUrl.scanned(" https://my-mac.example.ts.net:8443/#pair=ABCD-2345\n")?.origin)
    }

    @Test
    fun `any other scanned code is refused`() {
        for (text in listOf(
            "", "ABCD-2345", "my-mac.example.ts.net/#pair=ABCD-2345", "https://my-mac.example.ts.net/", "https://my-mac.example.ts.net/#pair=",
            "https://my-mac.example.ts.net/#session=abc", "http://my-mac.example.ts.net/#pair=ABCD-2345", "https://example.invalid/#pair=ABCD-2345",
            "https://my-mac.example.ts.net.example.invalid/#pair=ABCD-2345", "https://example-ts.net/#pair=ABCD-2345", "https://me:secret@my-mac.example.ts.net/#pair=ABCD-2345",
        )) assertNull(text, GatewayUrl.scanned(text))
    }

    @Test
    fun `invalid inputs explain why`() {
        assertEquals(GatewayInput.Reason.EMPTY, reason("   "))
        assertEquals(GatewayInput.Reason.NOT_HTTPS, reason("http://host.ts.net"))
        assertEquals(GatewayInput.Reason.NOT_HTTPS, reason("ftp://host.ts.net"))
        assertEquals(GatewayInput.Reason.CREDENTIALS, reason("https://me:secret@host.ts.net"))
        assertEquals(GatewayInput.Reason.NO_HOST, reason("https:///path"))
        assertEquals(GatewayInput.Reason.MALFORMED, reason("https://host name.ts.net"))
        assertEquals(GatewayInput.Reason.MALFORMED, reason("https://host.ts.net:99999"))
    }

    @Test
    fun `originOf matches only the same https origin`() {
        val origin = valid("host.ts.net").origin
        assertEquals(origin, GatewayUrl.originOf("https://HOST.ts.net/phone/v1/snapshot"))
        assertEquals("https://host.ts.net:8443", GatewayUrl.originOf("https://host.ts.net:8443/"))
        assertEquals("https://evil.ts.net", GatewayUrl.originOf("https://evil.ts.net/"))
        assertNull(GatewayUrl.originOf("http://host.ts.net/"))
        assertNull(GatewayUrl.originOf("javascript:alert(1)"))
        assertNull(GatewayUrl.originOf("intent://host.ts.net#Intent;end"))
    }
}
