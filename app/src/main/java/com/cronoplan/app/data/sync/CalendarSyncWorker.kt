package com.cronoplan.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cronoplan.app.CronoPlanApp
import com.cronoplan.app.data.repository.SyncResult
import com.cronoplan.app.widget.CountdownWidgetProvider
import java.util.concurrent.TimeUnit

class CalendarSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CronoPlanApp ?: return Result.success()
        return when (app.repository.syncWithGoogleCalendar()) {
            is SyncResult.Success, SyncResult.NotSignedIn -> {
                CountdownWidgetProvider.requestUpdate(applicationContext)
                Result.success()
            }
            is SyncResult.Error -> Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "cronoplan_calendar_periodic_sync"

        fun schedulePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<CalendarSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
