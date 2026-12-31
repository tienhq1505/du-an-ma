package com.sinhluc.app.data.alarm

import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.model.TaskCategory
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MultiAlarmStep2Test {

    private val tz = TimeZone.of("Asia/Ho_Chi_Minh")

    private fun sampleTask(
        id: String = "task-1",
        slotId: Int = 10_001,
        name: String = "Dậy trước 06:30",
        hour: Int = 6,
        minute: Int = 0,
        repeatMask: Int = RepeatDays.EVERY_DAY
    ) = TaskEntity(
        id = id,
        alarmSlotId = slotId,
        name = name,
        category = TaskCategory.HEALTH.code,
        reminderHour = hour,
        reminderMinute = minute,
        repeatDaysMask = repeatMask,
        isEnabled = true,
        sortOrder = 0,
        createdAt = 1_000L,
        updatedAt = 1_000L,
        deletedAt = null
    )

    @Test
    fun requestCodesAreDistinctBetweenRegularSnoozeActionsAndAcrossTasks() {
        val codesTask1 = setOf(
            AlarmRequestCodes.regularTriggerRequestCode(10_001),
            AlarmRequestCodes.snoozeTriggerRequestCode(10_001),
            AlarmRequestCodes.doneActionRequestCode(10_001),
            AlarmRequestCodes.snoozeActionRequestCode(10_001),
            AlarmRequestCodes.showActivityRequestCode(10_001)
        )
        val codesTask2 = setOf(
            AlarmRequestCodes.regularTriggerRequestCode(10_002),
            AlarmRequestCodes.snoozeTriggerRequestCode(10_002),
            AlarmRequestCodes.doneActionRequestCode(10_002),
            AlarmRequestCodes.snoozeActionRequestCode(10_002),
            AlarmRequestCodes.showActivityRequestCode(10_002)
        )
        assertEquals(5, codesTask1.size)
        assertEquals(5, codesTask2.size)
        assertTrue(codesTask1.intersect(codesTask2).isEmpty())
        assertNotEquals(
            AlarmRequestCodes.notificationId(10_001),
            AlarmRequestCodes.notificationId(10_002)
        )
    }

    @Test
    fun ignoringNotificationStillSchedulesNextRepeatingDayImmediatelyWhenAlarmRings() {
        val task = sampleTask(hour = 6, minute = 0)
        // Đồng bộ lúc 05:30 ngày 2026-07-01
        val syncNow = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-01"), 5, 30, tz)
        val synced = MultiAlarmStateMachine.syncFromRoom(
            state = DpAlarmStoreState(),
            allTasks = listOf(task),
            completedDatesByTaskId = emptyMap(),
            nowMillis = syncNow,
            timeZone = tz
        )

        val initialEntry = synced.newState.entries[task.id]
        assertNotNull(initialEntry)
        assertEquals("2026-07-01", initialEntry.nextRegularDate)

        // Đúng 06:00 ngày 2026-07-01 chuông kêu; người dùng LỜ THÔNG BÁO (không bấm Xong, không bấm Hoãn)
        val ringAtDay1 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-01"), 6, 0, tz)
        val afterDay1Ring = MultiAlarmStateMachine.onRegularAlarmTriggered(
            state = synced.newState,
            taskId = task.id,
            nowMillis = ringAtDay1,
            timeZone = tz
        )

        // Ngay thời điểm chuông kêu, lệnh đặt lịch ngày kế tiếp (2026-07-02 06:00) VÀ lệnh phát thông báo ngày 01/07 đều được tạo
        val expectedDay2Millis = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-02"), 6, 0, tz)
        val scheduleCmd = afterDay1Ring.commands.filterIsInstance<AlarmCommand.ScheduleRegularAlarm>().single()
        assertEquals(expectedDay2Millis, scheduleCmd.triggerAtMillis)

        val notifyCmd = afterDay1Ring.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>().single()
        assertEquals("2026-07-01", notifyCmd.scheduledForDate)
        assertEquals(0, notifyCmd.snoozeCount)

        val entryAfterDay1 = afterDay1Ring.newState.entries[task.id]!!
        assertEquals("2026-07-02", entryAfterDay1.nextRegularDate)
        // Phiên thông báo của ngày 01/07 vẫn giữ đúng scheduledForDate = 2026-07-01, không bị lịch ngày 02/07 ghi đè
        assertEquals("2026-07-01", entryAfterDay1.activeSession?.scheduledForDate)

        // Sáng hôm sau 2026-07-02 06:00 (người dùng đã lờ luôn thông báo hôm qua), chuông ngày 02/07 vẫn nổ đúng hẹn
        // và tự đặt tiếp sang ngày 2026-07-03!
        val afterDay2Ring = MultiAlarmStateMachine.onRegularAlarmTriggered(
            state = afterDay1Ring.newState,
            taskId = task.id,
            nowMillis = expectedDay2Millis,
            timeZone = tz
        )
        val notifyDay2 = afterDay2Ring.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>().single()
        assertEquals("2026-07-02", notifyDay2.scheduledForDate)
        assertEquals("2026-07-03", afterDay2Ring.newState.entries[task.id]!!.nextRegularDate)
    }

    @Test
    fun catchUpFiresExactlyOnceForOverdueTasksAndReschedulesAllFutureAlarms() {
        val taskMorning = sampleTask(id = "t-morning", slotId = 10_001, name = "Dậy sớm", hour = 6, minute = 0)
        val taskEvening = sampleTask(id = "t-evening", slotId = 10_002, name = "Đi bộ tối", hour = 18, minute = 35)

        val syncAt0500 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-05"), 5, 0, tz)
        val synced = MultiAlarmStateMachine.syncFromRoom(
            state = DpAlarmStoreState(),
            allTasks = listOf(taskMorning, taskEvening),
            completedDatesByTaskId = emptyMap(),
            nowMillis = syncAt0500,
            timeZone = tz
        )

        // Máy tắt từ 05:10 đến 07:30 mới khởi động lên màn hình khóa (LOCKED_BOOT_COMPLETED lúc 07:30):
        // - Việc 06:00 đã qua -> phải báo bù đúng 1 lần và đặt lịch cho 06:00 ngày mai (2026-07-06).
        // - Việc 18:35 vẫn ở tương lai -> đặt lại lịch cho 18:35 hôm nay (2026-07-05), không báo bù.
        val lockedBootAt0730 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-05"), 7, 30, tz)
        val lockedBootRes = MultiAlarmStateMachine.onRescheduleOrCatchUpAll(
            state = synced.newState,
            nowMillis = lockedBootAt0730,
            timeZone = tz
        )

        val notificationsOnLockedBoot =
            lockedBootRes.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>()
        assertEquals(1, notificationsOnLockedBoot.size)
        assertEquals("t-morning", notificationsOnLockedBoot.single().taskId)
        assertTrue(notificationsOnLockedBoot.single().isCatchUp)
        assertEquals("2026-07-05", notificationsOnLockedBoot.single().scheduledForDate)

        val scheduledRegulars =
            lockedBootRes.commands.filterIsInstance<AlarmCommand.ScheduleRegularAlarm>()
        assertEquals(2, scheduledRegulars.size)
        assertEquals("2026-07-06", lockedBootRes.newState.entries["t-morning"]!!.nextRegularDate)
        assertEquals("2026-07-05", lockedBootRes.newState.entries["t-evening"]!!.nextRegularDate)

        // 1 phút sau (07:31), người dùng mở khóa máy -> BOOT_COMPLETED chạy lần nữa:
        // TUYỆT ĐỐI không được báo bù lần thứ 2 cho t-morning!
        val unlockedBootAt0731 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-05"), 7, 31, tz)
        val unlockedBootRes = MultiAlarmStateMachine.onRescheduleOrCatchUpAll(
            state = lockedBootRes.newState,
            nowMillis = unlockedBootAt0731,
            timeZone = tz
        )
        val notificationsOnUnlock =
            unlockedBootRes.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>()
        assertTrue(notificationsOnUnlock.isEmpty())
    }
}
