package com.cronoplan.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class SyncStatus {
    LOCAL_ONLY,
    SYNCED,
    PENDING_PUSH,
    PENDING_DELETE
}

enum class ActivityCategory(val label: String) {
    ENTREGA("Entrega"),
    TRABAJO("Trabajo"),
    ESTUDIO("Estudio"),
    REUNION("Reunión"),
    PERSONAL("Personal");

    companion object {
        fun fromNameOrDefault(name: String?): ActivityCategory {
            return entries.firstOrNull {
                it.name.equals(name, ignoreCase = true) || it.label.equals(name, ignoreCase = true)
            } ?: PERSONAL
        }
    }
}

@Entity(tableName = "activities")
data class ActivityEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val googleEventId: String? = null,
    val title: String,
    val description: String = "",
    val category: String = ActivityCategory.ENTREGA.name,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val isCompleted: Boolean = false,
    val isPinnedToWidget: Boolean = false,
    val syncStatus: String = SyncStatus.LOCAL_ONLY.name,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun categoryEnum(): ActivityCategory = ActivityCategory.fromNameOrDefault(category)

    fun syncStatusEnum(): SyncStatus = runCatching {
        SyncStatus.valueOf(syncStatus)
    }.getOrDefault(SyncStatus.LOCAL_ONLY)
}
