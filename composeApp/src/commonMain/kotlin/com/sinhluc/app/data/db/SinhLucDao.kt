package com.sinhluc.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SinhLucDao {

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    fun observeNonDeletedTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getAllTasksIncludingDeleted(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getNonDeletedTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: String): TaskEntity?

    @Query("SELECT MAX(alarmSlotId) FROM tasks")
    suspend fun getMaxAlarmSlotId(): Int?

    @Query("SELECT MAX(sortOrder) FROM tasks WHERE deletedAt IS NULL")
    suspend fun getMaxSortOrder(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasks(tasks: List<TaskEntity>)

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Query("SELECT * FROM task_logs WHERE date = :date AND deletedAt IS NULL")
    fun observeActiveLogsForDate(date: String): Flow<List<TaskLogEntity>>

    @Query("SELECT * FROM task_logs WHERE deletedAt IS NULL")
    fun observeAllActiveLogs(): Flow<List<TaskLogEntity>>

    @Query("SELECT * FROM task_logs")
    suspend fun getAllLogsIncludingDeleted(): List<TaskLogEntity>

    @Query("SELECT * FROM task_logs WHERE deletedAt IS NULL")
    suspend fun getAllActiveLogs(): List<TaskLogEntity>

    @Query("SELECT * FROM task_logs WHERE date = :date AND deletedAt IS NULL")
    suspend fun getActiveLogsForDate(date: String): List<TaskLogEntity>

    @Query("SELECT * FROM task_logs WHERE date >= :startDate AND date <= :endDate AND deletedAt IS NULL")
    suspend fun getActiveLogsInRange(startDate: String, endDate: String): List<TaskLogEntity>

    @Query("SELECT * FROM task_logs WHERE taskId = :taskId AND date = :date LIMIT 1")
    suspend fun getLogIncludingDeleted(taskId: String, date: String): TaskLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLog(log: TaskLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLogs(logs: List<TaskLogEntity>)

    @Query("SELECT * FROM materialized_days")
    fun observeMaterializedDays(): Flow<List<MaterializedDayEntity>>

    @Query("SELECT * FROM materialized_days")
    suspend fun getAllMaterializedDays(): List<MaterializedDayEntity>

    @Query("SELECT * FROM materialized_days WHERE date = :date LIMIT 1")
    suspend fun getMaterializedDay(date: String): MaterializedDayEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMaterializedDay(entity: MaterializedDayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMaterializedDays(entities: List<MaterializedDayEntity>)

    @Query("DELETE FROM task_logs")
    suspend fun deleteAllLogs()

    @Query("DELETE FROM materialized_days")
    suspend fun deleteAllMaterializedDays()

    @Query("DELETE FROM tasks")
    suspend fun deleteAllTasks()
}
