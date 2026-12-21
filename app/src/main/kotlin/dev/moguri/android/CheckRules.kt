package dev.moguri.android

import java.util.concurrent.TimeUnit

enum class RefusalAction { ALERT, CLEAR, NONE }

/** The last answer of one computer, shown in About. */
data class Contact(val state: GatewayConnection.State, val at: Long)

/** The stored form of a [Contact]. Pure, so it is unit tested on the JVM. */
object Contacts {
    fun encode(contact: Contact): String = "${contact.state.name}@${contact.at}"

    fun decode(stored: String): Contact? {
        val state = GatewayConnection.State.entries.firstOrNull { it.name == stored.substringBefore('@') && it != GatewayConnection.State.CONNECTING } ?: return null
        val at = stored.substringAfter('@', "").toLongOrNull()?.takeIf { it >= 0 } ?: return null
        return Contact(state, at)
    }
}

/**
 * When and how the phone asks its computers for missed notifications while the app is not on screen. Android allows no lasting
 * connection without a permanent notification, so these checks are what a closed app gets. Pure, so it is unit tested on the JVM.
 */
object CheckRules {
    /** Minutes before each of the first checks after the app left the screen: a session often ends soon after. */
    private val FIRST_MINUTES = listOf(1L, 2L, 5L)

    /** Android fires at most one allow-while-idle alarm per nine minutes for an app while the phone is idle. */
    const val STEADY_MINUTES = 10L

    /** The shortest period Android accepts for a periodic job. */
    const val PERIODIC_MINUTES = 15L

    /** A check that takes longer is given up: an unreachable computer must not use up Android's allowance for background work. */
    const val TIMEOUT_MS = 10_000L

    fun delayMs(step: Int): Long = TimeUnit.MINUTES.toMillis(FIRST_MINUTES.getOrElse(step.coerceAtLeast(0)) { STEADY_MINUTES })

    fun nextStep(step: Int): Int = minOf(step.coerceAtLeast(0), FIRST_MINUTES.size - 1) + 1

    /** The periodic job only fills in when the alarms led to no check lately. A clock that was set back counts as due. */
    fun backstopDue(now: Long, lastCheck: Long): Boolean = now - lastCheck !in 0 until TimeUnit.MINUTES.toMillis(STEADY_MINUTES)

    fun settled(states: Collection<GatewayConnection.State>): Boolean = states.none { it == GatewayConnection.State.CONNECTING }

    /**
     * A computer that refuses this phone needs the person: one alert, then silence until it accepts again. Only a background check
     * alerts, because on screen the page hands over a fresh credential and protocol version a moment after the app opens.
     */
    fun refusal(state: GatewayConnection.State, alerted: Boolean, background: Boolean): RefusalAction = when {
        state == GatewayConnection.State.REFUSED && !alerted && background -> RefusalAction.ALERT
        state == GatewayConnection.State.CONNECTED && alerted -> RefusalAction.CLEAR
        else -> RefusalAction.NONE
    }
}
