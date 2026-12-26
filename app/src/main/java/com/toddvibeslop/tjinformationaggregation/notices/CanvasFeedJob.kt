package com.toddvibeslop.tjinformationaggregation.notices

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.toddvibeslop.tjinformationaggregation.notices.data.CanvasNoticesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class CanvasFeedJob : JobService() {
    private var current: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        current = CoroutineScope(Dispatchers.Main).launch {
            val repo = CanvasNoticesRepository(applicationContext)
            try {
                repo.refreshSubscriptions()
                jobFinished(params, false)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                jobFinished(params, true)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        current?.cancel()
        return false
    }

    companion object {
        const val JOB_ID = 6149
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, CanvasFeedJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(6 * 60 * 60 * 1000L)
                .setPersisted(true)
                .build()
            check(scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS)
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        }
    }
}
