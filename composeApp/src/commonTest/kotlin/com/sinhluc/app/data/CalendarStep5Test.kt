package com.sinhluc.app.data

import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.db.TaskLogEntity
import com.sinhluc.app.data.domain.DayStatus
import com.sinhluc.app.data.domain.YearMonthKey
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.repository.CheckInResult
import com.sinhluc.app.data.repository.SinhLucRepository
import com.sinhluc.app.data.repository.TaskStorageGateway
import com.sinhluc.app.data.settings.SettingsGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class Step5SettingsGateway : SettingsGateway {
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

private class Step5StorageGateway : TaskStorageGateway {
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

class CalendarStep5Test {

    @Test
    fun monthNavigationCrossesYearBoundaryHandlesLeapYearAndAlignsWeeksMondayToSunday() = runTest {
        val storage = Step5StorageGateway()
        val settings = Step5SettingsGateway()
        val repo = SinhLucRepository(storage, settings)

        val dec2026 = YearMonthKey(2026, 12)
        val jan2027 = dec2026.nextMonth()
        assertEquals(YearMonthKey(2027, 1), jan2027)
        assertEquals(dec2026, jan2027.previousMonth())

        val today = LocalDate.parse("2028-03-05")
        repo.ensureInitialized(LocalDate.parse("2028-02-01"), 1_000L)

        // Tháng 02/2028 là năm nhuận (29 ngày)
        val feb2028 = repo.getCalendarMonthData(YearMonthKey(2028, 2), today, 2_000L)
        assertEquals(29, feb2028.days.size)

        // Mọi hàng tuần phải có đúng 7 cột: cột 0 = Thứ Hai (MONDAY), cột 6 = Chủ Nhật (SUNDAY)
        val expectedWeekdays = listOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
            DayOfWeek.SATURDAY,
            DayOfWeek.SUNDAY
        )
        for (week in feb2028.weeks) {
            assertEquals(7, week.size)
            week.forEachIndexed { colIndex, cell ->
                if (cell != null) {
                    assertEquals(expectedWeekdays[colIndex], cell.date.dayOfWeek)
                }
            }
        }
    }

    @Test
    fun calendarShowsRestDayForUnscheduledDayAndAllColorStatusesCorrectly() = runTest {
        val storage = Step5StorageGateway()
        val settings = Step5SettingsGateway()
        val repo = SinhLucRepository(storage, settings)

        // Bắt đầu theo dõi từ Thứ Sáu 2026-08-07
        val fri = LocalDate.parse("2026-08-07")
        val sat = LocalDate.parse("2026-08-08")
        val sun = LocalDate.parse("2026-08-09") // Sẽ là Ngày nghỉ (0 việc lên lịch vào CN)
        val mon = LocalDate.parse("2026-08-10") // Hôm nay

        repo.ensureInitialized(fri, 1_000L)
        val tasks = storage.getNonDeletedTasks()
        // Chỉnh tất cả 4 việc không lặp vào Chủ Nhật (chỉ T2..T7) ngay trong ngày Thứ Sáu
        val monToSatMask = RepeatDays.EVERY_DAY xor RepeatDays.SUNDAY
        for (t in tasks) {
            repo.updateTask(
                taskId = t.id,
                name = t.name,
                category = com.sinhluc.app.data.model.TaskCategory.HEALTH,
                reminderHour = t.reminderHour,
                reminderMinute = t.reminderMinute,
                repeatDaysMask = monToSatMask,
                isEnabled = true,
                today = fri,
                nowMillis = 2_000L
            )
        }

        // Thứ Sáu: hoàn thành 3/4 việc -> GOOD_DAY (>= 75%)
        repo.setTaskCompletion(tasks[0].id, fri, true, fri, 3_000L)
        repo.setTaskCompletion(tasks[1].id, fri, true, fri, 3_000L)
        repo.setTaskCompletion(tasks[2].id, fri, true, fri, 3_000L)

        // Sang Thứ Hai (2026-08-10): Thứ Bảy sẽ là 0/4 (ZERO_DAY), Chủ Nhật không có việc nào (REST_DAY)
        // Thứ Hai làm 1/4 việc -> PARTIAL_DAY (< 75%)
        repo.ensureInitialized(mon, 10_000L)
        repo.setTaskCompletion(tasks[0].id, mon, true, mon, 11_000L)

        val month = repo.getCalendarMonthData(YearMonthKey(2026, 8), mon, 12_000L)
        val byDate = month.days.associateBy { it.date }

        // Trước trackingStartDate (2026-08-06): OUT_OF_RANGE, không cho tích
        assertEquals(DayStatus.OUT_OF_RANGE, byDate.getValue(LocalDate.parse("2026-08-06")).evaluation.status)
        assertFalse(byDate.getValue(LocalDate.parse("2026-08-06")).evaluation.isEditable)

        // Thứ Sáu (3/4): GOOD_DAY
        assertEquals(DayStatus.GOOD_DAY, byDate.getValue(fri).evaluation.status)
        // Thứ Bảy (0/4): ZERO_DAY
        assertEquals(DayStatus.ZERO_DAY, byDate.getValue(sat).evaluation.status)
        // Chủ Nhật (0 việc được lên lịch): REST_DAY
        assertEquals(DayStatus.REST_DAY, byDate.getValue(sun).evaluation.status)
        // Thứ Hai hôm nay (1/4): PARTIAL_DAY + isToday = true
        assertEquals(DayStatus.PARTIAL_DAY, byDate.getValue(mon).evaluation.status)
        assertTrue(byDate.getValue(mon).isToday)

        // Ngày tương lai (2026-08-11): OUT_OF_RANGE, không cho tích
        assertEquals(DayStatus.OUT_OF_RANGE, byDate.getValue(LocalDate.parse("2026-08-11")).evaluation.status)
        assertFalse(byDate.getValue(LocalDate.parse("2026-08-11")).evaluation.isEditable)
    }

    @Test
    fun backfillingPastDayUpdatesStreakSummaryAndBlocksOutOfBoundsAndSkipsAlarmSyncForOldDays() = runTest {
        val storage = Step5StorageGateway()
        val settings = Step5SettingsGateway()
        var alarmSyncCount = 0
        val repo = SinhLucRepository(
            storage = storage,
            settings = settings,
            onAfterMutationSyncAlarms = { alarmSyncCount++ }
        )

        val day1 = LocalDate.parse("2026-08-17") // Thứ Hai
        val day2 = LocalDate.parse("2026-08-18") // Thứ Ba (thiếu 1 việc mới đạt 75%)
        val day3 = LocalDate.parse("2026-08-19") // Thứ Tư
        val today = LocalDate.parse("2026-08-20") // Thứ Năm (Hôm nay)

        repo.ensureInitialized(day1, 1_000L)
        repo.ensureInitialized(today, 5_000L)
        val tasks = storage.getNonDeletedTasks()

        // Day 1: 4/4 (GOOD_DAY)
        tasks.forEach { repo.setTaskCompletion(it.id, day1, true, today, 6_000L) }
        // Day 2: 2/4 (PARTIAL_DAY -> đang làm đứt chuỗi!)
        repo.setTaskCompletion(tasks[0].id, day2, true, today, 6_000L)
        repo.setTaskCompletion(tasks[1].id, day2, true, today, 6_000L)
        // Day 3: 3/4 (GOOD_DAY)
        repo.setTaskCompletion(tasks[0].id, day3, true, today, 6_000L)
        repo.setTaskCompletion(tasks[1].id, day3, true, today, 6_000L)
        repo.setTaskCompletion(tasks[2].id, day3, true, today, 6_000L)

        // Toàn bộ các lần sửa day1, day2, day3 (< today) ở trên KHÔNG ĐƯỢC đụng vào lịch nhắc!
        assertEquals(0, alarmSyncCount)

        // Trước khi tích bù day2: chuỗi tính đến sáng today chỉ = 1 (của day3), tổng ngày tốt = 2 (day1 + day3)
        val beforeBackfill = repo.getProgressSummary(today, 7_000L)
        assertEquals(2, beforeBackfill.totalGoodDays)
        assertEquals(1, beforeBackfill.currentStreak)
        assertEquals(2, beforeBackfill.currentWeekGoodDays)

        // Tích bù thêm việc thứ 3 cho day2 (2/4 -> 3/4 = GOOD_DAY)
        val backfillRes = repo.setTaskCompletion(tasks[2].id, day2, true, today, 8_000L)
        assertEquals(CheckInResult.Updated, backfillRes)
        // Sửa ngày cũ day2 vẫn không đụng tới lịch nhắc
        assertEquals(0, alarmSyncCount)

        // Ngay sau tích bù: ô day2 đổi sang GOOD_DAY, chuỗi nối liền day1..day3 = 3 ngày, tuần này = 3/5!
        val afterBackfill = repo.getCalendarMonthData(YearMonthKey(2026, 8), today, 9_000L)
        assertEquals(
            DayStatus.GOOD_DAY,
            afterBackfill.days.first { it.date == day2 }.evaluation.status
        )
        val summaryAfter = repo.getProgressSummary(today, 9_000L)
        assertEquals(3, summaryAfter.totalGoodDays)
        assertEquals(3, summaryAfter.currentStreak)
        assertEquals(3, summaryAfter.currentWeekGoodDays)

        // Tích việc của HÔM NAY (today) -> PHẢI kích hoạt đồng bộ thông báo & lịch nhắc!
        assertEquals(CheckInResult.Updated, repo.setTaskCompletion(tasks[0].id, today, true, today, 10_000L))
        assertEquals(1, alarmSyncCount)
        assertEquals(CheckInResult.Updated, repo.setTaskCompletion(tasks[0].id, today, false, today, 11_000L))
        assertEquals(2, alarmSyncCount)

        // Chặn ngày trước trackingStartDate và ngày tương lai
        assertIs<CheckInResult.OutOfTrackingRange>(
            repo.setTaskCompletion(tasks[0].id, LocalDate.parse("2026-08-16"), true, today, 12_000L)
        )
        assertIs<CheckInResult.OutOfTrackingRange>(
            repo.setTaskCompletion(tasks[0].id, LocalDate.parse("2026-08-21"), true, today, 12_000L)
        )
    }
}
