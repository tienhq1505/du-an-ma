package com.sinhluc.app.data

import com.sinhluc.app.data.backup.AutoBackupGateway
import com.sinhluc.app.data.backup.AutoBackupMeta
import com.sinhluc.app.data.backup.ValidationOutcome
import com.sinhluc.app.data.backup.WebTaskMatchPlan
import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.db.TaskLogEntity
import com.sinhluc.app.data.domain.DayStatus
import com.sinhluc.app.data.domain.YearMonthKey
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.model.TaskCategory
import com.sinhluc.app.data.repository.SinhLucRepository
import com.sinhluc.app.data.repository.TaskStorageGateway
import com.sinhluc.app.data.settings.SettingsGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class Step6SettingsGateway : SettingsGateway {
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

/**
 * In-memory storage có hỗ trợ snapshot rollback thật sự khi `runInTransaction` ném ngoại lệ
 * để kiểm chứng tính nguyên tử của transaction Nhập / Khôi phục.
 */
private class TransactionalStep6StorageGateway : TaskStorageGateway {
    val tasks = linkedMapOf<String, TaskEntity>()
    val logs = linkedMapOf<Pair<String, String>, TaskLogEntity>()
    val materializedDays = linkedMapOf<String, MaterializedDayEntity>()

    var failOnUpsertLogDate: String? = null

    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        val snapshotTasks = LinkedHashMap(tasks)
        val snapshotLogs = LinkedHashMap(logs)
        val snapshotMat = LinkedHashMap(materializedDays)
        return try {
            block()
        } catch (t: Throwable) {
            tasks.clear()
            tasks.putAll(snapshotTasks)
            logs.clear()
            logs.putAll(snapshotLogs)
            materializedDays.clear()
            materializedDays.putAll(snapshotMat)
            throw t
        }
    }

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
        if (failOnUpsertLogDate != null && log.date == failOnUpsertLogDate) {
            throw IllegalStateException("Giả lập lỗi giữa chừng trong transaction tại ngày ${log.date}")
        }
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

private class FakeAutoBackupGateway(
    var shouldThrowOnSave: Boolean = false
) : AutoBackupGateway {
    private val saved = linkedMapOf<String, Pair<AutoBackupMeta, String>>()

    override suspend fun saveAutoBackup(jsonContent: String, nowMillis: Long): AutoBackupMeta {
        if (shouldThrowOnSave) {
            throw RuntimeException("Giả lập không ghi được bản tự sao lưu")
        }
        val name = "sinhluc-auto-backup-$nowMillis.json"
        val meta = AutoBackupMeta(name, nowMillis, jsonContent.encodeToByteArray().size.toLong())
        saved[name] = meta to jsonContent
        return meta
    }

    override suspend fun listAutoBackups(): List<AutoBackupMeta> =
        saved.values.map { it.first }.sortedByDescending { it.createdAtMillis }

    override suspend fun readAutoBackup(fileName: String): String? =
        saved[fileName]?.second
}

class BackupAndWebImportStep6Test {

    @Test
    fun invalidBackupOrInvalidWebJsonIsRejectedUpfrontWithZeroDatabaseChanges() = runTest {
        val storage = TransactionalStep6StorageGateway()
        val settings = Step6SettingsGateway()
        val autoBackup = FakeAutoBackupGateway()
        val repo = SinhLucRepository(storage, settings, autoBackup)

        val today = LocalDate.parse("2026-09-10")
        repo.ensureInitialized(today, 1_000L)
        val initialTasks = storage.getAllTasksIncludingDeleted()
        repo.setTaskCompletion(initialTasks[0].id, today, true, today, 2_000L)
        val snapshotLogsBefore = storage.getAllLogsIncludingDeleted()

        // 1. Hàng loạt file sao lưu JSON bị lỗi
        val invalidBackups = listOf(
            "",
            "{ broken json",
            """{"formatVersion":1,"appId":"wrong.app","exportedAtMillis":100,"trackingStartDate":"2026-09-10","tasks":[]}""",
            // Giờ nhắc 25:00 không hợp lệ
            """{"formatVersion":1,"appId":"com.sinhluc.app","exportedAtMillis":100,"trackingStartDate":"2026-09-10","tasks":[{"id":"t1","alarmSlotId":10001,"name":"A","category":"HEALTH","reminderHour":25,"reminderMinute":0,"repeatDaysMask":127,"isEnabled":true,"sortOrder":0,"createdAt":1,"updatedAt":1,"deletedAt":null}],"taskLogs":[]}""",
            // TaskLog trỏ tới taskId không tồn tại
            """{"formatVersion":1,"appId":"com.sinhluc.app","exportedAtMillis":100,"trackingStartDate":"2026-09-10","tasks":[{"id":"t1","alarmSlotId":10001,"name":"A","category":"HEALTH","reminderHour":6,"reminderMinute":0,"repeatDaysMask":127,"isEnabled":true,"sortOrder":0,"createdAt":1,"updatedAt":1,"deletedAt":null}],"taskLogs":[{"id":"l1","taskId":"missing","date":"2026-09-10","isCompleted":true,"completedAt":1,"updatedAt":1,"deletedAt":null}]}"""
        )
        for (bad in invalidBackups) {
            assertIs<ValidationOutcome.Invalid>(repo.previewFullBackupRestore(bad, today))
        }

        // 2. Hàng loạt file JSON bản web bị lỗi
        val invalidWebFiles = listOf(
            """{"names":["A","B","C"],"days":{"2026-09-01":[true,false,true]}}""", // Chỉ có 3 tên
            """{"names":["A","B","C","D"],"days":{"2026-09-01":[true,false,true]}}""", // Mảng ngày thiếu phần tử thứ 4
            """{"names":["A","B","C","D"],"days":{"2026-09-01":[1,0,true,false]}}""", // Số thay vì boolean
            """{"names":["A","B","C","D"],"days":{"2026-09-15":[true,true,true,true]}}""", // Ngày ở tương lai (> today)
            """{"names":["A","A","C","D"],"days":{"2026-09-01":[true,false,true,false]}}""" // Tên bị trùng
        )
        for (badWeb in invalidWebFiles) {
            assertIs<ValidationOutcome.Invalid>(repo.previewWebJsonImport(badWeb, today, 3_000L))
        }

        // Xác nhận DB hoàn toàn không bị thay đổi gì và chưa sinh bản auto-backup nào
        assertEquals(initialTasks, storage.getAllTasksIncludingDeleted())
        assertEquals(snapshotLogsBefore, storage.getAllLogsIncludingDeleted())
        assertTrue(autoBackup.listAutoBackups().isEmpty())
    }

    @Test
    fun webImportPreviewsNameMatchingCreatesAutoBackupAndFillsAllMissingDaysInSpan() = runTest {
        val storage = TransactionalStep6StorageGateway()
        val settings = Step6SettingsGateway()
        val autoBackup = FakeAutoBackupGateway()
        val repo = SinhLucRepository(storage, settings, autoBackup)

        val today = LocalDate.parse("2026-09-04")
        repo.ensureInitialized(today, 1_000L)

        // Bản web có:
        // - Tên #1 khớp nguyên "Dậy trước 06:30"
        // - Tên #2..#4 hơi khác tên mặc định -> sẽ hiện phương án RenameDefault
        // - Dữ liệu có ngày 2026-09-01 (3/4 = Ngày tốt) và 2026-09-04 (4/4 = Ngày tốt),
        //   BỎ KHUYẾT 2 ngày ở giữa là 2026-09-02 và 2026-09-03!
        val webJson = """
            {
              "names": [
                "Dậy trước 06:30",
                "Đi bộ buổi tối",
                "Tắt PC lúc 23h",
                "Đi ngủ trước 23h30"
              ],
              "days": {
                "2026-09-01": [true, true, true, false],
                "2026-09-04": [true, true, true, true]
              }
            }
        """.trimIndent()

        val previewOutcome = repo.previewWebJsonImport(webJson, today, 2_000L)
        val preview = assertIs<ValidationOutcome.Valid<com.sinhluc.app.data.backup.WebImportPreview>>(previewOutcome).value

        assertIs<WebTaskMatchPlan.MatchExisting>(preview.matchPlans[0])
        assertIs<WebTaskMatchPlan.RenameDefault>(preview.matchPlans[1])
        assertEquals(4, preview.totalSpanDays)
        assertEquals(2, preview.daysInFileCount)
        assertEquals(2, preview.missingGapDaysCount) // 02/09 và 03/09 bị khuyết

        // Thực thi nhập
        val backupMeta = repo.executeWebJsonImport(preview, today, 5_000L)
        assertNotNull(backupMeta)
        assertEquals(1, autoBackup.listAutoBackups().size)

        // trackingStartDate phải lùi về 2026-09-01
        assertEquals(LocalDate.parse("2026-09-01"), repo.getTrackingStartDate(today))

        // Hai ngày khuyết 02/09 và 03/09 phải có đủ 4 dòng TaskLog với 0 việc xong (ZERO_DAY)
        val month = repo.getCalendarMonthData(YearMonthKey(2026, 9), today, 6_000L)
        val byDate = month.days.associateBy { it.date }
        assertEquals(DayStatus.GOOD_DAY, byDate.getValue(LocalDate.parse("2026-09-01")).evaluation.status)
        assertEquals(DayStatus.ZERO_DAY, byDate.getValue(LocalDate.parse("2026-09-02")).evaluation.status)
        assertEquals(4, storage.getActiveLogsForDate("2026-09-02").size)
        assertEquals(0, storage.getActiveLogsForDate("2026-09-02").count { it.isCompleted })
        assertEquals(DayStatus.ZERO_DAY, byDate.getValue(LocalDate.parse("2026-09-03")).evaluation.status)
        assertEquals(DayStatus.GOOD_DAY, byDate.getValue(LocalDate.parse("2026-09-04")).evaluation.status)

        // Tổng ngày tốt = 2 (01/09 và 04/09), chuỗi tại 04/09 = 1 (vì 02-03/09 là 0/4 làm ngắt chuỗi)
        val summary = repo.getProgressSummary(today, 6_000L)
        assertEquals(2, summary.totalGoodDays)
        assertEquals(1, summary.currentStreak)
    }

    @Test
    fun fullBackupExportAndRestoreRoundTripWithoutDuplicatingDefaultTasks() = runTest {
        val storage = TransactionalStep6StorageGateway()
        val settings = Step6SettingsGateway()
        val autoBackup = FakeAutoBackupGateway()
        val repo = SinhLucRepository(storage, settings, autoBackup)

        val day1 = LocalDate.parse("2026-09-10")
        val day2 = LocalDate.parse("2026-09-11")
        repo.ensureInitialized(day1, 1_000L)
        val tasksDay1 = storage.getNonDeletedTasks()
        tasksDay1.take(3).forEach { repo.setTaskCompletion(it.id, day1, true, day1, 2_000L) }
        repo.createTask("Đọc sách", TaskCategory.PERSONAL, 20, 0, RepeatDays.EVERY_DAY, day2, 3_000L)

        // Xuất bản sao lưu JSON đầy đủ ở day2
        val exportedJson = repo.exportFullBackupJson(day2, 4_000L)

        // Giả lập cài mới trên máy khác (seed ra 4 UUID mặc định hoàn toàn khác)
        val freshStorage = TransactionalStep6StorageGateway()
        val freshSettings = Step6SettingsGateway()
        val freshAutoBackup = FakeAutoBackupGateway()
        val freshRepo = SinhLucRepository(freshStorage, freshSettings, freshAutoBackup)
        freshRepo.ensureInitialized(day2, 5_000L)
        assertEquals(4, freshStorage.getNonDeletedTasks().size)

        // Xem trước & khôi phục bản sao lưu sang máy mới
        val preview = assertIs<ValidationOutcome.Valid<com.sinhluc.app.data.backup.FullBackupPreview>>(
            freshRepo.previewFullBackupRestore(exportedJson, day2)
        ).value
        assertEquals(5, preview.activeTaskCount)

        val autoMeta = freshRepo.executeFullBackupRestore(preview, day2, 6_000L)
        assertNotNull(autoMeta)

        // Phải có đúng 5 việc từ bản sao lưu (KHÔNG bị nhân đôi thành 9 việc!), giữ nguyên ngày tốt của day1
        assertEquals(5, freshStorage.getNonDeletedTasks().size)
        assertEquals(day1, freshRepo.getTrackingStartDate(day2))
        val summaryRestored = freshRepo.getProgressSummary(day2, 7_000L)
        assertEquals(1, summaryRestored.totalGoodDays)
    }

    @Test
    fun transactionRollbackOrAutoBackupFailureLeavesCurrentDataCompletelyUntouched() = runTest {
        val storage = TransactionalStep6StorageGateway()
        val settings = Step6SettingsGateway()
        val autoBackup = FakeAutoBackupGateway()
        val repo = SinhLucRepository(storage, settings, autoBackup)

        val today = LocalDate.parse("2026-09-20")
        repo.ensureInitialized(today, 1_000L)
        val tasksBefore = storage.getAllTasksIncludingDeleted()
        repo.setTaskCompletion(tasksBefore[0].id, today, true, today, 2_000L)
        val logsBefore = storage.getAllLogsIncludingDeleted()

        val webJson = """
            {
              "names": ["Việc 1", "Việc 2", "Việc 3", "Việc 4"],
              "days": {
                "2026-09-18": [true, true, true, true],
                "2026-09-19": [true, true, false, false]
              }
            }
        """.trimIndent()
        val preview = assertIs<ValidationOutcome.Valid<com.sinhluc.app.data.backup.WebImportPreview>>(
            repo.previewWebJsonImport(webJson, today, 3_000L)
        ).value

        // Kịch bản A: Tự sao lưu thất bại -> hủy ngay trước khi chạm DB
        autoBackup.shouldThrowOnSave = true
        assertFailsWith<RuntimeException> {
            repo.executeWebJsonImport(preview, today, 4_000L)
        }
        assertEquals(tasksBefore, storage.getAllTasksIncludingDeleted())
        assertEquals(logsBefore, storage.getAllLogsIncludingDeleted())
        assertEquals(today, repo.getTrackingStartDate(today))

        // Kịch bản B: Tự sao lưu thành công nhưng lỗi giữa chừng trong transaction -> rollback 100%,
        // và bản tự sao lưu trước khi nhập vẫn còn để đối chứng!
        autoBackup.shouldThrowOnSave = false
        storage.failOnUpsertLogDate = "2026-09-19"
        assertFailsWith<IllegalStateException> {
            repo.executeWebJsonImport(preview, today, 5_000L)
        }
        assertEquals(tasksBefore, storage.getAllTasksIncludingDeleted())
        assertEquals(logsBefore, storage.getAllLogsIncludingDeleted())
        assertEquals(today, repo.getTrackingStartDate(today))
        assertEquals(1, autoBackup.listAutoBackups().size)
    }
}
