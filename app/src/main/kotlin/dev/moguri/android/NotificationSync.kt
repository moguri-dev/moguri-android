package dev.moguri.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Delivers the computers' notifications without a foreground service, so nothing stays in the notification shade. While the app is on
 * screen it holds one connection to each computer that has notifications on, and they arrive at once. Otherwise Android runs short
 * checks ([BackgroundChecks]) that ask each computer for what the phone missed. No push service is used. Runs on the main thread.
 */
class NotificationSync(private val context: Context) : GatewayConnection.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val store = NotificationStore(context)
    private val notifier = Notifier(context, ComputerStore(context))
    private val client by lazy { OkHttpClient.Builder().pingInterval(PING_SECONDS, TimeUnit.SECONDS).build() }
    private val connections = mutableMapOf<String, GatewayConnection>()
    private val checkDone = mutableMapOf<Int, () -> Unit>()
    private var visible = false
    private var checking = false
    private var starting = false
    private var watchingNetwork = false
    private val checkTimeout = Runnable {
        Log.w(TAG, "A notification check did not finish in time.")
        finishCheck()
    }
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post { connections.values.forEach(GatewayConnection::networkAvailable) }
        }
    }

    init {
        BackgroundChecks.cancelLegacyAlarm(context)
    }

    /** The first screen of the app showed, or the last one went away. */
    fun appVisible(now: Boolean) {
        if (visible == now) return
        visible = now
        if (now) {
            finishCheck()
            BackgroundChecks.disarm(context)
        }
        sync()
    }

    /** Matches the connections and the schedule to what is stored: after a switch in the page, a removed computer, a restart or an update. */
    fun sync() {
        val links = store.links()
        notifier.keepOnly(links.map(NotificationLink::origin).toSet())
        for (link in links) if (!store.refusalShown(link.origin)) notifier.clearRefused(link.origin)
        if (links.isEmpty()) {
            finishCheck()
            closeAll()
            BackgroundChecks.cancel(context)
            return
        }
        BackgroundChecks.ensurePeriodic(context)
        if (visible) {
            watchNetwork(true)
            for (origin in connections.keys - links.map(NotificationLink::origin).toSet()) connections.remove(origin)?.close()
            for (link in links) {
                if (connections[link.origin]?.link == link) continue
                connections.remove(link.origin)?.close()
                connections[link.origin] = GatewayConnection(link, client, handler, store, this, persistent = true).also(GatewayConnection::connect)
            }
        } else if (!checking) {
            closeAll()
            store.checkStep = 0
            armNext()
        }
    }

    /** The alarm fired. The next one is set first, so that a job Android never runs cannot end the series. */
    fun alarmFired() {
        if (visible) return
        if (store.links().isEmpty()) return BackgroundChecks.cancel(context)
        armNext()
        BackgroundChecks.runNow(context)
    }

    /**
     * Asks every computer once for what the phone missed. Returns false when there is nothing to do; otherwise [done] is called when
     * the check is over. [job] names the caller for [stopCheck]; [periodic] is the job that only fills in for the alarms.
     */
    fun check(job: Int, periodic: Boolean, done: () -> Unit): Boolean {
        if (visible) return false
        val links = store.links()
        if (links.isEmpty()) {
            BackgroundChecks.cancel(context)
            return false
        }
        if (periodic) {
            if (!BackgroundChecks.armed(context)) armNext()
            if (!checking && !CheckRules.backstopDue(System.currentTimeMillis(), store.checkedAt)) return false
        }
        checkDone[job] = done
        if (checking) return true
        checking = true
        starting = true
        for (link in links) connections[link.origin] = GatewayConnection(link, client, handler, store, this, persistent = false).also(GatewayConnection::connect)
        starting = false
        handler.postDelayed(checkTimeout, CheckRules.TIMEOUT_MS)
        // Not at once: the caller has to hear first that the check began.
        handler.post(::finishCheckIfSettled)
        return true
    }

    /** Android ended this job early. The check goes on only while another job still waits for it. */
    fun stopCheck(job: Int) {
        checkDone.remove(job)
        if (checkDone.isEmpty()) finishCheck()
    }

    override fun onNotice(link: NotificationLink, notice: PhoneNotice) = notifier.show(link, notice)

    override fun onDismiss(link: NotificationLink, ids: List<String>) = notifier.dismiss(link, ids)

    override fun onStateChanged(link: NotificationLink, state: GatewayConnection.State) {
        if (state != GatewayConnection.State.CONNECTING) record(link, state)
        if (!starting) finishCheckIfSettled()
    }

    private fun finishCheckIfSettled() {
        if (checking && CheckRules.settled(connections.values.map(GatewayConnection::state))) finishCheck()
    }

    private fun record(link: NotificationLink, state: GatewayConnection.State) {
        store.contacted(link, Contact(state, System.currentTimeMillis()))
        when (CheckRules.refusal(state, store.refusalShown(link.origin), background = !visible)) {
            RefusalAction.ALERT -> {
                notifier.refused(link)
                store.refusalShown(link.origin, true)
            }
            RefusalAction.CLEAR -> {
                notifier.clearRefused(link.origin)
                store.refusalShown(link.origin, false)
            }
            RefusalAction.NONE -> Unit
        }
    }

    private fun finishCheck() {
        if (!checking) return
        checking = false
        handler.removeCallbacks(checkTimeout)
        for (connection in connections.values) if (connection.state == GatewayConnection.State.CONNECTING) record(connection.link, GatewayConnection.State.WAITING)
        closeAll()
        client.connectionPool.evictAll()
        store.checkedAt = System.currentTimeMillis()
        val done = checkDone.values.toList()
        checkDone.clear()
        done.forEach { it() }
    }

    private fun armNext() {
        val step = store.checkStep
        BackgroundChecks.arm(context, CheckRules.delayMs(step))
        store.checkStep = CheckRules.nextStep(step)
    }

    private fun closeAll() {
        watchNetwork(false)
        connections.values.forEach(GatewayConnection::close)
        connections.clear()
    }

    private fun watchNetwork(watch: Boolean) {
        if (watch == watchingNetwork) return
        watchingNetwork = watch
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (watch) manager.registerDefaultNetworkCallback(network) else manager.unregisterNetworkCallback(network)
    }

    private companion object {
        const val TAG = "MoguriNotify"
        const val PING_SECONDS = 30L
    }
}
