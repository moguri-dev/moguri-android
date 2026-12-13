package dev.moguri.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Holds one connection to the computer's phone gateway while notifications are on, and turns each metadata-only frame
 * into an Android notification. It runs in the foreground because Android stops background sockets; no push service is used.
 */
class NotificationService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().pingInterval(PING_SECONDS, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var link: NotificationLink? = null
    private var attempt = 0
    private var generation = 0
    private val reconnect = Runnable { connect() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = NotificationStore(this).link()
        if (current == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        channels()
        val status = statusNotification(getString(R.string.notify_status_connecting))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(STATUS_ID, status, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(STATUS_ID, status)
        }
        if (current != link || socket == null) {
            link = current
            attempt = 0
            connect()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        generation++
        handler.removeCallbacks(reconnect)
        socket?.cancel()
        socket = null
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        super.onDestroy()
    }

    private fun connect() {
        handler.removeCallbacks(reconnect)
        socket?.cancel()
        val current = link ?: return
        val url = PhoneNotices.socketUrl(current.origin)
        if (url == null) {
            Log.e(TAG, "The stored gateway address is not an https origin; notifications stopped.")
            stopSelf()
            return
        }
        val mine = ++generation
        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(PhoneNotices.authenticate(current.token, current.profileId, current.protocolVersion))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handler.post {
                    if (mine != generation) return@post
                    when (val frame = PhoneNotices.parse(text)) {
                        PhoneFrame.Ready -> {
                            attempt = 0
                            status(getString(R.string.notify_status_connected))
                        }
                        is PhoneFrame.Notice -> show(current, frame.notice)
                        PhoneFrame.Unknown -> Log.w(TAG, "Ignored a gateway frame with an unexpected shape.")
                    }
                }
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

    private fun retry(mine: Int, refused: Boolean) {
        if (mine != generation) return
        socket = null
        attempt++
        status(getString(if (refused) R.string.notify_status_refused else R.string.notify_status_waiting))
        handler.postDelayed(reconnect, TimeUnit.SECONDS.toMillis(PhoneNotices.retryDelaySeconds(attempt, refused)))
    }

    private fun channels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, getString(R.string.notify_channel_status), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        manager.createNotificationChannel(NotificationChannel(CHANNEL_SESSIONS, getString(R.string.notify_channel_sessions), NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun open(startUrl: String?, requestCode: Int): PendingIntent {
        val intent = if (startUrl == null) Intent(this, MainActivity::class.java) else MainActivity.open(this, startUrl)
        return PendingIntent.getActivity(this, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun statusNotification(text: String): Notification = Notification.Builder(this, CHANNEL_STATUS)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.notify_status_title))
        .setContentText(text)
        .setOngoing(true)
        .setContentIntent(open(null, 0))
        .build()

    private fun status(text: String) {
        getSystemService(NotificationManager::class.java).notify(STATUS_ID, statusNotification(text))
    }

    private fun show(current: NotificationLink, notice: PhoneNotice) {
        val text = getString(
            when (notice.kind) {
                PhoneNotice.Kind.NEEDS_INPUT -> R.string.notify_needs_input
                PhoneNotice.Kind.FINISHED -> R.string.notify_finished
                PhoneNotice.Kind.FAILED -> R.string.notify_failed
            },
        )
        val startUrl = notice.sessionId?.let { GatewayUrl.sessionUrl(current.origin, it) }
        val notification = Notification.Builder(this, CHANNEL_SESSIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setAutoCancel(true)
            .setCategory(if (notice.kind == PhoneNotice.Kind.FAILED) Notification.CATEGORY_ERROR else Notification.CATEGORY_STATUS)
            .setContentIntent(open(startUrl, notice.id.hashCode()))
            .build()
        // Posting needs the notification permission the page's switch asked for; without it Android drops the call.
        getSystemService(NotificationManager::class.java).notify(notice.id, SESSION_ID, notification)
    }

    companion object {
        private const val TAG = "MoguriNotify"
        private const val CHANNEL_STATUS = "connection"
        private const val CHANNEL_SESSIONS = "sessions"
        private const val STATUS_ID = 1
        private const val SESSION_ID = 2
        private const val PING_SECONDS = 30L

        /** Starts, refreshes or stops the connection to match what is stored. Safe to call from any thread. */
        fun sync(context: Context) {
            val intent = Intent(context, NotificationService::class.java)
            if (NotificationStore(context).link() == null) {
                context.stopService(intent)
                return
            }
            try {
                context.startForegroundService(intent)
            } catch (error: IllegalStateException) {
                // Android refuses a foreground start from the background; the next time the app opens it starts.
                Log.w(TAG, "Could not start the notification connection from the background.", error)
            }
        }
    }
}
