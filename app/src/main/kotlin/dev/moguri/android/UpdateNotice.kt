package dev.moguri.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context

/** The notification that says an update is ready. A tap opens the app and starts the install. */
class UpdateNotice(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannel() =
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.notify_channel_updates), NotificationManager.IMPORTANCE_DEFAULT))

    /** Returns false when the person does not let Moguri show notifications. */
    fun show(version: String): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        val install = PendingIntent.getActivity(context, 0, AboutActivity.install(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_ready_title, version))
            .setContentText(context.getString(R.string.update_ready_text))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setContentIntent(install)
            .build()
        manager.notify(ID, notification)
        return true
    }

    fun clear() = manager.cancel(ID)

    private companion object {
        const val CHANNEL = "updates"

        /** [Notifier] uses 2 and 3. */
        const val ID = 4
    }
}
