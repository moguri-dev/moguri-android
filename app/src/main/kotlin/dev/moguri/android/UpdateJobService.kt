package dev.moguri.android

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/** The update check about twice a day, which Android runs only on a network without a data charge and with enough battery. */
object UpdateJob {
    private const val TAG = "MoguriUpdate"

    /** [BackgroundChecks] uses 1 and 2. */
    private const val JOB_UPDATE = 3
    private const val RETRY_MINUTES = 30L

    fun ensure(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        // Scheduling it again would start its period anew.
        if (scheduler.getPendingJob(JOB_UPDATE) != null) return
        val job = JobInfo.Builder(JOB_UPDATE, ComponentName(context, UpdateJobService::class.java))
            .setPeriodic(TimeUnit.HOURS.toMillis(UpdateRules.PERIOD_HOURS))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setRequiresBatteryNotLow(true)
            .setBackoffCriteria(TimeUnit.MINUTES.toMillis(RETRY_MINUTES), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setPersisted(true)
            .build()
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) Log.e(TAG, "Android did not accept the periodic update check.")
    }

    fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(JOB_UPDATE)
}

class UpdateJobService : JobService() {
    private var run: UpdateRun? = null

    override fun onStartJob(params: JobParameters): Boolean {
        run = appUpdater.checkInBackground { retry -> jobFinished(params, retry) }
        return run != null
    }

    override fun onStopJob(params: JobParameters): Boolean {
        run?.stop()
        return true
    }
}
