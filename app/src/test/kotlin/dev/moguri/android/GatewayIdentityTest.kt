package dev.moguri.android

import dev.moguri.android.GatewayIdentity.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class GatewayIdentityTest {
    @Test
    fun `the gateway is known by its name or by its own refusals`() {
        assertEquals(Verdict.MOGURI, GatewayIdentity.verdict(200, """{"app":"moguri"}"""))
        assertEquals(Verdict.MOGURI, GatewayIdentity.verdict(401, """{"error":{"code":"device_unknown","message":"Generated"}}"""))
        assertEquals(Verdict.MOGURI, GatewayIdentity.verdict(403, """{"error":{"code":"identity_not_allowed","message":"Generated"}}"""))
    }

    @Test
    fun `another app at the address is refused`() {
        assertEquals(Verdict.OTHER_APP, GatewayIdentity.verdict(200, "<!doctype html><title>Generated app</title>"))
        assertEquals(Verdict.OTHER_APP, GatewayIdentity.verdict(302, ""))
        assertEquals(Verdict.OTHER_APP, GatewayIdentity.verdict(200, """{"app":"generated"}"""))
        assertEquals(Verdict.OTHER_APP, GatewayIdentity.verdict(401, """{"error":{"code":"unauthorized","message":"Generated"}}"""))
        assertEquals(Verdict.OTHER_APP, GatewayIdentity.verdict(404, """{"error":{"code":"not_found","message":"Generated"}}"""))
        assertEquals(Verdict.OTHER_APP, GatewayIdentity.verdict(404, """{"error":"not found"}"""))
    }

    @Test
    fun `a forward without a backend means Moguri is not running`() {
        assertEquals(Verdict.NOT_RUNNING, GatewayIdentity.verdict(502, ""))
    }
}
