package com.sinhluc.app.data.alarm

import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.model.TaskCategory
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MultiAlarmStep3Test {

    private val tz = TimeZone.of("Asia/Ho_Chi_Minh")

    private fun bedtimeTask() = TaskEntity(
        id = "task-sleep",
        alarmSlotId = 10_004,
        name = "Lên giường trước 23:30",
        category = TaskCategory.HEALTH.code,
        reminderHour = 23,
        reminderMinute = 15,
        repeatDaysMask = RepeatDays.EVERY_DAY,
        isEnabled = true,
        sortOrder = 3,
        createdAt = 1_000L,
        updatedAt = 1_000L,
        deletedAt = null
    )

    @Test
    fun snoozeAcrossMidnightPreservesOriginalDateAndNeverOverwritesNextDayRegularAlarm() {
        val task = bedtimeTask()
        val syncAt2200 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-10"), 22, 0, tz)
        val synced = MultiAlarmStateMachine.syncFromRoom(
            state = DpAlarmStoreState(),
            allTasks = listOf(task),
            completedDatesByTaskId = emptyMap(),
            nowMillis = syncAt2200,
            timeZone = tz
        )

        // 1. 23:15 ngày 2026-07-10 chuông kêu -> lịch định kỳ tự đặt ngay cho 23:15 ngày 2026-07-11
        val ring2315 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-10"), 23, 15, tz)
        val expectedNextDayRegularMillis =
            AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-11"), 23, 15, tz)

        val rang = MultiAlarmStateMachine.onRegularAlarmTriggered(
            state = synced.newState,
            taskId = task.id,
            nowMillis = ring2315,
            timeZone = tz
        )
        assertEquals("2026-07-11", rang.newState.entries[task.id]!!.nextRegularDate)
        assertEquals(expectedNextDayRegularMillis, rang.newState.entries[task.id]!!.nextRegularTriggerAtMillis)

        // 2. Lúc 23:50 ngày 2026-07-10, người dùng bấm "Hoãn 15 phút" -> sẽ nổ lúc 00:05 ngày 2026-07-11
        val clickSnoozeAt2350 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-10"), 23, 50, tz)
        val snoozed1 = MultiAlarmStateMachine.onSnoozeActionClicked(
            state = rang.newState,
            taskId = task.id,
            scheduledForDateFromAction = "2026-07-10",
            nowMillis = clickSnoozeAt2350
        )

        // Lệnh đặt hoãn dùng ScheduleSnoozeAlarm (requestCode riêng), KHÔNG phát bất kỳ lệnh ScheduleRegularAlarm nào ghi đè lịch 23:15 ngày 11/07
        assertTrue(snoozed1.commands.filterIsInstance<AlarmCommand.ScheduleRegularAlarm>().isEmpty())
        val snoozeCmd1 = snoozed1.commands.filterIsInstance<AlarmCommand.ScheduleSnoozeAlarm>().single()
        val expected0005NextMorning =
            AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-11"), 0, 5, tz)
        assertEquals(expected0005NextMorning, snoozeCmd1.triggerAtMillis)
        assertEquals("2026-07-10", snoozeCmd1.scheduledForDate)
        assertEquals(1, snoozeCmd1.snoozeCount)

        // Lịch định kỳ của tối 2026-07-11 23:15 vẫn nguyên vẹn!
        assertEquals("2026-07-11", snoozed1.newState.entries[task.id]!!.nextRegularDate)
        assertEquals(
            expectedNextDayRegularMillis,
            snoozed1.newState.entries[task.id]!!.nextRegularTriggerAtMillis
        )

        // 3. Lúc 00:05 sáng ngày 2026-07-11 (đã qua nửa đêm), chuông hoãn nổ:
        // Thông báo phát lại vẫn giữ nguyên scheduledForDate = "2026-07-10" và snoozeCount = 1!
        val snoozeRang = MultiAlarmStateMachine.onSnoozeAlarmTriggered(
            state = snoozed1.newState,
            taskId = task.id
        )
        val notifyAfterMidnight =
            snoozeRang.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>().single()
        assertEquals("2026-07-10", notifyAfterMidnight.scheduledForDate)
        assertEquals(1, notifyAfterMidnight.snoozeCount)
        assertTrue(MultiAlarmStateMachine.canSnooze(notifyAfterMidnight.snoozeCount))

        // 4. Lúc 00:06 sáng 2026-07-11, người dùng bấm nút "Xong" trên thông báo:
        // Phải ghi hoàn thành cho đúng ngày "2026-07-10", và giữ nguyên lịch định kỳ 23:15 của tối "2026-07-11"!
        val clickDoneAt0006 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-11"), 0, 6, tz)
        val doneRes = MultiAlarmStateMachine.onDoneActionClicked(
            state = snoozeRang.newState,
            taskId = task.id,
            alarmSlotIdFromAction = task.alarmSlotId,
            scheduledForDateFromAction = notifyAfterMidnight.scheduledForDate,
            nowMillis = clickDoneAt0006,
            timeZone = tz
        )

        val pending = doneRes.newState.pendingCompletions.single()
        assertEquals("2026-07-10", pending.scheduledForDate)
        assertTrue("2026-07-10" in doneRes.newState.entries[task.id]!!.completedDates)
        assertFalse("2026-07-11" in doneRes.newState.entries[task.id]!!.completedDates)
        assertEquals("2026-07-11", doneRes.newState.entries[task.id]!!.nextRegularDate)
        assertNull(doneRes.newState.entries[task.id]!!.activeSession)
    }

    @Test
    fun snoozeLimitedToMaximumTwoTimesPerAlertSession() {
        val task = bedtimeTask()
        val syncAt = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-15"), 22, 0, tz)
        var state = MultiAlarmStateMachine.syncFromRoom(
            state = DpAlarmStoreState(),
            allTasks = listOf(task),
            completedDatesByTaskId = emptyMap(),
            nowMillis = syncAt,
            timeZone = tz
        ).newState

        val ringAt = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-15"), 23, 15, tz)
        state = MultiAlarmStateMachine.onRegularAlarmTriggered(state, task.id, ringAt, tz).newState

        // Lần hoãn 1 (0 -> 1): được phép
        val s1 = MultiAlarmStateMachine.onSnoozeActionClicked(state, task.id, "2026-07-15", ringAt + 60_000L)
        assertEquals(1, s1.commands.filterIsInstance<AlarmCommand.ScheduleSnoozeAlarm>().size)
        state = MultiAlarmStateMachine.onSnoozeAlarmTriggered(s1.newState, task.id).newState

        // Lần hoãn 2 (1 -> 2): được phép
        val s2 = MultiAlarmStateMachine.onSnoozeActionClicked(state, task.id, "2026-07-15", ringAt + 20 * 60_000L)
        assertEquals(1, s2.commands.filterIsInstance<AlarmCommand.ScheduleSnoozeAlarm>().size)
        val rangAfterSecondSnooze = MultiAlarmStateMachine.onSnoozeAlarmTriggered(s2.newState, task.id)
        val thirdNotification =
            rangAfterSecondSnooze.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>().single()
        assertEquals(2, thirdNotification.snoozeCount)
        // Khi nổ sau lần hoãn thứ 2: canSnooze(2) == false -> nút Hoãn 15 phút bị ẩn
        assertFalse(MultiAlarmStateMachine.canSnooze(thirdNotification.snoozeCount))

        // Nếu có intent hoãn lần 3 gửi tới -> bị từ chối, không đặt thêm báo thức hoãn
        val s3 = MultiAlarmStateMachine.onSnoozeActionClicked(
            rangAfterSecondSnooze.newState,
            task.id,
            "2026-07-15",
            ringAt + 40 * 60_000L
        )
        assertTrue(s3.commands.filterIsInstance<AlarmCommand.ScheduleSnoozeAlarm>().isEmpty())
    }

    @Test
    fun overdueSnoozeDuringRebootCatchesUpOnceWithOriginalDateAndSnoozeCount() {
        val task = bedtimeTask()
        val syncAt = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-20"), 22, 0, tz)
        var state = MultiAlarmStateMachine.syncFromRoom(
            state = DpAlarmStoreState(),
            allTasks = listOf(task),
            completedDatesByTaskId = emptyMap(),
            nowMillis = syncAt,
            timeZone = tz
        ).newState

        val ringAt = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-20"), 23, 15, tz)
        state = MultiAlarmStateMachine.onRegularAlarmTriggered(state, task.id, ringAt, tz).newState

        // Hoãn lần 1 lúc 23:20 (hẹn nổ 23:35), nhưng máy tắt nguồn tới 00:10 sáng hôm sau mới lên màn hình khóa Direct Boot
        val snoozeClickAt = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-20"), 23, 20, tz)
        state = MultiAlarmStateMachine.onSnoozeActionClicked(state, task.id, "2026-07-20", snoozeClickAt).newState

        val rebootAt0010 = AlarmTimeCalculator.toEpochMillis(LocalDate.parse("2026-07-21"), 0, 10, tz)
        val catchUpRes = MultiAlarmStateMachine.onRescheduleOrCatchUpAll(state, rebootAt0010, tz)

        val catchUpNotif = catchUpRes.commands.filterIsInstance<AlarmCommand.ShowTaskNotification>().single()
        assertTrue(catchUpNotif.isCatchUp)
        assertEquals("2026-07-20", catchUpNotif.scheduledForDate)
        assertEquals(1, catchUpNotif.snoozeCount)
        assertEquals("2026-07-21", catchUpRes.newState.entries[task.id]!!.nextRegularDate)
    }
}
