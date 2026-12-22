package dev.moguri.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Schedules the background checks again after a restart, an app update, or the first launch after a force stop, which all drop alarms. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) context.notificationSync.sync()
    }
}
