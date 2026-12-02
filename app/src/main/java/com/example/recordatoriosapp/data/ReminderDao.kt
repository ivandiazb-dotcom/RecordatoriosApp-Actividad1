package com.example.recordatoriosapp.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {

    @Query("SELECT * FROM reminders ORDER BY due_at ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query(
        """
        SELECT * FROM reminders
        WHERE user_id = :userId AND sync_status != 'PENDING_DELETE'
        ORDER BY due_at ASC
        """
    )
    fun observeAllByUser(userId: String): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE id = :id")
    fun observeById(id: String): Flow<ReminderEntity?>

    @Query("SELECT * FROM reminders WHERE completed = :done ORDER BY due_at ASC")
    fun observeByStatus(done: Boolean): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun findById(id: String): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE sync_status = 'PENDING' ORDER BY updated_at ASC")
    suspend fun findPendingSync(): List<ReminderEntity>

    @Query(
        """
        SELECT * FROM reminders
        WHERE user_id = :userId AND sync_status IN ('PENDING', 'PENDING_DELETE')
        ORDER BY updated_at ASC
        """
    )
    suspend fun findPendingSyncByUser(userId: String): List<ReminderEntity>

    @Upsert
    suspend fun save(reminder: ReminderEntity)

    @Upsert
    suspend fun saveAll(reminders: List<ReminderEntity>)

    @Query(
        """
        UPDATE reminders
        SET completed = :completed,
            updated_at = :updatedAt,
            sync_status = 'PENDING'
        WHERE id = :id
        """
    )
    suspend fun updateCompleted(id: String, completed: Boolean, updatedAt: Long)

    @Query(
        """
        UPDATE reminders
        SET sync_status = 'PENDING_DELETE',
            updated_at = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun markAsPendingDelete(id: String, updatedAt: Long)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: String)

    @Delete
    suspend fun delete(reminder: ReminderEntity)
}