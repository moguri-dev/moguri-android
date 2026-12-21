package dev.moguri.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Asks Android to run [NotificationSync.check] while the app is not on screen, in the two ways its documentation gives for work that
 * needs the network without a foreground service:
 *
 * - an inexact alarm that may fire while the phone is idle, which starts a job. Where Android has them (12 and newer) the job is an
 *   expedited one, which may use the network during Doze;
 * - a periodic job that survives a restart and fills in whenever the alarms led to no check.
 */
object BackgroundChecks {
    private const val TAG = "MoguriNotify"
    private const val JOB_PERIODIC = 1
    private const val JOB_NOW = 2

    fun arm(context: Context, delayMs: Long) {
        val alarm = PendingIntent.getBroadcast(context, 0, alarmIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, alarm)
    }

    /** Android keeps an alarm's pending intent while the alarm is set, and drops it after a restart or a force stop. */
    fun armed(context: Context): Boolean = existingAlarm(context) != null

    fun disarm(context: Context) {
        val alarm = existingAlarm(context) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(alarm)
        alarm.cancel()
    }

    fun ensurePeriodic(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        // Scheduling it again would start its period anew.
        if (scheduler.getPendingJob(JOB_PERIODIC) != null) return
        val job = job(context, JOB_PERIODIC).setPeriodic(TimeUnit.MINUTES.toMillis(CheckRules.PERIODIC_MINUTES)).setPersisted(true).build()
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) Log.e(TAG, "Android did not accept the periodic notification check.")
    }

    fun runNow(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && scheduler.schedule(job(context, JOB_NOW).setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS) return
        // Out of expedited allowance, or Android 11: an ordinary job, which waits for the next maintenance window while the phone is idle.
        if (scheduler.schedule(job(context, JOB_NOW).build()) != JobScheduler.RESULT_SUCCESS) Log.e(TAG, "Android did not accept a notification check.")
    }

    fun cancel(context: Context) {
        disarm(context)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        scheduler.cancel(JOB_PERIODIC)
        scheduler.cancel(JOB_NOW)
    }

    fun isPeriodic(job: Int): Boolean = job == JOB_PERIODIC

    /** Versions up to 0.3.0 woke their foreground service with an alarm, and Android keeps an app's alarms across an update. */
    fun cancelLegacyAlarm(context: Context) {
        val intent = Intent("dev.moguri.android.RETRY").setClassName(context, "dev.moguri.android.NotificationService")
        val alarm = PendingIntent.getForegroundService(context, 0, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(alarm)
        alarm.cancel()
    }

    private fun job(context: Context, id: Int): JobInfo.Builder =
        JobInfo.Builder(id, ComponentName(context, CheckJobService::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

    private fun alarmIntent(context: Context) = Intent(context, CheckReceiver::class.java)

    private fun existingAlarm(context: Context): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, alarmIntent(context), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
}

/** The alarm of [BackgroundChecks]. It only starts the job: a receiver may not use the network for long. */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.notificationSync.alarmFired()
}

/**
 * One background check. Android keeps the phone awake and the network usable until [jobFinished]. The connections use the default
 * network, not the job's own: only the default one goes through the VPN that reaches the computer.
 */
class CheckJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean =
        notificationSync.check(params.jobId, BackgroundChecks.isPeriodic(params.jobId)) { jobFinished(params, false) }

    /** Android ended the job early. The next alarm or period checks again, so it asks for no retry. */
    override fun onStopJob(params: JobParameters): Boolean {
        notificationSync.stopCheck(params.jobId)
        return false
    }
}
