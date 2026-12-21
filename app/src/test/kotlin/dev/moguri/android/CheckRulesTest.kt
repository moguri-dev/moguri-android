package dev.moguri.android

import dev.moguri.android.GatewayConnection.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit.MINUTES

class CheckRulesTest {
    @Test
    fun `the first checks after leaving the app come quickly, then every ten minutes`() {
        assertEquals(listOf(1L, 2L, 5L, 10L, 10L), generateSequence(0, CheckRules::nextStep).take(5).map { CheckRules.delayMs(it) / MINUTES.toMillis(1) }.toList())
        assertEquals(CheckRules.delayMs(3), CheckRules.delayMs(Int.MAX_VALUE))
        assertEquals(CheckRules.nextStep(3), CheckRules.nextStep(Int.MAX_VALUE))
        assertEquals(CheckRules.delayMs(0), CheckRules.delayMs(-4))
    }

    @Test
    fun `the steady interval stays within what Android allows while the phone is idle`() {
        // Android fires at most one allow-while-idle alarm per nine minutes for an app, and a periodic job at most every fifteen.
        assertTrue(CheckRules.STEADY_MINUTES >= 9)
        assertTrue(CheckRules.PERIODIC_MINUTES >= 15)
    }

    @Test
    fun `the periodic job fills in only when no check ran lately`() {
        val now = 1_800_000_000_000L
        assertFalse(CheckRules.backstopDue(now, now - MINUTES.toMillis(4)))
        assertFalse(CheckRules.backstopDue(now, now))
        assertTrue(CheckRules.backstopDue(now, now - MINUTES.toMillis(10)))
        assertTrue(CheckRules.backstopDue(now, 0))
        // A clock that was set back must not hold checks off.
        assertTrue(CheckRules.backstopDue(now, now + MINUTES.toMillis(90)))
    }

    @Test
    fun `a check is over once no computer is still connecting`() {
        assertTrue(CheckRules.settled(emptyList()))
        assertTrue(CheckRules.settled(listOf(State.CONNECTED, State.WAITING, State.REFUSED)))
        assertFalse(CheckRules.settled(listOf(State.CONNECTED, State.CONNECTING)))
    }

    @Test
    fun `a refusal alerts once, only from the background, and clears when the computer accepts again`() {
        assertEquals(RefusalAction.ALERT, CheckRules.refusal(State.REFUSED, alerted = false, background = true))
        assertEquals(RefusalAction.NONE, CheckRules.refusal(State.REFUSED, alerted = true, background = true))
        // On screen the page itself hands over a fresh credential a moment later.
        assertEquals(RefusalAction.NONE, CheckRules.refusal(State.REFUSED, alerted = false, background = false))
        assertEquals(RefusalAction.CLEAR, CheckRules.refusal(State.CONNECTED, alerted = true, background = false))
        assertEquals(RefusalAction.CLEAR, CheckRules.refusal(State.CONNECTED, alerted = true, background = true))
        assertEquals(RefusalAction.NONE, CheckRules.refusal(State.CONNECTED, alerted = false, background = true))
        // Out of reach says nothing about the pairing.
        assertEquals(RefusalAction.NONE, CheckRules.refusal(State.WAITING, alerted = true, background = true))
    }

    @Test
    fun `the last contact with a computer is stored whole or not at all`() {
        val contact = Contact(State.REFUSED, 1_800_000_000_000L)
        assertEquals(contact, Contacts.decode(Contacts.encode(contact)))
        for (stored in listOf("", "REFUSED", "REFUSED@", "RENAMED@5", "CONNECTED@soon", "CONNECTING@5", "WAITING@-1")) assertNull(Contacts.decode(stored))
    }
}
