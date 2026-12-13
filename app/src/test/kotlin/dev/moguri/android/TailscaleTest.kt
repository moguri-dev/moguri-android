package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TailscaleTest {
    @Test
    fun `nothing is offered while a VPN is up`() {
        assertNull(Tailscale.promptFor(vpnActive = true, installed = true))
        assertNull(Tailscale.promptFor(vpnActive = true, installed = false))
    }

    @Test
    fun `connecting is offered when Tailscale is installed but no VPN is up`() {
        assertEquals(Tailscale.Prompt.CONNECT, Tailscale.promptFor(vpnActive = false, installed = true))
    }

    @Test
    fun `installing is offered when Tailscale is missing`() {
        assertEquals(Tailscale.Prompt.INSTALL, Tailscale.promptFor(vpnActive = false, installed = false))
    }
}
