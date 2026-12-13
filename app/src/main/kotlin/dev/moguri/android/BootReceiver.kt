package dev.moguri.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Brings the notification connection back after a restart or an app update, when the person had it on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) NotificationService.sync(context)
    }
}
