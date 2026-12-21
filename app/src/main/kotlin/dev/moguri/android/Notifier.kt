package dev.moguri.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log

/** Turns what the computers say into Android notifications. None of them is ongoing: each one can be swiped away. */
class Notifier(private val context: Context, private val computers: ComputerStore) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        // Versions up to 0.3.0 kept a permanent "Moguri notifications" entry in this channel. Deleting it also removes that entry.
        try {
            manager.deleteNotificationChannel(LEGACY_CHANNEL_STATUS)
        } catch (error: SecurityException) {
            // Android refuses while it still counts a foreground service on the channel; the next start of the app tries again.
            Log.w(TAG, "Could not delete the old connection notification channel yet.", error)
        }
        manager.createNotificationChannel(NotificationChannel(CHANNEL_SESSIONS, context.getString(R.string.notify_channel_sessions), NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(CHANNEL_PROBLEMS, context.getString(R.string.notify_channel_problems), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun show(link: NotificationLink, notice: PhoneNotice) {
        val fixed = context.getString(
            when (notice.kind) {
                PhoneNotice.Kind.NEEDS_INPUT -> R.string.notify_needs_input
                PhoneNotice.Kind.FINISHED -> R.string.notify_finished
                PhoneNotice.Kind.FAILED -> R.string.notify_failed
                PhoneNotice.Kind.STOPPED -> R.string.notify_stopped
            },
        )
        // What a locked screen that hides sensitive content shows instead: never the session's name or its response.
        val public = sessionNotification(link, notice, context.getString(R.string.app_name), fixed).build()
        val notification = sessionNotification(link, notice, notice.title ?: context.getString(R.string.app_name), notice.body ?: fixed)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        // Posting needs the notification permission the page's switch asked for; without it Android drops the call.
        manager.notify(PhoneNotices.tag(link.origin, notice.id), SESSION_ID, notification)
    }

    fun dismiss(link: NotificationLink, ids: List<String>) = ids.forEach { manager.cancel(PhoneNotices.tag(link.origin, it), SESSION_ID) }

    /** The one notice about the connection itself: this computer no longer accepts the phone, and only opening it in the app can fix that. */
    fun refused(link: NotificationLink) {
        val text = context.getString(R.string.notify_refused, name(link.origin))
        val notification = Notification.Builder(context, CHANNEL_PROBLEMS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ERROR)
            .setContentIntent(open("${link.origin}/"))
            .build()
        manager.notify(link.origin, REFUSED_ID, notification)
    }

    fun clearRefused(origin: String) = manager.cancel(origin, REFUSED_ID)

    /** Removes what is still showing for computers that were removed or have notifications off. */
    fun keepOnly(origins: Set<String>) {
        manager.activeNotifications
            .filter { (it.id == SESSION_ID || it.id == REFUSED_ID) && PhoneNotices.originOf(it.tag) !in origins }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    private fun sessionNotification(link: NotificationLink, notice: PhoneNotice, title: String, text: String): Notification.Builder {
        val startUrl = notice.sessionId?.let { GatewayUrl.sessionUrl(link.origin, it) } ?: "${link.origin}/"
        return Notification.Builder(context, CHANNEL_SESSIONS)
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
            .setContentIntent(open(startUrl))
    }

    private fun open(startUrl: String): PendingIntent =
        PendingIntent.getActivity(context, 0, MainActivity.open(context, startUrl), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun name(origin: String) = computers.find(origin)?.name ?: Computers.defaultName(origin, emptyList())

    private companion object {
        const val TAG = "MoguriNotify"
        const val LEGACY_CHANNEL_STATUS = "connection"
        const val CHANNEL_SESSIONS = "sessions"

        // Not the deleted channel's ID: Android would bring that one back with its old, silent settings.
        const val CHANNEL_PROBLEMS = "problems"
        const val SESSION_ID = 2
        const val REFUSED_ID = 3
    }
}
