package com.cronoplan.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.cronoplan.app.data.model.ActivityEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityDao {
    @Query(
        """
        SELECT * FROM activities
        WHERE syncStatus != 'PENDING_DELETE'
        ORDER BY isCompleted ASC, endTimeMillis ASC
        """
    )
    fun observeVisibleActivities(): Flow<List<ActivityEntity>>

    @Query(
        """
        SELECT * FROM activities
        WHERE syncStatus != 'PENDING_DELETE' AND isCompleted = 0
        ORDER BY isPinnedToWidget DESC, endTimeMillis ASC
        """
    )
    suspend fun getActiveActivitiesOrdered(): List<ActivityEntity>

    @Query("SELECT * FROM activities WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ActivityEntity?

    @Query("SELECT * FROM activities WHERE googleEventId = :googleEventId LIMIT 1")
    suspend fun getByGoogleEventId(googleEventId: String): ActivityEntity?

    @Query("SELECT * FROM activities WHERE syncStatus IN ('PENDING_PUSH', 'PENDING_DELETE', 'LOCAL_ONLY')")
    suspend fun getPendingSyncActivities(): List<ActivityEntity>

    @Query("SELECT COUNT(*) FROM activities")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(activity: ActivityEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(activities: List<ActivityEntity>)

    @Update
    suspend fun update(activity: ActivityEntity)

    @Query("UPDATE activities SET isPinnedToWidget = 0 WHERE id != :pinnedId")
    suspend fun clearOtherPins(pinnedId: Long)

    @Query("DELETE FROM activities WHERE id = :id")
    suspend fun hardDelete(id: Long)
}
