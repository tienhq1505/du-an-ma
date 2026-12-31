package com.sinhluc.app.data

import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.db.TaskLogEntity
import com.sinhluc.app.data.domain.DayStatus
import com.sinhluc.app.data.domain.ProgressCalculator
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.model.TaskCategory
import com.sinhluc.app.data.repository.CheckInResult
import com.sinhluc.app.data.repository.SinhLucRepository
import com.sinhluc.app.data.repository.TaskStorageGateway
import com.sinhluc.app.data.settings.SettingsGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class FakeSettingsGateway : SettingsGateway {
    private var seeded = false
    private val trackingStartFlow = MutableStateFlow<LocalDate?>(null)

    override suspend fun hasSeededDefaultTasks(): Boolean = seeded
    override suspend fun setHasSeededDefaultTasks(seeded: Boolean) {
        this.seeded = seeded
    }

    override suspend fun getTrackingStartDate(): LocalDate? = trackingStartFlow.value
    override suspend fun setTrackingStartDate(date: LocalDate) {
        trackingStartFlow.value = date
    }

    override fun observeTrackingStartDate(): Flow<LocalDate?> = trackingStartFlow
}

private class InMemoryTaskStorageGateway : TaskStorageGateway {
    private val tasks = linkedMapOf<String, TaskEntity>()
    private val logs = linkedMapOf<Pair<String, String>, TaskLogEntity>()
    private val materializedDays = linkedMapOf<String, MaterializedDayEntity>()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()

    override suspend fun getNonDeletedTasks(): List<TaskEntity> =
        tasks.values.filter { it.deletedAt == null }.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))

    override suspend fun getAllTasksIncludingDeleted(): List<TaskEntity> =
        tasks.values.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))

    override suspend fun getTaskById(id: String): TaskEntity? = tasks[id]
    override suspend fun getMaxAlarmSlotId(): Int? = tasks.values.maxOfOrNull { it.alarmSlotId }
    override suspend fun getMaxSortOrder(): Int? =
        tasks.values.filter { it.deletedAt == null }.maxOfOrNull { it.sortOrder }

    override suspend fun upsertTask(task: TaskEntity) {
        tasks[task.id] = task
    }

    override suspend fun upsertTasks(tasks: List<TaskEntity>) {
        tasks.forEach { upsertTask(it) }
    }

    override suspend fun getAllActiveLogs(): List<TaskLogEntity> =
        logs.values.filter { it.deletedAt == null }

    override suspend fun getAllLogsIncludingDeleted(): List<TaskLogEntity> =
        logs.values.toList()

    override suspend fun getActiveLogsForDate(date: String): List<TaskLogEntity> =
        logs.values.filter { it.date == date && it.deletedAt == null }

    override suspend fun getLogIncludingDeleted(taskId: String, date: String): TaskLogEntity? =
        logs[taskId to date]

    override suspend fun upsertLog(log: TaskLogEntity) {
        logs[log.taskId to log.date] = log
    }

    override suspend fun upsertLogs(logs: List<TaskLogEntity>) {
        logs.forEach { upsertLog(it) }
    }

    override suspend fun getAllMaterializedDays(): List<MaterializedDayEntity> =
        materializedDays.values.toList()

    override suspend fun getMaterializedDay(date: String): MaterializedDayEntity? =
        materializedDays[date]

    override suspend fun upsertMaterializedDay(entity: MaterializedDayEntity) {
        materializedDays[entity.date] = entity
    }

    override suspend fun upsertMaterializedDays(entities: List<MaterializedDayEntity>) {
        entities.forEach { upsertMaterializedDay(it) }
    }

    override suspend fun deleteAllLogs() {
        logs.clear()
    }

    override suspend fun deleteAllMaterializedDays() {
        materializedDays.clear()
    }

    override suspend fun deleteAllTasks() {
        tasks.clear()
    }
}

class ProgressAndRepositoryTest {

    @Test
    fun goodDayThreshold75PercentWorksAcrossTaskCounts() {
        assertTrue(ProgressCalculator.isGoodDay(3, 4))
        assertFalse(ProgressCalculator.isGoodDay(2, 4))
        assertTrue(ProgressCalculator.isGoodDay(4, 5))
        assertFalse(ProgressCalculator.isGoodDay(3, 5))
        assertTrue(ProgressCalculator.isGoodDay(3, 3))
        assertFalse(ProgressCalculator.isGoodDay(2, 3))
        assertFalse(ProgressCalculator.isGoodDay(0, 0))
    }

    @Test
    fun addingEditingDisablingDeletingTasksNeverAltersPastDaysScores() = runTest {
        val storage = InMemoryTaskStorageGateway()
        val settings = FakeSettingsGateway()
        val repo = SinhLucRepository(storage, settings)

        val day1 = LocalDate.parse("2026-05-01")
        val day2 = LocalDate.parse("2026-05-02") // Giả lập ngày người dùng không mở app!
        val day3 = LocalDate.parse("2026-05-03")

        // Ngày 1: mở app lần đầu -> 4 việc mặc định, làm xong 3/4 việc -> đạt Ngày tốt (chuỗi = 1)
        repo.ensureInitialized(day1, 1_000L)
        val initialTasks = storage.getNonDeletedTasks()
        assertEquals(4, initialTasks.size)

        for (i in 0 until 3) {
            val res = repo.setTaskCompletion(initialTasks[i].id, day1, true, day1, 2_000L)
            assertEquals(CheckInResult.Updated, res)
        }
        val summaryDay1 = repo.getProgressSummary(day1, 3_000L)
        assertEquals(1, summaryDay1.totalGoodDays)
        assertEquals(1, summaryDay1.currentStreak)

        // Người dùng KHÔNG mở app vào day2 (2026-05-02).
        // Sáng day3 (2026-05-03), người dùng vào thẳng thêm việc thứ 5, tắt việc #4, sửa tên việc #1.
        // Quy tắc B5: createTask phải chốt TaskLog cho day2 với đúng 4 việc cũ trước khi thêm việc thứ 5!
        val fifthTask = repo.createTask(
            name = "Đọc sách 20 phút",
            category = TaskCategory.PERSONAL,
            reminderHour = 21,
            reminderMinute = 0,
            repeatDaysMask = RepeatDays.EVERY_DAY,
            today = day3,
            nowMillis = 10_000L
        )
        assertNotNull(fifthTask)
        repo.setTaskEnabled(initialTasks[3].id, enabled = false, today = day3, nowMillis = 11_000L)
        repo.updateTask(
            taskId = initialTasks[0].id,
            name = "Dậy trước 06:15",
            category = TaskCategory.HEALTH,
            reminderHour = 5,
            reminderMinute = 45,
            repeatDaysMask = RepeatDays.MONDAY, // Đổi lịch lặp
            isEnabled = true,
            today = day3,
            nowMillis = 12_000L
        )

        // Kiểm tra:
        // 1. Ngày 1 vẫn nguyên vẹn 3/4 việc (Ngày tốt!).
        val day1Logs = storage.getActiveLogsForDate(day1.toString())
        assertEquals(4, day1Logs.size)
        assertEquals(3, day1Logs.count { it.isCompleted })

        // 2. Ngày 2 (không mở app) đã được tự chốt đúng 4 việc cũ với 0/4 hoàn thành (không bị biến thành 5 việc hay 3 việc!).
        val day2Logs = storage.getActiveLogsForDate(day2.toString())
        assertEquals(4, day2Logs.size)
        assertEquals(0, day2Logs.count { it.isCompleted })

        // 3. Vì day2 = 0/4 nên tính đến sáng day3 chuỗi hiện tại phải = 0, nhưng tổng số ngày tốt vẫn = 1 (từ day1).
        val summaryDay3 = repo.getProgressSummary(day3, 13_000L)
        assertEquals(1, summaryDay3.totalGoodDays)
        assertEquals(0, summaryDay3.currentStreak)
    }

    @Test
    fun disablingThenReEnablingTaskSameDayRestoresSoftDeletedLogAndCompletion() = runTest {
        val storage = InMemoryTaskStorageGateway()
        val settings = FakeSettingsGateway()
        val repo = SinhLucRepository(storage, settings)
        val today = LocalDate.parse("2026-05-10")

        repo.ensureInitialized(today, 1_000L)
        val task = storage.getNonDeletedTasks().first()

        // Tích hoàn thành việc đầu tiên trong hôm nay
        assertEquals(CheckInResult.Updated, repo.setTaskCompletion(task.id, today, true, today, 2_000L))
        assertEquals(4, storage.getActiveLogsForDate(today.toString()).size)

        // Tắt việc đó trong ngày -> dòng hôm nay bị xóa mềm
        repo.setTaskEnabled(task.id, enabled = false, today = today, nowMillis = 3_000L)
        assertEquals(3, storage.getActiveLogsForDate(today.toString()).size)
        val softDeleted = storage.getLogIncludingDeleted(task.id, today.toString())
        assertNotNull(softDeleted?.deletedAt)
        assertTrue(softDeleted!!.isCompleted)

        // Bật lại ngay trong ngày -> khôi phục đúng dòng đã xóa mềm, giữ nguyên isCompleted = true!
        repo.setTaskEnabled(task.id, enabled = true, today = today, nowMillis = 4_000L)
        val activeAfterRestore = storage.getActiveLogsForDate(today.toString())
        assertEquals(4, activeAfterRestore.size)
        val restored = activeAfterRestore.first { it.taskId == task.id }
        assertTrue(restored.isCompleted)
        assertEquals(softDeleted.id, restored.id)
    }

    @Test
    fun restDayPreservesStreakWhileMissingDataDayBreaksStreak() {
        val start = LocalDate.parse("2026-06-01")
        val day1 = LocalDate.parse("2026-06-01") // GOOD_DAY
        val day2 = LocalDate.parse("2026-06-02") // REST_DAY (scheduledCount = 0)
        val day3 = LocalDate.parse("2026-06-03") // GOOD_DAY

        val logsWithRestDay = listOf(
            TaskLogEntity("l1", "t1", day1.toString(), isCompleted = true, completedAt = 1L, updatedAt = 1L),
            TaskLogEntity("l3", "t1", day3.toString(), isCompleted = true, completedAt = 3L, updatedAt = 3L)
        )
        val materializedWithRest = listOf(
            MaterializedDayEntity(day1.toString(), scheduledCount = 1, updatedAt = 1L),
            MaterializedDayEntity(day2.toString(), scheduledCount = 0, updatedAt = 2L),
            MaterializedDayEntity(day3.toString(), scheduledCount = 1, updatedAt = 3L)
        )

        val summaryWithRest = ProgressCalculator.calculateSummary(
            trackingStartDate = start,
            today = day3,
            allActiveLogs = logsWithRestDay,
            materializedDays = materializedWithRest
        )
        // Ngày nghỉ không cộng ngày tốt (totalGoodDays = 2), nhưng chuỗi nối liền day1 -> day3 = 2!
        assertEquals(2, summaryWithRest.totalGoodDays)
        assertEquals(2, summaryWithRest.currentStreak)

        // Ngược lại: nếu day2 KHÔNG phải ngày nghỉ mà là ngày thiếu dữ liệu (chưa chốt materializedDay = 0)
        val summaryMissingData = ProgressCalculator.calculateSummary(
            trackingStartDate = start,
            today = day3,
            allActiveLogs = logsWithRestDay,
            materializedDays = listOf(
                MaterializedDayEntity(day1.toString(), scheduledCount = 1, updatedAt = 1L),
                MaterializedDayEntity(day3.toString(), scheduledCount = 1, updatedAt = 3L)
            )
        )
        val evalMissing = ProgressCalculator.evaluateDay(day2, start, day3, emptyList(), null)
        assertEquals(DayStatus.ZERO_DAY, evalMissing.status)
        // Chuỗi bị đứt tại day2 nên chỉ còn 1 (của day3)!
        assertEquals(1, summaryMissingData.currentStreak)
    }

    @Test
    fun checkInOnlyAllowedBetweenTrackingStartDateAndToday() = runTest {
        val storage = InMemoryTaskStorageGateway()
        val settings = FakeSettingsGateway()
        val repo = SinhLucRepository(storage, settings)

        val startDay = LocalDate.parse("2026-06-10")
        val today = LocalDate.parse("2026-06-12")
        repo.ensureInitialized(startDay, 1_000L)
        repo.ensureInitialized(today, 2_000L)

        val task = storage.getNonDeletedTasks().first()

        // Trước ngày bắt đầu theo dõi -> bị từ chối
        val beforeStart = repo.setTaskCompletion(
            taskId = task.id,
            date = LocalDate.parse("2026-06-09"),
            completed = true,
            today = today,
            nowMillis = 3_000L
        )
        assertIs<CheckInResult.OutOfTrackingRange>(beforeStart)

        // Ngày tương lai -> bị từ chối
        val future = repo.setTaskCompletion(
            taskId = task.id,
            date = LocalDate.parse("2026-06-13"),
            completed = true,
            today = today,
            nowMillis = 3_000L
        )
        assertIs<CheckInResult.OutOfTrackingRange>(future)

        // Ngày trong khoảng [startDay..today] -> tích bù thành công
        val validBackfill = repo.setTaskCompletion(
            taskId = task.id,
            date = LocalDate.parse("2026-06-11"),
            completed = true,
            today = today,
            nowMillis = 3_000L
        )
        assertEquals(CheckInResult.Updated, validBackfill)
    }
}
