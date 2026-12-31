package com.sinhluc.app.data.alarm

import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.model.RepeatDays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

object AlarmRequestCodes {
    fun notificationId(alarmSlotId: Int): Int = alarmSlotId
    fun regularTriggerRequestCode(alarmSlotId: Int): Int = alarmSlotId * 10 + 1
    fun snoozeTriggerRequestCode(alarmSlotId: Int): Int = alarmSlotId * 10 + 2
    fun doneActionRequestCode(alarmSlotId: Int): Int = alarmSlotId * 10 + 3
    fun snoozeActionRequestCode(alarmSlotId: Int): Int = alarmSlotId * 10 + 4
    fun showActivityRequestCode(alarmSlotId: Int): Int = alarmSlotId * 10 + 5
}

@Serializable
data class ActiveAlertSession(
    val scheduledForDate: String,
    val snoozeCount: Int = 0,
    val snoozeTriggerAtMillis: Long? = null
)

@Serializable
data class DpTaskAlarmEntry(
    val taskId: String,
    val alarmSlotId: Int,
    val title: String,
    val reminderHour: Int,
    val reminderMinute: Int,
    val repeatDaysMask: Int,
    val nextRegularDate: String,
    val nextRegularTriggerAtMillis: Long,
    val activeSession: ActiveAlertSession? = null,
    val completedDates: Set<String> = emptySet()
)

@Serializable
data class PendingLockedCompletion(
    val taskId: String,
    val scheduledForDate: String,
    val completedAtMillis: Long
)

@Serializable
data class DpMissedAlarmRecord(
    val taskId: String,
    val taskTitle: String,
    val scheduledForDate: String,
    val triggerAtMillis: Long,
    val detectedAtMillis: Long,
    val reason: String
)

@Serializable
data class DpAlarmStoreState(
    val entries: Map<String, DpTaskAlarmEntry> = emptyMap(),
    val pendingCompletions: List<PendingLockedCompletion> = emptyList(),
    val missedAlarms: List<DpMissedAlarmRecord> = emptyList(),
    val migratedFromPhase0: Boolean = false
)

sealed interface AlarmCommand {
    data class ScheduleRegularAlarm(
        val taskId: String,
        val alarmSlotId: Int,
        val triggerAtMillis: Long
    ) : AlarmCommand

    data class CancelRegularAlarm(
        val taskId: String,
        val alarmSlotId: Int
    ) : AlarmCommand

    data class ScheduleSnoozeAlarm(
        val taskId: String,
        val alarmSlotId: Int,
        val scheduledForDate: String,
        val snoozeCount: Int,
        val triggerAtMillis: Long
    ) : AlarmCommand

    data class CancelSnoozeAlarm(
        val taskId: String,
        val alarmSlotId: Int
    ) : AlarmCommand

    data class ShowTaskNotification(
        val taskId: String,
        val alarmSlotId: Int,
        val title: String,
        val scheduledForDate: String,
        val reminderHour: Int,
        val reminderMinute: Int,
        val snoozeCount: Int,
        val isCatchUp: Boolean,
        val originalTriggerAtMillis: Long
    ) : AlarmCommand

    data class DismissTaskNotification(
        val alarmSlotId: Int
    ) : AlarmCommand
}

data class AlarmTransitionResult(
    val newState: DpAlarmStoreState,
    val commands: List<AlarmCommand>
)

object AlarmTimeCalculator {

    fun toEpochMillis(date: LocalDate, hour: Int, minute: Int, timeZone: TimeZone): Long {
        return LocalDateTime(date, LocalTime(hour, minute, 0, 0))
            .toInstant(timeZone)
            .toEpochMilliseconds()
    }

    /**
     * Tìm mốc nhắc định kỳ tiếp theo ở tương lai (`> nowMillis`) chưa nằm trong `completedDates`.
     * Nếu `strictlyAfterDate != null`, chỉ xét các ngày `> strictlyAfterDate`
     * (dùng ngay khi chuông ngày `strictlyAfterDate` vừa kêu để đặt luôn lịch cho ngày lặp kế tiếp).
     */
    fun findNextRegularOccurrence(
        reminderHour: Int,
        reminderMinute: Int,
        repeatDaysMask: Int,
        completedDates: Set<String>,
        nowMillis: Long,
        timeZone: TimeZone,
        strictlyAfterDate: LocalDate? = null
    ): Pair<LocalDate, Long>? {
        if (repeatDaysMask == 0) return null

        val nowLocalDate = Instant.fromEpochMilliseconds(nowMillis)
            .toLocalDateTime(timeZone)
            .date
        val startDate = if (strictlyAfterDate != null && strictlyAfterDate >= nowLocalDate) {
            strictlyAfterDate.plus(1, DateTimeUnit.DAY)
        } else {
            nowLocalDate
        }

        for (offset in 0..14) {
            val candidateDate = startDate.plus(offset, DateTimeUnit.DAY)
            if (strictlyAfterDate != null && candidateDate <= strictlyAfterDate) continue
            if (!RepeatDays.isScheduledOn(repeatDaysMask, candidateDate)) continue
            if (candidateDate.toString() in completedDates) continue

            val candidateMillis = toEpochMillis(candidateDate, reminderHour, reminderMinute, timeZone)
            if (candidateMillis > nowMillis) {
                return candidateDate to candidateMillis
            }
        }
        return null
    }

    /**
     * Tìm ngày đến hạn gần nhất `<= nowMillis` kể từ `scheduledDate` (phục vụ báo bù đúng 1 lần
     * cho lần lỡ gần nhất nếu máy tắt qua nhiều ngày).
     */
    fun findLatestOverdueScheduledDate(
        fromScheduledDate: LocalDate,
        reminderHour: Int,
        reminderMinute: Int,
        repeatDaysMask: Int,
        nowMillis: Long,
        timeZone: TimeZone
    ): Pair<LocalDate, Long> {
        val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        var latestDate = fromScheduledDate
        var latestMillis = toEpochMillis(fromScheduledDate, reminderHour, reminderMinute, timeZone)

        var cursor = fromScheduledDate.plus(1, DateTimeUnit.DAY)
        var guard = 0
        while (cursor <= today && guard < 370) {
            if (RepeatDays.isScheduledOn(repeatDaysMask, cursor)) {
                val ms = toEpochMillis(cursor, reminderHour, reminderMinute, timeZone)
                if (ms <= nowMillis) {
                    latestDate = cursor
                    latestMillis = ms
                }
            }
            cursor = cursor.plus(1, DateTimeUnit.DAY)
            guard++
        }
        return latestDate to latestMillis
    }
}

object MultiAlarmStateMachine {

    const val MAX_SNOOZE_COUNT = 2
    const val SNOOZE_DURATION_MILLIS = 15 * 60_000L

    fun canSnooze(snoozeCount: Int): Boolean = snoozeCount < MAX_SNOOZE_COUNT

    /**
     * Chỉ xóa đúng những mục `PendingLockedCompletion` đã được ghi thành công vào Room,
     * giữ nguyên các mục chưa ghi hoặc các mục mới được thêm vào trong lúc đang ghi Room.
     */
    fun removeFlushedPendingCompletions(
        state: DpAlarmStoreState,
        flushedItems: Set<PendingLockedCompletion>
    ): DpAlarmStoreState {
        if (flushedItems.isEmpty() || state.pendingCompletions.isEmpty()) {
            return state
        }
        val remaining = state.pendingCompletions.filterNot { it in flushedItems }
        return if (remaining.size == state.pendingCompletions.size) {
            state
        } else {
            state.copy(pendingCompletions = remaining)
        }
    }

    /**
     * Xử lý khi người dùng bấm nút "Hoãn 15 phút" trên thông báo:
     * - Dùng snoozeTriggerRequestCode riêng, TUYỆT ĐỐI không ghi đè nextRegularDate / regularTriggerRequestCode của ngày sau.
     * - Giữ nguyên scheduledForDate của lần nhắc này (kể cả khi hoãn trôi qua nửa đêm).
     * - Tối đa 2 lần hoãn cho mỗi phiên nhắc.
     */
    fun onSnoozeActionClicked(
        state: DpAlarmStoreState,
        taskId: String,
        scheduledForDateFromAction: String,
        nowMillis: Long
    ): AlarmTransitionResult {
        val entry = state.entries[taskId] ?: return AlarmTransitionResult(state, emptyList())
        val commands = mutableListOf<AlarmCommand>(
            AlarmCommand.DismissTaskNotification(entry.alarmSlotId)
        )

        val targetDate = scheduledForDateFromAction.ifBlank {
            entry.activeSession?.scheduledForDate.orEmpty()
        }
        if (targetDate.isBlank()) {
            return AlarmTransitionResult(state, commands)
        }

        if (targetDate in entry.completedDates) {
            if (entry.activeSession?.scheduledForDate == targetDate) {
                if (entry.activeSession.snoozeTriggerAtMillis != null) {
                    commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
                }
                val updatedMap = state.entries.toMutableMap()
                updatedMap[taskId] = entry.copy(activeSession = null)
                return AlarmTransitionResult(state.copy(entries = updatedMap), commands)
            }
            return AlarmTransitionResult(state, commands)
        }

        val currentSnoozeCount = if (entry.activeSession?.scheduledForDate == targetDate) {
            entry.activeSession.snoozeCount
        } else {
            0
        }
        if (!canSnooze(currentSnoozeCount)) {
            return AlarmTransitionResult(state, commands)
        }

        val nextSnoozeCount = currentSnoozeCount + 1
        val snoozeTriggerAt = nowMillis + SNOOZE_DURATION_MILLIS
        val updatedSession = ActiveAlertSession(
            scheduledForDate = targetDate,
            snoozeCount = nextSnoozeCount,
            snoozeTriggerAtMillis = snoozeTriggerAt
        )
        commands += AlarmCommand.ScheduleSnoozeAlarm(
            taskId = entry.taskId,
            alarmSlotId = entry.alarmSlotId,
            scheduledForDate = targetDate,
            snoozeCount = nextSnoozeCount,
            triggerAtMillis = snoozeTriggerAt
        )

        val updatedMap = state.entries.toMutableMap()
        updatedMap[taskId] = entry.copy(activeSession = updatedSession)
        return AlarmTransitionResult(state.copy(entries = updatedMap), commands)
    }

    /**
     * Xử lý khi chuông hoãn 15 phút (`snoozeTriggerRequestCode`) nổ:
     * - Phát lại thông báo với đúng scheduledForDate gốc và snoozeCount hiện tại (1 hoặc 2).
     * - Không làm thay đổi nextRegularDate của ngày lặp kế tiếp.
     */
    fun onSnoozeAlarmTriggered(
        state: DpAlarmStoreState,
        taskId: String
    ): AlarmTransitionResult {
        val entry = state.entries[taskId] ?: return AlarmTransitionResult(state, emptyList())
        val session = entry.activeSession ?: return AlarmTransitionResult(state, emptyList())
        val snoozeTriggerAt = session.snoozeTriggerAtMillis
            ?: return AlarmTransitionResult(state, emptyList())

        val commands = mutableListOf<AlarmCommand>()
        val updatedMap = state.entries.toMutableMap()

        if (session.scheduledForDate in entry.completedDates) {
            commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
            updatedMap[taskId] = entry.copy(activeSession = null)
            return AlarmTransitionResult(state.copy(entries = updatedMap), commands)
        }

        val activeDisplaySession = session.copy(snoozeTriggerAtMillis = null)
        updatedMap[taskId] = entry.copy(activeSession = activeDisplaySession)
        commands += AlarmCommand.ShowTaskNotification(
            taskId = entry.taskId,
            alarmSlotId = entry.alarmSlotId,
            title = entry.title,
            scheduledForDate = session.scheduledForDate,
            reminderHour = entry.reminderHour,
            reminderMinute = entry.reminderMinute,
            snoozeCount = session.snoozeCount,
            isCatchUp = false,
            originalTriggerAtMillis = snoozeTriggerAt
        )
        return AlarmTransitionResult(state.copy(entries = updatedMap), commands)
    }

    /**
     * Xử lý khi người dùng bấm nút "Xong" trên thông báo (kể cả khi máy chưa mở khóa Direct Boot,
     * hoặc khi thông báo đã được hoãn qua nửa đêm sang ngày hôm sau):
     * - Ghi hoàn thành cho đúng `scheduledForDate` đi kèm thông báo đó.
     * - Đóng thông báo, hủy lịch hoãn (nếu có), giữ nguyên lịch định kỳ của ngày mới.
     * - Lưu bền vững vào `pendingCompletions` trong DP Store để xả vào Room ngay khi mở khóa.
     */
    fun onDoneActionClicked(
        state: DpAlarmStoreState,
        taskId: String,
        alarmSlotIdFromAction: Int,
        scheduledForDateFromAction: String,
        nowMillis: Long,
        timeZone: TimeZone
    ): AlarmTransitionResult {
        val entry = state.entries[taskId]
        val slotId = entry?.alarmSlotId ?: alarmSlotIdFromAction
        val commands = mutableListOf<AlarmCommand>()
        if (slotId > 0) {
            commands += AlarmCommand.DismissTaskNotification(slotId)
        }

        val targetDate = scheduledForDateFromAction.ifBlank {
            entry?.activeSession?.scheduledForDate.orEmpty()
        }
        if (targetDate.isBlank()) {
            return AlarmTransitionResult(state, commands)
        }

        val updatedMap = state.entries.toMutableMap()
        if (entry != null) {
            val newCompleted = entry.completedDates + targetDate
            var clearedSession = entry.activeSession
            if (clearedSession?.scheduledForDate == targetDate) {
                if (clearedSession.snoozeTriggerAtMillis != null) {
                    commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
                }
                clearedSession = null
            }

            var updatedEntry = entry.copy(
                activeSession = clearedSession,
                completedDates = newCompleted
            )

            // Phòng trường hợp hy hữu lịch định kỳ vẫn đang trỏ vào targetDate
            if (updatedEntry.nextRegularDate == targetDate) {
                val parsedTarget = runCatching { LocalDate.parse(targetDate) }.getOrNull()
                val nextOcc = AlarmTimeCalculator.findNextRegularOccurrence(
                    reminderHour = updatedEntry.reminderHour,
                    reminderMinute = updatedEntry.reminderMinute,
                    repeatDaysMask = updatedEntry.repeatDaysMask,
                    completedDates = newCompleted,
                    nowMillis = nowMillis,
                    timeZone = timeZone,
                    strictlyAfterDate = parsedTarget
                )
                if (nextOcc != null) {
                    updatedEntry = updatedEntry.copy(
                        nextRegularDate = nextOcc.first.toString(),
                        nextRegularTriggerAtMillis = nextOcc.second
                    )
                    commands += AlarmCommand.ScheduleRegularAlarm(
                        taskId = updatedEntry.taskId,
                        alarmSlotId = updatedEntry.alarmSlotId,
                        triggerAtMillis = nextOcc.second
                    )
                } else {
                    commands += AlarmCommand.CancelRegularAlarm(updatedEntry.taskId, updatedEntry.alarmSlotId)
                }
            }
            updatedMap[taskId] = updatedEntry
        }

        val updatedPending = state.pendingCompletions
            .filterNot { it.taskId == taskId && it.scheduledForDate == targetDate } +
            PendingLockedCompletion(
                taskId = taskId,
                scheduledForDate = targetDate,
                completedAtMillis = nowMillis
            )

        return AlarmTransitionResult(
            newState = state.copy(
                entries = updatedMap,
                pendingCompletions = updatedPending
            ),
            commands = commands
        )
    }

    /**
     * Xử lý ngay khi chuông định kỳ (`regularTriggerRequestCode`) của một việc kêu:
     * 1. Đặt LUÔN lịch định kỳ cho ngày lặp kế tiếp (dù người dùng có bấm gì hay lờ thông báo).
     * 2. Nếu ngày vừa kêu chưa hoàn thành: mở ActiveAlertSession(scheduledForDate, snoozeCount=0)
     *    và phát thông báo của việc đó.
     */
    fun onRegularAlarmTriggered(
        state: DpAlarmStoreState,
        taskId: String,
        nowMillis: Long,
        timeZone: TimeZone
    ): AlarmTransitionResult {
        val entry = state.entries[taskId] ?: return AlarmTransitionResult(state, emptyList())
        val commands = mutableListOf<AlarmCommand>()

        val dueDateStr = entry.nextRegularDate
        val dueDate = runCatching { LocalDate.parse(dueDateStr) }.getOrNull()
            ?: Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        val dueTriggerAt = entry.nextRegularTriggerAtMillis

        // 1. Luôn tính và đặt ngay lịch định kỳ cho ngày lặp kế tiếp (> dueDate)
        val nextOccurrence = AlarmTimeCalculator.findNextRegularOccurrence(
            reminderHour = entry.reminderHour,
            reminderMinute = entry.reminderMinute,
            repeatDaysMask = entry.repeatDaysMask,
            completedDates = entry.completedDates,
            nowMillis = nowMillis,
            timeZone = timeZone,
            strictlyAfterDate = dueDate
        )

        var updatedEntry = if (nextOccurrence != null) {
            val (nextDate, nextMillis) = nextOccurrence
            commands += AlarmCommand.ScheduleRegularAlarm(
                taskId = entry.taskId,
                alarmSlotId = entry.alarmSlotId,
                triggerAtMillis = nextMillis
            )
            entry.copy(
                nextRegularDate = nextDate.toString(),
                nextRegularTriggerAtMillis = nextMillis
            )
        } else {
            commands += AlarmCommand.CancelRegularAlarm(entry.taskId, entry.alarmSlotId)
            entry
        }

        // 2. Nếu ngày vừa điểm chưa hoàn thành -> phát thông báo và gắn ActiveAlertSession riêng
        if (dueDateStr !in entry.completedDates) {
            if (entry.activeSession?.snoozeTriggerAtMillis != null) {
                commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
            }
            val newSession = ActiveAlertSession(
                scheduledForDate = dueDateStr,
                snoozeCount = 0,
                snoozeTriggerAtMillis = null
            )
            updatedEntry = updatedEntry.copy(activeSession = newSession)
            commands += AlarmCommand.ShowTaskNotification(
                taskId = entry.taskId,
                alarmSlotId = entry.alarmSlotId,
                title = entry.title,
                scheduledForDate = dueDateStr,
                reminderHour = entry.reminderHour,
                reminderMinute = entry.reminderMinute,
                snoozeCount = 0,
                isCatchUp = false,
                originalTriggerAtMillis = dueTriggerAt
            )
        }

        val updatedMap = state.entries.toMutableMap()
        updatedMap[taskId] = updatedEntry
        return AlarmTransitionResult(state.copy(entries = updatedMap), commands)
    }

    /**
     * Đặt lại đủ tất cả báo thức hoặc báo bù 1 lần cho từng việc khi khởi động máy,
     * đổi giờ/múi giờ, cập nhật app, đổi quyền exact alarm hoặc mở lại MainActivity.onResume.
     */
    fun onRescheduleOrCatchUpAll(
        state: DpAlarmStoreState,
        nowMillis: Long,
        timeZone: TimeZone
    ): AlarmTransitionResult {
        if (state.entries.isEmpty()) {
            return AlarmTransitionResult(state, emptyList())
        }

        val commands = mutableListOf<AlarmCommand>()
        val updatedEntries = linkedMapOf<String, DpTaskAlarmEntry>()

        for ((taskId, originalEntry) in state.entries) {
            var entry = originalEntry
            var notifiedCatchUpDate: String? = null

            // Nhánh 1: Kiểm tra phiên hoãn 15 phút (snoozeTriggerRequestCode riêng)
            val session = entry.activeSession
            if (session != null && session.snoozeTriggerAtMillis != null) {
                if (session.scheduledForDate in entry.completedDates) {
                    commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
                    entry = entry.copy(activeSession = null)
                } else if (session.snoozeTriggerAtMillis > nowMillis) {
                    commands += AlarmCommand.ScheduleSnoozeAlarm(
                        taskId = entry.taskId,
                        alarmSlotId = entry.alarmSlotId,
                        scheduledForDate = session.scheduledForDate,
                        snoozeCount = session.snoozeCount,
                        triggerAtMillis = session.snoozeTriggerAtMillis
                    )
                } else {
                    // Mốc hoãn đã qua trong lúc tắt máy -> báo bù đúng 1 lần giữ nguyên scheduledForDate & snoozeCount
                    commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
                    entry = entry.copy(
                        activeSession = session.copy(snoozeTriggerAtMillis = null)
                    )
                    commands += AlarmCommand.ShowTaskNotification(
                        taskId = entry.taskId,
                        alarmSlotId = entry.alarmSlotId,
                        title = entry.title,
                        scheduledForDate = session.scheduledForDate,
                        reminderHour = entry.reminderHour,
                        reminderMinute = entry.reminderMinute,
                        snoozeCount = session.snoozeCount,
                        isCatchUp = true,
                        originalTriggerAtMillis = session.snoozeTriggerAtMillis
                    )
                    notifiedCatchUpDate = session.scheduledForDate
                }
            }

            // Nhánh 2: Kiểm tra lịch nhắc định kỳ (regularTriggerRequestCode)
            val scheduledDate = runCatching { LocalDate.parse(entry.nextRegularDate) }.getOrNull()
            if (scheduledDate != null && entry.repeatDaysMask != 0) {
                val recomputedRegularMillis = AlarmTimeCalculator.toEpochMillis(
                    date = scheduledDate,
                    hour = entry.reminderHour,
                    minute = entry.reminderMinute,
                    timeZone = timeZone
                )

                if (entry.nextRegularDate in entry.completedDates) {
                    // Ngày này đã xong -> đẩy sang ngày lặp kế tiếp
                    val nextOcc = AlarmTimeCalculator.findNextRegularOccurrence(
                        reminderHour = entry.reminderHour,
                        reminderMinute = entry.reminderMinute,
                        repeatDaysMask = entry.repeatDaysMask,
                        completedDates = entry.completedDates,
                        nowMillis = nowMillis,
                        timeZone = timeZone,
                        strictlyAfterDate = scheduledDate
                    )
                    if (nextOcc != null) {
                        entry = entry.copy(
                            nextRegularDate = nextOcc.first.toString(),
                            nextRegularTriggerAtMillis = nextOcc.second
                        )
                        commands += AlarmCommand.ScheduleRegularAlarm(
                            taskId = entry.taskId,
                            alarmSlotId = entry.alarmSlotId,
                            triggerAtMillis = nextOcc.second
                        )
                    } else {
                        commands += AlarmCommand.CancelRegularAlarm(entry.taskId, entry.alarmSlotId)
                    }
                } else if (recomputedRegularMillis > nowMillis) {
                    // Mốc định kỳ vẫn ở tương lai -> đặt lại setAlarmClock
                    entry = entry.copy(nextRegularTriggerAtMillis = recomputedRegularMillis)
                    commands += AlarmCommand.ScheduleRegularAlarm(
                        taskId = entry.taskId,
                        alarmSlotId = entry.alarmSlotId,
                        triggerAtMillis = recomputedRegularMillis
                    )
                } else {
                    // Mốc định kỳ đã trôi qua -> tìm lần đến hạn gần nhất để báo bù 1 lần và đặt lịch tương lai
                    val (latestDueDate, latestDueMillis) = AlarmTimeCalculator.findLatestOverdueScheduledDate(
                        fromScheduledDate = scheduledDate,
                        reminderHour = entry.reminderHour,
                        reminderMinute = entry.reminderMinute,
                        repeatDaysMask = entry.repeatDaysMask,
                        nowMillis = nowMillis,
                        timeZone = timeZone
                    )
                    val latestDueDateStr = latestDueDate.toString()

                    val nextOcc = AlarmTimeCalculator.findNextRegularOccurrence(
                        reminderHour = entry.reminderHour,
                        reminderMinute = entry.reminderMinute,
                        repeatDaysMask = entry.repeatDaysMask,
                        completedDates = entry.completedDates,
                        nowMillis = nowMillis,
                        timeZone = timeZone,
                        strictlyAfterDate = latestDueDate
                    )
                    if (nextOcc != null) {
                        entry = entry.copy(
                            nextRegularDate = nextOcc.first.toString(),
                            nextRegularTriggerAtMillis = nextOcc.second
                        )
                        commands += AlarmCommand.ScheduleRegularAlarm(
                            taskId = entry.taskId,
                            alarmSlotId = entry.alarmSlotId,
                            triggerAtMillis = nextOcc.second
                        )
                    } else {
                        commands += AlarmCommand.CancelRegularAlarm(entry.taskId, entry.alarmSlotId)
                    }

                    if (latestDueDateStr !in entry.completedDates && notifiedCatchUpDate != latestDueDateStr) {
                        if (entry.activeSession?.snoozeTriggerAtMillis != null) {
                            commands += AlarmCommand.CancelSnoozeAlarm(entry.taskId, entry.alarmSlotId)
                        }
                        entry = entry.copy(
                            activeSession = ActiveAlertSession(
                                scheduledForDate = latestDueDateStr,
                                snoozeCount = 0,
                                snoozeTriggerAtMillis = null
                            )
                        )
                        commands += AlarmCommand.ShowTaskNotification(
                            taskId = entry.taskId,
                            alarmSlotId = entry.alarmSlotId,
                            title = entry.title,
                            scheduledForDate = latestDueDateStr,
                            reminderHour = entry.reminderHour,
                            reminderMinute = entry.reminderMinute,
                            snoozeCount = 0,
                            isCatchUp = true,
                            originalTriggerAtMillis = latestDueMillis
                        )
                    }
                }
            }

            updatedEntries[taskId] = entry
        }

        return AlarmTransitionResult(state.copy(entries = updatedEntries), commands)
    }

    /**
     * Đồng bộ từ Room sang DP Store:
     * - Hủy báo thức & đóng thông báo của các việc bị tắt / xóa mềm / không có ngày lặp.
     * - Hủy thông báo & lịch hoãn nếu ngày của phiên thông báo vừa được tích Xong trong app.
     * - Giữ nguyên phiên hoãn 15 phút đang chờ nếu việc chưa xong và vẫn bật.
     * - Cập nhật và đặt lịch định kỳ cho tất cả việc đang bật.
     */
    fun syncFromRoom(
        state: DpAlarmStoreState,
        allTasks: List<TaskEntity>,
        completedDatesByTaskId: Map<String, Set<String>>,
        nowMillis: Long,
        timeZone: TimeZone
    ): AlarmTransitionResult {
        val commands = mutableListOf<AlarmCommand>()
        val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        val minKeepDateStr = today.minus(14, DateTimeUnit.DAY).toString()

        val activeEnabledTasks = allTasks.filter {
            it.deletedAt == null && it.isEnabled && it.repeatDaysMask != 0
        }
        val activeIds = activeEnabledTasks.map { it.id }.toSet()

        // 1. Dọn các việc từng có trong DP nhưng nay bị tắt hoặc xóa
        for ((oldTaskId, oldEntry) in state.entries) {
            if (oldTaskId !in activeIds) {
                commands += AlarmCommand.CancelRegularAlarm(oldTaskId, oldEntry.alarmSlotId)
                commands += AlarmCommand.CancelSnoozeAlarm(oldTaskId, oldEntry.alarmSlotId)
                commands += AlarmCommand.DismissTaskNotification(oldEntry.alarmSlotId)
            }
        }

        // 2. Xây dựng danh sách mới cho các việc đang bật
        val newEntries = linkedMapOf<String, DpTaskAlarmEntry>()
        for (task in activeEnabledTasks) {
            val prevEntry = state.entries[task.id]
            val pendingDatesForTask = state.pendingCompletions
                .asSequence()
                .filter { it.taskId == task.id }
                .map { it.scheduledForDate }
                .toSet()
            val mergedCompleted = (completedDatesByTaskId[task.id].orEmpty() + pendingDatesForTask)
                .filter { it >= minKeepDateStr }
                .toSet()

            // Kiểm tra phiên thông báo/hoãn đang mở
            var preservedSession: ActiveAlertSession? = prevEntry?.activeSession
            if (preservedSession != null) {
                if (preservedSession.scheduledForDate in mergedCompleted) {
                    // Đã tích xong trong app -> hủy hoãn & đóng thông báo ngay ("Đã xong thì không nhắc nữa")
                    commands += AlarmCommand.CancelSnoozeAlarm(task.id, task.alarmSlotId)
                    commands += AlarmCommand.DismissTaskNotification(task.alarmSlotId)
                    preservedSession = null
                } else if (preservedSession.snoozeTriggerAtMillis != null &&
                    preservedSession.snoozeTriggerAtMillis > nowMillis
                ) {
                    // Giữ nguyên lịch hoãn đang đếm ngược trên snoozeTriggerRequestCode riêng
                    commands += AlarmCommand.ScheduleSnoozeAlarm(
                        taskId = task.id,
                        alarmSlotId = task.alarmSlotId,
                        scheduledForDate = preservedSession.scheduledForDate,
                        snoozeCount = preservedSession.snoozeCount,
                        triggerAtMillis = preservedSession.snoozeTriggerAtMillis
                    )
                }
            }

            // Nếu phiên hôm nay vừa nổ (hoặc đang hoãn) cho ngày D, thì lịch định kỳ phải hướng tới ngày > D
            val strictlyAfterForRegular = preservedSession?.scheduledForDate?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            }

            val nextRegular = AlarmTimeCalculator.findNextRegularOccurrence(
                reminderHour = task.reminderHour,
                reminderMinute = task.reminderMinute,
                repeatDaysMask = task.repeatDaysMask,
                completedDates = mergedCompleted,
                nowMillis = nowMillis,
                timeZone = timeZone,
                strictlyAfterDate = strictlyAfterForRegular
            )

            if (nextRegular != null) {
                val (nextDate, nextMillis) = nextRegular
                commands += AlarmCommand.ScheduleRegularAlarm(
                    taskId = task.id,
                    alarmSlotId = task.alarmSlotId,
                    triggerAtMillis = nextMillis
                )
                newEntries[task.id] = DpTaskAlarmEntry(
                    taskId = task.id,
                    alarmSlotId = task.alarmSlotId,
                    title = task.name,
                    reminderHour = task.reminderHour,
                    reminderMinute = task.reminderMinute,
                    repeatDaysMask = task.repeatDaysMask,
                    nextRegularDate = nextDate.toString(),
                    nextRegularTriggerAtMillis = nextMillis,
                    activeSession = preservedSession,
                    completedDates = mergedCompleted
                )
            } else {
                commands += AlarmCommand.CancelRegularAlarm(task.id, task.alarmSlotId)
            }
        }

        return AlarmTransitionResult(
            newState = state.copy(entries = newEntries),
            commands = commands
        )
    }
}
