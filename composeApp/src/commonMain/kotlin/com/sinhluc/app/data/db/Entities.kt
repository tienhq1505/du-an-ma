package com.sinhluc.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["alarmSlotId"], unique = true)
    ]
)
data class TaskEntity(
    @PrimaryKey
    val id: String,
    val alarmSlotId: Int,
    val name: String,
    val category: String,
    val reminderHour: Int,
    val reminderMinute: Int,
    val repeatDaysMask: Int,
    val isEnabled: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
@Entity(
    tableName = "task_logs",
    indices = [
        Index(value = ["taskId", "date"], unique = true),
        Index(value = ["date"])
    ]
)
data class TaskLogEntity(
    @PrimaryKey
    val id: String,
    val taskId: String,
    val date: String,
    val isCompleted: Boolean,
    val completedAt: Long? = null,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
@Entity(tableName = "materialized_days")
data class MaterializedDayEntity(
    @PrimaryKey
    val date: String,
    val scheduledCount: Int,
    val updatedAt: Long
)
