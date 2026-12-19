package dev.moguri.android

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Holds one connection to each computer that has notifications on, and turns their frames into Android notifications. It runs in the
 * foreground because Android stops background sockets; no push service is used.
 */
class NotificationService : Service(), GatewayConnection.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().pingInterval(PING_SECONDS, TimeUnit.SECONDS).build()
    private val connections = mutableMapOf<String, GatewayConnection>()
    private lateinit var store: NotificationStore
    private lateinit var computers: ComputerStore
    private var shownStatus: String? = null
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post { connections.values.forEach { it.retryNow(networkChanged = true) } }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = NotificationStore(this)
        computers = ComputerStore(this)
        channels()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val links = store.links()
        val status = statusNotification(statusText())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(STATUS_ID, status, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(STATUS_ID, status)
        }
        if (links.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        for (origin in connections.keys - links.map(NotificationLink::origin).toSet()) {
            connections.remove(origin)?.close()
            cancelAll(origin)
        }
        for (link in links) {
            if (connections[link.origin]?.link == link) continue
            connections.remove(link.origin)?.close()
            connections[link.origin] = GatewayConnection(link, client, handler, store, this).also(GatewayConnection::connect)
        }
        if (intent?.action == ACTION_RETRY) {
            // The alarm keeps the phone awake only for a moment; reconnecting takes a few round trips.
            getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "moguri:reconnect").acquire(RECONNECT_AWAKE_MS)
            connections.values.forEach { it.retryNow(networkChanged = false) }
        }
        onStateChanged()
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        getSystemService(AlarmManager::class.java).cancel(retryIntent())
        connections.keys.filter { store.link(it) == null }.forEach(::cancelAll)
        connections.values.forEach(GatewayConnection::close)
        connections.clear()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        super.onDestroy()
    }

    override fun onStateChanged() {
        val text = statusText()
        if (text != shownStatus) getSystemService(NotificationManager::class.java).notify(STATUS_ID, statusNotification(text))
        // A sleeping phone holds back the handler's timers, so an alarm that may run then backs them up.
        val alarms = getSystemService(AlarmManager::class.java)
        val due = connections.values.mapNotNull(GatewayConnection::dueAt).minOrNull()
        if (due == null) alarms.cancel(retryIntent()) else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, due + ALARM_GRACE_MS, retryIntent())
    }

    override fun onDismiss(link: NotificationLink, ids: List<String>) {
        val manager = getSystemService(NotificationManager::class.java)
        ids.forEach { manager.cancel(PhoneNotices.tag(link.origin, it), SESSION_ID) }
    }

    override fun onNotice(link: NotificationLink, notice: PhoneNotice) {
        val fixed = getString(
            when (notice.kind) {
                PhoneNotice.Kind.NEEDS_INPUT -> R.string.notify_needs_input
                PhoneNotice.Kind.FINISHED -> R.string.notify_finished
                PhoneNotice.Kind.FAILED -> R.string.notify_failed
                PhoneNotice.Kind.STOPPED -> R.string.notify_stopped
            },
        )
        // What a locked screen that hides sensitive content shows instead: never the session's name or its response.
        val public = sessionNotification(link, notice, getString(R.string.app_name), fixed).build()
        val notification = sessionNotification(link, notice, notice.title ?: getString(R.string.app_name), notice.body ?: fixed)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        // Posting needs the notification permission the page's switch asked for; without it Android drops the call.
        getSystemService(NotificationManager::class.java).notify(PhoneNotices.tag(link.origin, notice.id), SESSION_ID, notification)
    }

    private fun sessionNotification(link: NotificationLink, notice: PhoneNotice, title: String, text: String): Notification.Builder {
        val startUrl = notice.sessionId?.let { GatewayUrl.sessionUrl(link.origin, it) } ?: "${link.origin}/"
        return Notification.Builder(this, CHANNEL_SESSIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            // With one computer its name says nothing new.
            .setSubText(if (computers.all().size > 1) name(link.origin) else null)
            .setAutoCancel(true)
            // An update of one that is still showing stays quiet.
            .setOnlyAlertOnce(true)
            .setCategory(if (notice.kind == PhoneNotice.Kind.FAILED) Notification.CATEGORY_ERROR else Notification.CATEGORY_STATUS)
            .setContentIntent(PendingIntent.getActivity(this, 0, MainActivity.open(this, startUrl), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    }

    private fun name(origin: String) = computers.find(origin)?.name ?: Computers.defaultName(origin, emptyList())

    private fun cancelAll(origin: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag?.startsWith(PhoneNotices.tag(origin, "")) == true }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun channels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, getString(R.string.notify_channel_status), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        manager.createNotificationChannel(NotificationChannel(CHANNEL_SESSIONS, getString(R.string.notify_channel_sessions), NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** What needs attention first: a computer that refused this phone, then one out of reach, then the connected ones. */
    private fun statusText(): String {
        val names = connections.values.groupBy(GatewayConnection::state) { name(it.link.origin) }.mapValues { it.value.sorted().joinToString(", ") }
        val lines = listOf(
            GatewayConnection.State.REFUSED to R.string.notify_status_refused, GatewayConnection.State.WAITING to R.string.notify_status_waiting,
            GatewayConnection.State.CONNECTING to R.string.notify_status_connecting, GatewayConnection.State.CONNECTED to R.string.notify_status_connected,
        ).mapNotNull { (state, text) -> names[state]?.let { getString(text, it) } }
        return lines.joinToString("\n").ifEmpty { getString(R.string.notify_status_starting) }
    }

    private fun statusNotification(text: String): Notification {
        shownStatus = text
        return Notification.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notify_status_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun retryIntent(): PendingIntent =
        PendingIntent.getForegroundService(this, 0, Intent(this, NotificationService::class.java).setAction(ACTION_RETRY), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val TAG = "MoguriNotify"
        private const val ACTION_RETRY = "dev.moguri.android.RETRY"
        private const val CHANNEL_STATUS = "connection"
        private const val CHANNEL_SESSIONS = "sessions"
        private const val STATUS_ID = 1
        private const val SESSION_ID = 2
        private const val PING_SECONDS = 30L
        private const val ALARM_GRACE_MS = 5_000L
        private const val RECONNECT_AWAKE_MS = 20_000L

        /** Starts, refreshes or stops the connections to match what is stored. Safe to call from any thread. */
        fun sync(context: Context) {
            val intent = Intent(context, NotificationService::class.java)
            if (NotificationStore(context).links().isEmpty()) {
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
