package com.cronoplan.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cronoplan.app.CronoPlanApp
import com.cronoplan.app.MainActivity
import com.cronoplan.app.R
import com.cronoplan.app.data.model.ActivityEntity
import com.cronoplan.app.domain.UrgencyCalculator
import com.cronoplan.app.domain.UrgencyLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class CountdownWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateAllWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH -> {
                requestUpdate(context)
            }
            ACTION_COMPLETE -> {
                val activityId = intent.getLongExtra(EXTRA_ACTIVITY_ID, -1L)
                if (activityId > 0L) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val app = context.applicationContext as? CronoPlanApp
                            app?.repository?.completeById(activityId)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.cronoplan.app.ACTION_WIDGET_REFRESH"
        const val ACTION_COMPLETE = "com.cronoplan.app.ACTION_WIDGET_COMPLETE"
        const val EXTRA_ACTIVITY_ID = "extra_activity_id"

        fun requestUpdate(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, CountdownWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            CoroutineScope(Dispatchers.IO).launch {
                updateAllWidgets(context, manager, ids)
            }
        }

        internal suspend fun updateAllWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val app = context.applicationContext as? CronoPlanApp ?: return
            app.repository.ensureSampleDataIfEmpty()
            val activeList = app.repository.getActiveActivitiesForWidget()
            val primary = activeList.firstOrNull()
            val secondary = activeList.getOrNull(1)

            val now = System.currentTimeMillis()
            for (widgetId in appWidgetIds) {
                val views = buildRemoteViews(context, primary, secondary, now)
                appWidgetManager.updateAppWidget(widgetId, views)
            }

            scheduleNextColorTransition(context, primary, now)
        }

        private fun buildRemoteViews(
            context: Context,
            primary: ActivityEntity?,
            secondary: ActivityEntity?,
            nowMillis: Long
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_countdown)

            // Abrir app al tocar el widget
            val openAppIntent = Intent(context, MainActivity::class.java)
            val openAppPending = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPending)

            // Botón de actualizar
            val refreshIntent = Intent(context, CountdownWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                1,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_refresh, refreshPending)

            if (primary == null) {
                views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_neutral)
                views.setTextViewText(R.id.txt_urgency_badge, "SIN PENDIENTES")
                views.setTextViewText(R.id.txt_activity_title, "¡Todo completado!")
                views.setTextViewText(R.id.txt_countdown_static, "00:00:00")
                views.setViewVisibility(R.id.txt_countdown_static, View.VISIBLE)
                views.setViewVisibility(R.id.chronometer_countdown, View.GONE)
                views.setViewVisibility(R.id.progress_green, View.GONE)
                views.setViewVisibility(R.id.progress_yellow, View.GONE)
                views.setViewVisibility(R.id.progress_red, View.GONE)
                views.setViewVisibility(R.id.btn_widget_complete, View.GONE)
                views.setTextViewText(R.id.txt_next_activity, "Toca para programar una nueva actividad")
                return views
            }

            val snapshot = UrgencyCalculator.calculate(primary, nowMillis)
            val progressInt = (snapshot.remainingFraction * 100f).toInt().coerceIn(0, 100)

            // Fondo y barra de progreso según nivel de urgencia (Verde -> Amarillo -> Rojo)
            val bgRes = when (snapshot.urgency) {
                UrgencyLevel.GREEN -> R.drawable.widget_bg_green
                UrgencyLevel.YELLOW -> R.drawable.widget_bg_yellow
                UrgencyLevel.RED, UrgencyLevel.OVERDUE -> R.drawable.widget_bg_red
                UrgencyLevel.COMPLETED -> R.drawable.widget_bg_neutral
            }
            views.setInt(R.id.widget_root, "setBackgroundResource", bgRes)

            val badgeBgRes = when (snapshot.urgency) {
                UrgencyLevel.GREEN -> R.drawable.badge_bg_green
                UrgencyLevel.YELLOW -> R.drawable.badge_bg_yellow
                UrgencyLevel.RED, UrgencyLevel.OVERDUE -> R.drawable.badge_bg_red
                UrgencyLevel.COMPLETED -> R.drawable.badge_bg_green
            }
            views.setInt(R.id.txt_urgency_badge, "setBackgroundResource", badgeBgRes)
            views.setTextViewText(R.id.txt_urgency_badge, snapshot.urgency.badgeLabel)
            views.setTextViewText(R.id.txt_activity_title, primary.title)

            // Mostrar barra de progreso del color activo
            views.setViewVisibility(R.id.progress_green, if (snapshot.urgency == UrgencyLevel.GREEN) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.progress_yellow, if (snapshot.urgency == UrgencyLevel.YELLOW) View.VISIBLE else View.GONE)
            views.setViewVisibility(
                R.id.progress_red,
                if (snapshot.urgency == UrgencyLevel.RED || snapshot.urgency == UrgencyLevel.OVERDUE) View.VISIBLE else View.GONE
            )
            views.setProgressBar(R.id.progress_green, 100, progressInt, false)
            views.setProgressBar(R.id.progress_yellow, 100, progressInt, false)
            views.setProgressBar(R.id.progress_red, 100, progressInt, false)

            // Cuenta regresiva EN VIVO segundo a segundo con Chronometer si falta < 24h
            if (UrgencyCalculator.isUnder24Hours(snapshot.remainingMillis)) {
                val baseElapsed = SystemClock.elapsedRealtime() + snapshot.remainingMillis
                views.setChronometerCountDown(R.id.chronometer_countdown, true)
                views.setChronometer(R.id.chronometer_countdown, baseElapsed, null, true)
                views.setViewVisibility(R.id.chronometer_countdown, View.VISIBLE)
                views.setViewVisibility(R.id.txt_countdown_static, View.GONE)
            } else {
                views.setTextViewText(R.id.txt_countdown_static, snapshot.formattedCountdown)
                views.setViewVisibility(R.id.txt_countdown_static, View.VISIBLE)
                views.setViewVisibility(R.id.chronometer_countdown, View.GONE)
            }

            // Botón rápido para marcar como completada desde el widget
            views.setViewVisibility(R.id.btn_widget_complete, View.VISIBLE)
            val completeIntent = Intent(context, CountdownWidgetProvider::class.java).apply {
                action = ACTION_COMPLETE
                putExtra(EXTRA_ACTIVITY_ID, primary.id)
            }
            val completePending = PendingIntent.getBroadcast(
                context,
                primary.id.toInt(),
                completeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_complete, completePending)

            // Siguiente actividad en cola
            val nextText = if (secondary != null) {
                val nextSnap = UrgencyCalculator.calculate(secondary, nowMillis)
                "Siguiente: ${secondary.title} (${nextSnap.formattedCountdown})"
            } else {
                snapshot.subtitle
            }
            views.setTextViewText(R.id.txt_next_activity, nextText)

            return views
        }

        private fun scheduleNextColorTransition(
            context: Context,
            primary: ActivityEntity?,
            nowMillis: Long
        ) {
            if (primary == null) return
            val nextTransition = UrgencyCalculator.nextUrgencyTransitionMillis(primary, nowMillis)
            val tenMinutesLater = nowMillis + TimeUnit.MINUTES.toMillis(10)
            val targetTime = if (nextTransition != null) minOf(nextTransition, tenMinutesLater) else tenMinutesLater
            val delayMillis = (targetTime - nowMillis).coerceAtLeast(15_000L)

            val work = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "cronoplan_widget_transition_refresh",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }
    }
}

class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        CountdownWidgetProvider.requestUpdate(applicationContext)
        return Result.success()
    }
}
