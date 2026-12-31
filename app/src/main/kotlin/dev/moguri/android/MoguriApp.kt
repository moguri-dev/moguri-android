package dev.moguri.android

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle

/** Owns what outlives a screen: the notification delivery and the updates. Both depend on whether any screen of the app is showing. */
class MoguriApp : Application() {
    lateinit var notificationSync: NotificationSync
        private set
    lateinit var appUpdater: AppUpdater
        private set
    private var started = 0

    override fun onCreate() {
        super.onCreate()
        notificationSync = NotificationSync(this)
        appUpdater = AppUpdater(this).also(AppUpdater::start)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (++started == 1) appVisible(true)
            }

            override fun onActivityStopped(activity: Activity) {
                if (--started == 0) appVisible(false)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun appVisible(now: Boolean) {
        notificationSync.appVisible(now)
        appUpdater.appVisible(now)
    }
}

val Context.notificationSync: NotificationSync get() = (applicationContext as MoguriApp).notificationSync

val Context.appUpdater: AppUpdater get() = (applicationContext as MoguriApp).appUpdater
