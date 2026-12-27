package com.cronoplan.app

import android.app.Application
import com.cronoplan.app.data.local.CronoDatabase
import com.cronoplan.app.data.repository.ActivityRepository
import com.cronoplan.app.data.sync.CalendarSyncWorker
import com.cronoplan.app.data.sync.GoogleAuthManager
import com.cronoplan.app.data.sync.GoogleCalendarApi

class CronoPlanApp : Application() {
    val database: CronoDatabase by lazy { CronoDatabase.getInstance(this) }
    val authManager: GoogleAuthManager by lazy { GoogleAuthManager(this) }
    val calendarApi: GoogleCalendarApi by lazy { GoogleCalendarApi() }
    val repository: ActivityRepository by lazy {
        ActivityRepository(
            context = this,
            dao = database.activityDao(),
            authManager = authManager,
            calendarApi = calendarApi
        )
    }

    override fun onCreate() {
        super.onCreate()
        CalendarSyncWorker.schedulePeriodicSync(this)
    }
}
