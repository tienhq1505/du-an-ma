package com.sinhluc.app.data.repository

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.SinhLucDao
import com.sinhluc.app.data.db.SinhLucDatabase
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.db.TaskLogEntity
import com.sinhluc.app.data.domain.CalendarMonthBuilder
import com.sinhluc.app.data.domain.CalendarMonthData
import com.sinhluc.app.data.domain.ProgressCalculator
import com.sinhluc.app.data.domain.ProgressSummary
import com.sinhluc.app.data.domain.YearMonthKey
import com.sinhluc.app.data.model.DefaultTasks
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.model.TaskCategory
import com.sinhluc.app.data.model.generateUuid
import com.sinhluc.app.data.settings.SettingsGateway
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

interface TaskStorageGateway {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
    suspend fun getNonDeletedTasks(): List<TaskEntity>
    suspend fun getAllTasksIncludingDeleted(): List<TaskEntity>
    suspend fun getTaskById(id: String): TaskEntity?
    suspend fun getMaxAlarmSlotId(): Int?
    suspend fun getMaxSortOrder(): Int?
    suspend fun upsertTask(task: TaskEntity)
    suspend fun upsertTasks(tasks: List<TaskEntity>)
    suspend fun getAllActiveLogs(): List<TaskLogEntity>
    suspend fun getAllLogsIncludingDeleted(): List<TaskLogEntity>
    suspend fun getActiveLogsForDate(date: String): List<TaskLogEntity>
    suspend fun getLogIncludingDeleted(taskId: String, date: String): TaskLogEntity?
    suspend fun upsertLog(log: TaskLogEntity)
    suspend fun upsertLogs(logs: List<TaskLogEntity>)
    suspend fun getAllMaterializedDays(): List<MaterializedDayEntity>
    suspend fun getMaterializedDay(date: String): MaterializedDayEntity?
    suspend fun upsertMaterializedDay(entity: MaterializedDayEntity)
    suspend fun upsertMaterializedDays(entities: List<MaterializedDayEntity>)
}

class RoomTaskStorageGateway(
    private val database: SinhLucDatabase
) : TaskStorageGateway {
    private val dao: SinhLucDao = database.dao()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        return database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                block()
            }
        }
    }

    override suspend fun getNonDeletedTasks(): List<TaskEntity> = dao.getNonDeletedTasks()
    override suspend fun getAllTasksIncludingDeleted(): List<TaskEntity> = dao.getAllTasksIncludingDeleted()
    override suspend fun getTaskById(id: String): TaskEntity? = dao.getTaskById(id)
    override suspend fun getMaxAlarmSlotId(): Int? = dao.getMaxAlarmSlotId()
    override suspend fun getMaxSortOrder(): Int? = dao.getMaxSortOrder()
    override suspend fun upsertTask(task: TaskEntity) = dao.upsertTask(task)
    override suspend fun upsertTasks(tasks: List<TaskEntity>) = dao.upsertTasks(tasks)
    override suspend fun getAllActiveLogs(): List<TaskLogEntity> = dao.getAllActiveLogs()
    override suspend fun getAllLogsIncludingDeleted(): List<TaskLogEntity> = dao.getAllLogsIncludingDeleted()
    override suspend fun getActiveLogsForDate(date: String): List<TaskLogEntity> = dao.getActiveLogsForDate(date)
    override suspend fun getLogIncludingDeleted(taskId: String, date: String): TaskLogEntity? =
        dao.getLogIncludingDeleted(taskId, date)
    override suspend fun upsertLog(log: TaskLogEntity) = dao.upsertLog(log)
    override suspend fun upsertLogs(logs: List<TaskLogEntity>) = dao.upsertLogs(logs)
    override suspend fun getAllMaterializedDays(): List<MaterializedDayEntity> = dao.getAllMaterializedDays()
    override suspend fun getMaterializedDay(date: String): MaterializedDayEntity? = dao.getMaterializedDay(date)
    override suspend fun upsertMaterializedDay(entity: MaterializedDayEntity) = dao.upsertMaterializedDay(entity)
    override suspend fun upsertMaterializedDays(entities: List<MaterializedDayEntity>) =
        dao.upsertMaterializedDays(entities)
}

data class DayItem(val task: TaskEntity, val log: TaskLogEntity)

sealed interface CheckInResult {
    data object Updated : CheckInResult
    data class OutOfTrackingRange(val trackingStartDate: LocalDate, val today: LocalDate) : CheckInResult
    data object TaskLogNotFound : CheckInResult
}

/**
 * Thực thi toàn bộ quy tắc nghiệp vụ dữ liệu của Giai đoạn 1:
 * - Seed 4 việc mặc định ở lần khởi chạy đầu tiên.
 * - Luôn chốt TaskLog đến hôm nay TRƯỚC KHI thêm, sửa, tắt hay xóa việc (bảo toàn 100% điểm ngày cũ).
 * - Tắt rồi bật lại việc ngay trong ngày: khôi phục dòng TaskLog đã xóa mềm (giữ cả trạng thái đã tích nếu có).
 * - Chỉ cho phép tích bù trong đoạn `trackingStartDate..today`.
 */
class SinhLucRepository(
    private val storage: TaskStorageGateway,
    private val settings: SettingsGateway,
    private val onAfterMutationSyncAlarms: (suspend () -> Unit)? = null
) {

    suspend fun ensureInitialized(today: LocalDate, nowMillis: Long) {
        storage.runInTransaction {
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)
        }
    }

    suspend fun getTrackingStartDate(today: LocalDate): LocalDate {
        return settings.getTrackingStartDate() ?: today
    }

    suspend fun createTask(
        name: String,
        category: TaskCategory,
        reminderHour: Int,
        reminderMinute: Int,
        repeatDaysMask: Int,
        today: LocalDate,
        nowMillis: Long
    ): TaskEntity {
        val created = storage.runInTransaction {
            // Bắt buộc: luôn chốt TaskLog theo cấu hình cũ trước khi thêm việc mới
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)

            val nextSlotId = (storage.getMaxAlarmSlotId() ?: (DefaultTasks.FIRST_ALARM_SLOT_ID - 1)) + 1
            val nextSortOrder = (storage.getMaxSortOrder() ?: -1) + 1
            val task = TaskEntity(
                id = generateUuid(),
                alarmSlotId = nextSlotId,
                name = name.trim(),
                category = category.code,
                reminderHour = reminderHour.coerceIn(0, 23),
                reminderMinute = reminderMinute.coerceIn(0, 59),
                repeatDaysMask = repeatDaysMask and RepeatDays.EVERY_DAY,
                isEnabled = true,
                sortOrder = nextSortOrder,
                createdAt = nowMillis,
                updatedAt = nowMillis,
                deletedAt = null
            )
            storage.upsertTask(task)
            reconcileTodayLogForTaskInternal(task, today, nowMillis)
            task
        }
        onAfterMutationSyncAlarms?.invoke()
        return created
    }

    suspend fun updateTask(
        taskId: String,
        name: String,
        category: TaskCategory,
        reminderHour: Int,
        reminderMinute: Int,
        repeatDaysMask: Int,
        isEnabled: Boolean,
        sortOrder: Int? = null,
        today: LocalDate,
        nowMillis: Long
    ): TaskEntity? {
        val updated = storage.runInTransaction {
            // Bắt buộc: luôn chốt TaskLog theo cấu hình cũ trước khi sửa việc
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)

            val existing = storage.getTaskById(taskId) ?: return@runInTransaction null
            if (existing.deletedAt != null) return@runInTransaction null

            val modified = existing.copy(
                name = name.trim(),
                category = category.code,
                reminderHour = reminderHour.coerceIn(0, 23),
                reminderMinute = reminderMinute.coerceIn(0, 59),
                repeatDaysMask = repeatDaysMask and RepeatDays.EVERY_DAY,
                isEnabled = isEnabled,
                sortOrder = sortOrder ?: existing.sortOrder,
                updatedAt = nowMillis
            )
            storage.upsertTask(modified)
            reconcileTodayLogForTaskInternal(modified, today, nowMillis)
            modified
        }
        if (updated != null) {
            onAfterMutationSyncAlarms?.invoke()
        }
        return updated
    }

    suspend fun setTaskEnabled(
        taskId: String,
        enabled: Boolean,
        today: LocalDate,
        nowMillis: Long
    ): TaskEntity? {
        val updated = storage.runInTransaction {
            // Bắt buộc: luôn chốt TaskLog trước khi tắt / bật lại việc
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)

            val existing = storage.getTaskById(taskId) ?: return@runInTransaction null
            if (existing.deletedAt != null) return@runInTransaction null

            val modified = existing.copy(
                isEnabled = enabled,
                updatedAt = nowMillis
            )
            storage.upsertTask(modified)
            reconcileTodayLogForTaskInternal(modified, today, nowMillis)
            modified
        }
        if (updated != null) {
            onAfterMutationSyncAlarms?.invoke()
        }
        return updated
    }

    suspend fun softDeleteTask(
        taskId: String,
        today: LocalDate,
        nowMillis: Long
    ): Boolean {
        val deleted = storage.runInTransaction {
            // Bắt buộc: luôn chốt TaskLog trước khi xóa mềm việc
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)

            val existing = storage.getTaskById(taskId) ?: return@runInTransaction false
            if (existing.deletedAt != null) return@runInTransaction false

            val modified = existing.copy(
                isEnabled = false,
                updatedAt = nowMillis,
                deletedAt = nowMillis
            )
            storage.upsertTask(modified)
            reconcileTodayLogForTaskInternal(modified, today, nowMillis)
            true
        }
        if (deleted) {
            onAfterMutationSyncAlarms?.invoke()
        }
        return deleted
    }

    suspend fun moveTaskOrder(
        taskId: String,
        moveUp: Boolean,
        today: LocalDate,
        nowMillis: Long
    ) {
        storage.runInTransaction {
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)

            val tasks = storage.getNonDeletedTasks().sortedWith(
                compareBy<TaskEntity> { it.sortOrder }.thenBy { it.createdAt }
            )
            val index = tasks.indexOfFirst { it.id == taskId }
            if (index == -1) return@runInTransaction
            val swapIndex = if (moveUp) index - 1 else index + 1
            if (swapIndex !in tasks.indices) return@runInTransaction

            val reordered = tasks.toMutableList()
            val tmp = reordered[index]
            reordered[index] = reordered[swapIndex]
            reordered[swapIndex] = tmp

            val normalized = reordered.mapIndexed { idx, item ->
                if (item.sortOrder == idx) item else item.copy(sortOrder = idx, updatedAt = nowMillis)
            }
            storage.upsertTasks(normalized)
        }
    }

    /**
     * Tích hoặc bỏ tích hoàn thành cho một việc vào ngày [date].
     * Chỉ cho phép trong đoạn `trackingStartDate..today`.
     */
    suspend fun setTaskCompletion(
        taskId: String,
        date: LocalDate,
        completed: Boolean,
        today: LocalDate,
        nowMillis: Long
    ): CheckInResult {
        val result = storage.runInTransaction {
            seedDefaultsIfNeededInternal(today, nowMillis)
            materializeUpToInternal(today, nowMillis)

            val startDate = settings.getTrackingStartDate() ?: today
            if (date < startDate || date > today) {
                return@runInTransaction CheckInResult.OutOfTrackingRange(startDate, today)
            }

            val dateStr = date.toString()
            val existingLog = storage.getLogIncludingDeleted(taskId, dateStr)
            if (existingLog == null || existingLog.deletedAt != null) {
                return@runInTransaction CheckInResult.TaskLogNotFound
            }

            storage.upsertLog(
                existingLog.copy(
                    isCompleted = completed,
                    completedAt = if (completed) nowMillis else null,
                    updatedAt = nowMillis
                )
            )
            CheckInResult.Updated
        }
        // Chỉ đồng bộ thông báo & lịch nhắc khi tích hoặc bỏ tích ngày HÔM NAY.
        // Sửa/tích bù ngày cũ tuyệt đối không đụng vào lịch nhắc hiện tại.
        if (result == CheckInResult.Updated && date == today) {
            onAfterMutationSyncAlarms?.invoke()
        }
        return result
    }

    /**
     * Ghi nhận thao tác bấm nút "Xong" từ thông báo (bao gồm xả hàng đợi Direct Boot).
     * Đảm bảo ghi đúng cho ngày [scheduledDate] của phiên thông báo (kể cả khi hoãn qua nửa đêm).
     */
    suspend fun recordCompletionFromNotification(
        taskId: String,
        scheduledDate: LocalDate,
        completedAtMillis: Long,
        today: LocalDate
    ) {
        storage.runInTransaction {
            seedDefaultsIfNeededInternal(today, completedAtMillis)
            val currentStart = settings.getTrackingStartDate() ?: today
            if (scheduledDate < currentStart) {
                settings.setTrackingStartDate(scheduledDate)
            }
            materializeUpToInternal(today, completedAtMillis)

            val dateStr = scheduledDate.toString()
            val existingLog = storage.getLogIncludingDeleted(taskId, dateStr)
            if (existingLog != null) {
                storage.upsertLog(
                    existingLog.copy(
                        isCompleted = true,
                        completedAt = completedAtMillis,
                        updatedAt = maxOf(existingLog.updatedAt, completedAtMillis),
                        deletedAt = null
                    )
                )
            } else {
                val task = storage.getTaskById(taskId) ?: return@runInTransaction
                storage.upsertLog(
                    TaskLogEntity(
                        id = generateUuid(),
                        taskId = task.id,
                        date = dateStr,
                        isCompleted = true,
                        completedAt = completedAtMillis,
                        updatedAt = completedAtMillis,
                        deletedAt = null
                    )
                )
            }
            val activeCount = storage.getActiveLogsForDate(dateStr).size
            storage.upsertMaterializedDay(
                MaterializedDayEntity(
                    date = dateStr,
                    scheduledCount = activeCount,
                    updatedAt = completedAtMillis
                )
            )
        }
    }

    suspend fun getProgressSummary(today: LocalDate, nowMillis: Long): ProgressSummary {
        ensureInitialized(today, nowMillis)
        val startDate = settings.getTrackingStartDate() ?: today
        val logs = storage.getAllActiveLogs()
        val materialized = storage.getAllMaterializedDays()
        return ProgressCalculator.calculateSummary(
            trackingStartDate = startDate,
            today = today,
            allActiveLogs = logs,
            materializedDays = materialized
        )
    }

    suspend fun getCalendarMonthData(
        yearMonth: YearMonthKey,
        today: LocalDate,
        nowMillis: Long
    ): CalendarMonthData {
        ensureInitialized(today, nowMillis)
        val startDate = settings.getTrackingStartDate() ?: today
        val logs = storage.getAllActiveLogs()
        val materialized = storage.getAllMaterializedDays()
        return CalendarMonthBuilder.buildMonth(
            yearMonth = yearMonth,
            trackingStartDate = startDate,
            today = today,
            allActiveLogs = logs,
            materializedDays = materialized
        )
    }

    suspend fun getDayEvaluation(
        date: LocalDate,
        today: LocalDate,
        nowMillis: Long
    ) = run {
        ensureInitialized(today, nowMillis)
        val startDate = settings.getTrackingStartDate() ?: today
        val dateStr = date.toString()
        val logs = storage.getActiveLogsForDate(dateStr)
        val mat = storage.getMaterializedDay(dateStr)
        ProgressCalculator.evaluateDay(
            date = date,
            trackingStartDate = startDate,
            today = today,
            activeLogsForDay = logs,
            materializedDay = mat
        )
    }

    suspend fun getDayItems(date: LocalDate): List<DayItem> {
        val tasksById = storage.getAllTasksIncludingDeleted().associateBy { it.id }
        return storage.getActiveLogsForDate(date.toString())
            .mapNotNull { log -> tasksById[log.taskId]?.let { DayItem(it, log) } }
            .sortedWith(compareBy({ it.task.sortOrder }, { it.task.createdAt }))
    }

    suspend fun getManageTasks(): List<TaskEntity> = storage.getNonDeletedTasks()

    private suspend fun seedDefaultsIfNeededInternal(today: LocalDate, nowMillis: Long) {
        if (!settings.hasSeededDefaultTasks()) {
            val existing = storage.getAllTasksIncludingDeleted()
            if (existing.isEmpty()) {
                val defaults = DefaultTasks.specs.map { spec ->
                    TaskEntity(
                        id = generateUuid(),
                        alarmSlotId = spec.alarmSlotId,
                        name = spec.name,
                        category = TaskCategory.HEALTH.code,
                        reminderHour = spec.hour,
                        reminderMinute = spec.minute,
                        repeatDaysMask = RepeatDays.EVERY_DAY,
                        isEnabled = true,
                        sortOrder = spec.sortOrder,
                        createdAt = nowMillis,
                        updatedAt = nowMillis,
                        deletedAt = null
                    )
                }
                storage.upsertTasks(defaults)
            }
            if (settings.getTrackingStartDate() == null) {
                settings.setTrackingStartDate(today)
            }
            settings.setHasSeededDefaultTasks(true)
        } else if (settings.getTrackingStartDate() == null) {
            settings.setTrackingStartDate(today)
        }
    }

    /**
     * Chốt đủ dòng TaskLog và MaterializedDay cho mọi ngày chưa được chốt
     * trong đoạn `trackingStartDate..upToDate`.
     */
    private suspend fun materializeUpToInternal(upToDate: LocalDate, nowMillis: Long) {
        val startDate = settings.getTrackingStartDate() ?: run {
            settings.setTrackingStartDate(upToDate)
            upToDate
        }
        if (upToDate < startDate) return

        val materializedMap = storage.getAllMaterializedDays().associateBy { it.date }
        val activeTasks = storage.getNonDeletedTasks().filter { it.isEnabled }

        var cursor = startDate
        while (cursor <= upToDate) {
            val dateStr = cursor.toString()
            if (!materializedMap.containsKey(dateStr)) {
                val scheduledTasks = activeTasks.filter { task ->
                    RepeatDays.isScheduledOn(task.repeatDaysMask, cursor)
                }
                for (task in scheduledTasks) {
                    val existingLog = storage.getLogIncludingDeleted(task.id, dateStr)
                    if (existingLog == null) {
                        storage.upsertLog(
                            TaskLogEntity(
                                id = generateUuid(),
                                taskId = task.id,
                                date = dateStr,
                                isCompleted = false,
                                completedAt = null,
                                updatedAt = nowMillis,
                                deletedAt = null
                            )
                        )
                    }
                }
                val activeCount = storage.getActiveLogsForDate(dateStr).size
                storage.upsertMaterializedDay(
                    MaterializedDayEntity(
                        date = dateStr,
                        scheduledCount = activeCount,
                        updatedAt = nowMillis
                    )
                )
            }
            cursor = cursor.plus(1, DateTimeUnit.DAY)
        }
    }

    /**
     * Điều chỉnh riêng dòng TaskLog của ngày hôm nay sau khi thêm/sửa/tắt/bật lại/xóa việc.
     * - Nếu tắt/xóa hoặc bỏ lịch thứ hôm nay: xóa mềm dòng hôm nay (giữ nguyên isCompleted để khôi phục được).
     * - Nếu bật lại ngay trong ngày: khôi phục dòng đã xóa mềm (deletedAt = null).
     */
    private suspend fun reconcileTodayLogForTaskInternal(
        task: TaskEntity,
        today: LocalDate,
        nowMillis: Long
    ) {
        val todayStr = today.toString()
        val shouldBeScheduledToday =
            task.deletedAt == null &&
                task.isEnabled &&
                RepeatDays.isScheduledOn(task.repeatDaysMask, today)

        val existingLog = storage.getLogIncludingDeleted(task.id, todayStr)
        if (shouldBeScheduledToday) {
            if (existingLog == null) {
                storage.upsertLog(
                    TaskLogEntity(
                        id = generateUuid(),
                        taskId = task.id,
                        date = todayStr,
                        isCompleted = false,
                        completedAt = null,
                        updatedAt = nowMillis,
                        deletedAt = null
                    )
                )
            } else if (existingLog.deletedAt != null) {
                // Khôi phục dòng đã xóa mềm khi bật lại việc trong ngày
                storage.upsertLog(
                    existingLog.copy(
                        deletedAt = null,
                        updatedAt = nowMillis
                    )
                )
            }
        } else {
            if (existingLog != null && existingLog.deletedAt == null) {
                storage.upsertLog(
                    existingLog.copy(
                        deletedAt = nowMillis,
                        updatedAt = nowMillis
                    )
                )
            }
        }

        val activeTodayCount = storage.getActiveLogsForDate(todayStr).size
        storage.upsertMaterializedDay(
            MaterializedDayEntity(
                date = todayStr,
                scheduledCount = activeTodayCount,
                updatedAt = nowMillis
            )
        )
    }
}
