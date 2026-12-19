package dev.moguri.android

import android.os.Handler
import android.os.SystemClock
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * One computer's notification connection. It asks for what it missed since the last event it handled and remembers its position, so
 * nothing is lost while the phone sleeps or the computer is away. Everything except the socket callbacks runs on [handler]'s thread.
 */
class GatewayConnection(
    val link: NotificationLink,
    private val client: OkHttpClient,
    private val handler: Handler,
    private val store: NotificationStore,
    private val listener: Listener,
) {
    enum class State { CONNECTING, CONNECTED, WAITING, REFUSED }
    interface Listener {
        fun onNotice(link: NotificationLink, notice: PhoneNotice)
        fun onDismiss(link: NotificationLink, ids: List<String>)
        fun onStateChanged()
    }

    var state = State.CONNECTING
        private set

    /**
     * When to connect anew, on the elapsed-time clock, or null while connecting. Connected ones do it now and then too: a sleeping
     * phone does not send pings, so it cannot notice a connection that died silently.
     */
    var dueAt: Long? = null
        private set
    private var socket: WebSocket? = null
    private var attempt = 0
    private var generation = 0
    private var caughtUp = false

    /** Missed events already shown while catching up, in case the connection breaks half way and they come again. */
    private val shown = mutableSetOf<Long>()
    private val reconnect = Runnable { connect() }

    fun connect() {
        handler.removeCallbacks(reconnect)
        socket?.cancel()
        dueAt = null
        caughtUp = false
        val mine = ++generation
        val url = PhoneNotices.socketUrl(link.origin)
        if (url == null) {
            Log.e(TAG, "A stored gateway address is not an https origin; its notifications stopped.")
            return change(State.REFUSED)
        }
        // A recheck of a working connection is not worth showing.
        if (state != State.CONNECTED) change(State.CONNECTING)
        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(PhoneNotices.authenticate(link, store.after(link.origin)))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handler.post { if (mine == generation) receive(PhoneNotices.parse(text)) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.w(TAG, "The gateway closed the notification connection (code $code).")
                handler.post { retry(mine, refused = code == PhoneNotices.CLOSE_POLICY) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "The notification connection failed: ${t.javaClass.simpleName} ${response?.code ?: ""}")
                handler.post { retry(mine, refused = false) }
            }
        })
    }

    /** The network is back, or an alarm woke the phone: do not wait for the rest of the delay. */
    fun retryNow(networkChanged: Boolean) {
        val due = dueAt ?: return
        when {
            networkChanged && state == State.WAITING -> attempt = 0
            due > SystemClock.elapsedRealtime() -> return
        }
        connect()
    }

    fun close() {
        generation++
        handler.removeCallbacks(reconnect)
        socket?.cancel()
        socket = null
    }

    private fun receive(frame: PhoneFrame) {
        when (frame) {
            is PhoneFrame.Ready -> {
                attempt = 0
                caughtUp = true
                shown.clear()
                dueAt = SystemClock.elapsedRealtime() + RECHECK_MS
                // Not the highest one seen: after a restored or new database the computer counts from a lower number.
                store.handled(link, frame.seq)
                change(State.CONNECTED)
            }
            is PhoneFrame.Notice -> {
                if (caughtUp || shown.add(frame.seq)) listener.onNotice(link, frame.notice)
                handled(frame.seq)
            }
            is PhoneFrame.Dismiss -> {
                listener.onDismiss(link, frame.ids)
                handled(frame.seq)
            }
            PhoneFrame.Unknown -> Log.w(TAG, "Ignored a gateway frame with an unexpected shape.")
        }
    }

    /** Missed events arrive out of order, so a position counts only once all of them are here. */
    private fun handled(seq: Long) {
        if (caughtUp) store.handled(link, seq)
    }

    private fun retry(mine: Int, refused: Boolean) {
        if (mine != generation) return
        socket = null
        val delay = TimeUnit.SECONDS.toMillis(PhoneNotices.retryDelaySeconds(++attempt, refused))
        dueAt = SystemClock.elapsedRealtime() + delay
        handler.postDelayed(reconnect, delay)
        change(if (refused) State.REFUSED else State.WAITING)
    }

    private fun change(next: State) {
        state = next
        listener.onStateChanged()
    }

    private companion object {
        const val TAG = "MoguriNotify"
        const val RECHECK_MS = 15L * 60 * 1000
    }
}
