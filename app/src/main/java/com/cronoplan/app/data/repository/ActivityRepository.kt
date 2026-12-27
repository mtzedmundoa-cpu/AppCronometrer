package com.cronoplan.app.data.repository

import android.content.Context
import com.cronoplan.app.data.local.ActivityDao
import com.cronoplan.app.data.model.ActivityCategory
import com.cronoplan.app.data.model.ActivityEntity
import com.cronoplan.app.data.model.SyncStatus
import com.cronoplan.app.data.sync.GoogleAuthManager
import com.cronoplan.app.data.sync.GoogleCalendarApi
import com.cronoplan.app.widget.CountdownWidgetProvider
import kotlinx.coroutines.flow.Flow

sealed class SyncResult {
    data class Success(val pushed: Int, val pulled: Int) : SyncResult()
    data class Error(val message: String) : SyncResult()
    data object NotSignedIn : SyncResult()
}

class ActivityRepository(
    private val context: Context,
    private val dao: ActivityDao,
    private val authManager: GoogleAuthManager,
    private val calendarApi: GoogleCalendarApi
) {
    val visibleActivities: Flow<List<ActivityEntity>> = dao.observeVisibleActivities()

    suspend fun ensureSampleDataIfEmpty() {
        if (dao.countAll() > 0) return

        val now = System.currentTimeMillis()
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour

        val samples = listOf(
            ActivityEntity(
                title = "Entregar reporte semanal",
                description = "Revisar métricas finales y enviar documento antes del cierre.",
                category = ActivityCategory.ENTREGA.name,
                startTimeMillis = now - (2 * hour),
                endTimeMillis = now + (24 * minute), // Zona ROJA (<30 min)
                isPinnedToWidget = true,
                syncStatus = SyncStatus.LOCAL_ONLY.name,
                updatedAtMillis = now
            ),
            ActivityEntity(
                title = "Preparar presentación de proyecto",
                description = "Ajustar diapositivas y demo técnica.",
                category = ActivityCategory.TRABAJO.name,
                startTimeMillis = now - hour,
                endTimeMillis = now + (95 * minute), // Zona AMARILLA (<2h)
                syncStatus = SyncStatus.LOCAL_ONLY.name,
                updatedAtMillis = now
            ),
            ActivityEntity(
                title = "Sesión de estudio intensivo",
                description = "Completar práctica y resumen de apuntes.",
                category = ActivityCategory.ESTUDIO.name,
                startTimeMillis = now,
                endTimeMillis = now + (6 * hour), // Zona VERDE (>50% y >2h)
                syncStatus = SyncStatus.LOCAL_ONLY.name,
                updatedAtMillis = now
            ),
            ActivityEntity(
                title = "Entrega final de módulo",
                description = "Subir repositorio y validar pruebas de integración.",
                category = ActivityCategory.ENTREGA.name,
                startTimeMillis = now,
                endTimeMillis = now + (2 * day) + (4 * hour), // Zona VERDE (días)
                syncStatus = SyncStatus.LOCAL_ONLY.name,
                updatedAtMillis = now
            )
        )
        dao.insertAll(samples)
        CountdownWidgetProvider.requestUpdate(context)
    }

    suspend fun saveActivity(activity: ActivityEntity): Long {
        val isSignedIn = authManager.getSignedInAccount() != null
        val nextSyncStatus = if (isSignedIn) SyncStatus.PENDING_PUSH else SyncStatus.LOCAL_ONLY
        val prepared = activity.copy(
            syncStatus = nextSyncStatus.name,
            updatedAtMillis = System.currentTimeMillis()
        )
        val savedId = if (prepared.id == 0L) {
            dao.insert(prepared)
        } else {
            dao.update(prepared)
            prepared.id
        }
        if (prepared.isPinnedToWidget) {
            dao.clearOtherPins(savedId)
        }
        CountdownWidgetProvider.requestUpdate(context)
        return savedId
    }

    suspend fun toggleCompleted(activity: ActivityEntity) {
        val isSignedIn = authManager.getSignedInAccount() != null
        dao.update(
            activity.copy(
                isCompleted = !activity.isCompleted,
                isPinnedToWidget = if (!activity.isCompleted) false else activity.isPinnedToWidget,
                syncStatus = if (isSignedIn) SyncStatus.PENDING_PUSH.name else activity.syncStatus,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        CountdownWidgetProvider.requestUpdate(context)
    }

    suspend fun completeById(activityId: Long) {
        val current = dao.getById(activityId) ?: return
        if (!current.isCompleted) {
            toggleCompleted(current)
        }
    }

    suspend fun pinToWidget(activity: ActivityEntity) {
        val newPin = !activity.isPinnedToWidget
        if (newPin) {
            dao.clearOtherPins(activity.id)
        }
        dao.update(activity.copy(isPinnedToWidget = newPin))
        CountdownWidgetProvider.requestUpdate(context)
    }

    suspend fun deleteActivity(activity: ActivityEntity) {
        if (activity.googleEventId != null && authManager.getSignedInAccount() != null) {
            dao.update(
                activity.copy(
                    syncStatus = SyncStatus.PENDING_DELETE.name,
                    isPinnedToWidget = false,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        } else {
            dao.hardDelete(activity.id)
        }
        CountdownWidgetProvider.requestUpdate(context)
    }

    suspend fun getActiveActivitiesForWidget(): List<ActivityEntity> {
        return dao.getActiveActivitiesOrdered()
    }

    suspend fun syncWithGoogleCalendar(): SyncResult {
        val token = authManager.fetchAccessToken() ?: return SyncResult.NotSignedIn

        return try {
            var pushedCount = 0
            var pulledCount = 0

            // 1) Push local changes to Google Calendar
            val pending = dao.getPendingSyncActivities()
            for (local in pending) {
                when (local.syncStatusEnum()) {
                    SyncStatus.PENDING_DELETE -> {
                        local.googleEventId?.let { calendarApi.deleteEvent(token, it) }
                        dao.hardDelete(local.id)
                        pushedCount++
                    }
                    SyncStatus.PENDING_PUSH, SyncStatus.LOCAL_ONLY -> {
                        if (local.googleEventId == null) {
                            val remoteId = calendarApi.createEvent(token, local)
                            dao.update(
                                local.copy(
                                    googleEventId = remoteId,
                                    syncStatus = SyncStatus.SYNCED.name
                                )
                            )
                        } else {
                            calendarApi.updateEvent(token, local)
                            dao.update(local.copy(syncStatus = SyncStatus.SYNCED.name))
                        }
                        pushedCount++
                    }
                    SyncStatus.SYNCED -> Unit
                }
            }

            // 2) Pull events from Google Calendar (last 7 days to next 60 days)
            val now = System.currentTimeMillis()
            val timeMin = now - (7L * 24L * 60L * 60L * 1000L)
            val timeMax = now + (60L * 24L * 60L * 60L * 1000L)
            val remoteEvents = calendarApi.fetchEvents(token, timeMin, timeMax)

            for (remote in remoteEvents) {
                val existing = dao.getByGoogleEventId(remote.googleEventId)
                if (remote.isCancelled) {
                    if (existing != null) {
                        dao.hardDelete(existing.id)
                        pulledCount++
                    }
                    continue
                }

                if (existing == null) {
                    dao.insert(
                        ActivityEntity(
                            googleEventId = remote.googleEventId,
                            title = remote.title,
                            description = remote.description,
                            category = ActivityCategory.REUNION.name,
                            startTimeMillis = remote.startTimeMillis,
                            endTimeMillis = remote.endTimeMillis,
                            syncStatus = SyncStatus.SYNCED.name,
                            updatedAtMillis = remote.updatedAtMillis
                        )
                    )
                    pulledCount++
                } else if (remote.updatedAtMillis > existing.updatedAtMillis) {
                    dao.update(
                        existing.copy(
                            title = remote.title,
                            description = remote.description,
                            startTimeMillis = remote.startTimeMillis,
                            endTimeMillis = remote.endTimeMillis,
                            syncStatus = SyncStatus.SYNCED.name,
                            updatedAtMillis = remote.updatedAtMillis
                        )
                    )
                    pulledCount++
                }
            }

            val msg = "Sincronizado: $pushedCount subidos, $pulledCount descargados"
            authManager.updateSyncStatus(msg, System.currentTimeMillis())
            CountdownWidgetProvider.requestUpdate(context)
            SyncResult.Success(pushedCount, pulledCount)
        } catch (e: Exception) {
            val errorMsg = e.localizedMessage ?: "Error al sincronizar con Google Calendar"
            authManager.updateSyncStatus("Error: $errorMsg")
            SyncResult.Error(errorMsg)
        }
    }
}
