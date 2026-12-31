package com.sinhluc.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.core.app.NotificationCompat
import com.sinhluc.app.MainActivity
import com.sinhluc.app.data.alarm.AlarmCommand
import com.sinhluc.app.data.alarm.AlarmRequestCodes
import com.sinhluc.app.data.alarm.AlarmTransitionResult
import com.sinhluc.app.data.alarm.DpAlarmStoreState
import com.sinhluc.app.data.alarm.DpMissedAlarmRecord
import com.sinhluc.app.data.alarm.MultiAlarmStateMachine
import com.sinhluc.app.data.alarm.PendingLockedCompletion
import com.sinhluc.app.data.db.TaskEntity
import kotlinx.datetime.TimeZone
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Điều phối báo thức đa đầu việc trong device-protected storage ("sinhluc_alarm_dp_v1").
 * An toàn 100% trong Direct Boot (trước khi mở khóa màn hình lần đầu).
 */
object AlarmCoordinator {

    private const val LEGACY_PHASE0_PREFS_NAME = "sinhluc_alarm_dp"
    private const val LEGACY_PHASE0_REQUEST_CODE = 1001

    const val PREFS_NAME = "sinhluc_alarm_dp_v1"
    private const val KEY_STATE_JSON = "alarm_store_state_json"

    const val ACTION_TRIGGER_REGULAR_ALARM = "com.sinhluc.app.action.TRIGGER_REGULAR_ALARM"
    const val ACTION_TRIGGER_SNOOZE_ALARM = "com.sinhluc.app.action.TRIGGER_SNOOZE_ALARM"

    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_ALARM_SLOT_ID = "extra_alarm_slot_id"
    const val EXTRA_SCHEDULED_FOR_DATE = "extra_scheduled_for_date"
    const val EXTRA_SNOOZE_COUNT = "extra_snooze_count"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Hook gắn các nút hành động (Xong / Hoãn 15 phút) ở Bước 3. */
    @Volatile
    var notificationActionProvider: ((Context, AlarmCommand.ShowTaskNotification) -> List<NotificationCompat.Action>)? =
        null

    private fun toDeviceProtectedContext(context: Context): Context {
        return if (context.isDeviceProtectedStorage) {
            context
        } else {
            context.createDeviceProtectedStorageContext()
        }
    }

    private fun prefs(dpContext: Context): SharedPreferences {
        return dpContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true
        }
        val dpContext = toDeviceProtectedContext(context)
        val alarmManager = dpContext.getSystemService(AlarmManager::class.java) ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    private fun loadStateLocked(dpContext: Context): DpAlarmStoreState {
        val raw = prefs(dpContext).getString(KEY_STATE_JSON, null)
        val parsed = if (raw.isNullOrBlank()) {
            DpAlarmStoreState()
        } else {
            runCatching { json.decodeFromString<DpAlarmStoreState>(raw) }
                .getOrElse { DpAlarmStoreState() }
        }
        if (!parsed.migratedFromPhase0) {
            cleanupLegacyPhase0Alarm(dpContext)
            val migrated = parsed.copy(migratedFromPhase0 = true)
            saveStateLocked(dpContext, migrated)
            return migrated
        }
        return parsed
    }

    private fun saveStateLocked(dpContext: Context, state: DpAlarmStoreState): Boolean {
        val encoded = json.encodeToString(state)
        return prefs(dpContext).edit().putString(KEY_STATE_JSON, encoded).commit()
    }

    private fun cleanupLegacyPhase0Alarm(dpContext: Context) {
        val legacyPrefs = dpContext.getSharedPreferences(LEGACY_PHASE0_PREFS_NAME, Context.MODE_PRIVATE)
        legacyPrefs.edit().clear().commit()
        val alarmManager = dpContext.getSystemService(AlarmManager::class.java)
        val legacyIntent = Intent(dpContext, AlarmReceiver::class.java).apply {
            action = "com.sinhluc.app.action.TRIGGER_ALARM"
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        val legacyPi = PendingIntent.getBroadcast(
            dpContext,
            LEGACY_PHASE0_REQUEST_CODE,
            legacyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager?.cancel(legacyPi)
    }

    private fun buildShowActivityPendingIntent(dpContext: Context, alarmSlotId: Int): PendingIntent {
        val showIntent = Intent(dpContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            dpContext,
            AlarmRequestCodes.showActivityRequestCode(alarmSlotId),
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildRegularBroadcastPendingIntent(
        dpContext: Context,
        taskId: String,
        alarmSlotId: Int
    ): PendingIntent {
        val intent = Intent(dpContext, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_REGULAR_ALARM
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_ALARM_SLOT_ID, alarmSlotId)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(
            dpContext,
            AlarmRequestCodes.regularTriggerRequestCode(alarmSlotId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildSnoozeBroadcastPendingIntent(
        dpContext: Context,
        taskId: String,
        alarmSlotId: Int,
        scheduledForDate: String = "",
        snoozeCount: Int = 0
    ): PendingIntent {
        val intent = Intent(dpContext, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_SNOOZE_ALARM
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_ALARM_SLOT_ID, alarmSlotId)
            putExtra(EXTRA_SCHEDULED_FOR_DATE, scheduledForDate)
            putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(
            dpContext,
            AlarmRequestCodes.snoozeTriggerRequestCode(alarmSlotId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun executeCommandsLocked(
        dpContext: Context,
        baseState: DpAlarmStoreState,
        commands: List<AlarmCommand>,
        nowMillis: Long
    ): DpAlarmStoreState {
        val alarmManager = dpContext.getSystemService(AlarmManager::class.java)
        val canExact = canScheduleExactAlarms(dpContext)
        val extraMissed = mutableListOf<DpMissedAlarmRecord>()

        for (cmd in commands) {
            when (cmd) {
                is AlarmCommand.ScheduleRegularAlarm -> {
                    if (canExact && alarmManager != null) {
                        try {
                            val showPi = buildShowActivityPendingIntent(dpContext, cmd.alarmSlotId)
                            val triggerPi = buildRegularBroadcastPendingIntent(
                                dpContext,
                                cmd.taskId,
                                cmd.alarmSlotId
                            )
                            alarmManager.setAlarmClock(
                                AlarmManager.AlarmClockInfo(cmd.triggerAtMillis, showPi),
                                triggerPi
                            )
                        } catch (_: SecurityException) {
                            // Trên API 31-32 nếu chưa cấp quyền thì giữ nguyên mốc trong DP, không crash
                        }
                    }
                }
                is AlarmCommand.CancelRegularAlarm -> {
                    val triggerPi = buildRegularBroadcastPendingIntent(
                        dpContext,
                        cmd.taskId,
                        cmd.alarmSlotId
                    )
                    alarmManager?.cancel(triggerPi)
                }
                is AlarmCommand.ScheduleSnoozeAlarm -> {
                    if (canExact && alarmManager != null) {
                        try {
                            val showPi = buildShowActivityPendingIntent(dpContext, cmd.alarmSlotId)
                            val snoozePi = buildSnoozeBroadcastPendingIntent(
                                dpContext = dpContext,
                                taskId = cmd.taskId,
                                alarmSlotId = cmd.alarmSlotId,
                                scheduledForDate = cmd.scheduledForDate,
                                snoozeCount = cmd.snoozeCount
                            )
                            alarmManager.setAlarmClock(
                                AlarmManager.AlarmClockInfo(cmd.triggerAtMillis, showPi),
                                snoozePi
                            )
                        } catch (_: SecurityException) {
                            // Giữ nguyên mốc snooze trong DP, không crash
                        }
                    }
                }
                is AlarmCommand.CancelSnoozeAlarm -> {
                    val snoozePi = buildSnoozeBroadcastPendingIntent(
                        dpContext = dpContext,
                        taskId = cmd.taskId,
                        alarmSlotId = cmd.alarmSlotId
                    )
                    alarmManager?.cancel(snoozePi)
                }
                is AlarmCommand.ShowTaskNotification -> {
                    val outcome = NotificationHelper.showTaskNotification(
                        context = dpContext,
                        cmd = cmd,
                        actionProvider = notificationActionProvider
                    )
                    if (outcome != NotificationSendOutcome.SENT) {
                        extraMissed += DpMissedAlarmRecord(
                            taskId = cmd.taskId,
                            taskTitle = cmd.title,
                            scheduledForDate = cmd.scheduledForDate,
                            triggerAtMillis = cmd.originalTriggerAtMillis,
                            detectedAtMillis = nowMillis,
                            reason = outcome.failureReasonVi ?: "Không gửi được thông báo"
                        )
                    }
                }
                is AlarmCommand.DismissTaskNotification -> {
                    NotificationHelper.dismissNotification(dpContext, cmd.alarmSlotId)
                }
            }
        }

        return if (extraMissed.isEmpty()) {
            baseState
        } else {
            val combined = (baseState.missedAlarms + extraMissed).takeLast(20)
            baseState.copy(missedAlarms = combined)
        }
    }

    internal fun applyTransitionLocked(
        dpContext: Context,
        nowMillis: Long,
        transitionBlock: (DpAlarmStoreState) -> AlarmTransitionResult
    ): DpAlarmStoreState {
        val current = loadStateLocked(dpContext)
        val result = transitionBlock(current)
        // Lưu trạng thái mới trước (commit) rồi thực thi lệnh hệ thống để chống nổ kép
        saveStateLocked(dpContext, result.newState)
        val postState = executeCommandsLocked(dpContext, result.newState, result.commands, nowMillis)
        if (postState != result.newState) {
            saveStateLocked(dpContext, postState)
        }
        return postState
    }

    @Synchronized
    fun handleRegularAlarmBroadcast(context: Context, taskId: String) {
        val dpContext = toDeviceProtectedContext(context)
        val now = System.currentTimeMillis()
        applyTransitionLocked(dpContext, now) { state ->
            MultiAlarmStateMachine.onRegularAlarmTriggered(
                state = state,
                taskId = taskId,
                nowMillis = now,
                timeZone = TimeZone.currentSystemDefault()
            )
        }
    }

    @Synchronized
    fun handleSnoozeAlarmBroadcast(context: Context, taskId: String) {
        val dpContext = toDeviceProtectedContext(context)
        val now = System.currentTimeMillis()
        applyTransitionLocked(dpContext, now) { state ->
            MultiAlarmStateMachine.onSnoozeAlarmTriggered(
                state = state,
                taskId = taskId
            )
        }
    }

    @Synchronized
    fun handleSnoozeActionBroadcast(
        context: Context,
        taskId: String,
        scheduledForDate: String
    ) {
        val dpContext = toDeviceProtectedContext(context)
        val now = System.currentTimeMillis()
        applyTransitionLocked(dpContext, now) { state ->
            MultiAlarmStateMachine.onSnoozeActionClicked(
                state = state,
                taskId = taskId,
                scheduledForDateFromAction = scheduledForDate,
                nowMillis = now
            )
        }
    }

    @Synchronized
    fun handleDoneActionBroadcast(
        context: Context,
        taskId: String,
        alarmSlotId: Int,
        scheduledForDate: String
    ) {
        val dpContext = toDeviceProtectedContext(context)
        val now = System.currentTimeMillis()
        applyTransitionLocked(dpContext, now) { state ->
            MultiAlarmStateMachine.onDoneActionClicked(
                state = state,
                taskId = taskId,
                alarmSlotIdFromAction = alarmSlotId,
                scheduledForDateFromAction = scheduledForDate,
                nowMillis = now,
                timeZone = TimeZone.currentSystemDefault()
            )
        }
    }

    @Synchronized
    fun rescheduleOrCatchUp(context: Context) {
        val dpContext = toDeviceProtectedContext(context)
        val now = System.currentTimeMillis()
        applyTransitionLocked(dpContext, now) { state ->
            MultiAlarmStateMachine.onRescheduleOrCatchUpAll(
                state = state,
                nowMillis = now,
                timeZone = TimeZone.currentSystemDefault()
            )
        }
    }

    @Synchronized
    fun syncFromRoomSnapshot(
        context: Context,
        allTasks: List<TaskEntity>,
        completedDatesByTaskId: Map<String, Set<String>>
    ) {
        val dpContext = toDeviceProtectedContext(context)
        val now = System.currentTimeMillis()
        applyTransitionLocked(dpContext, now) { state ->
            MultiAlarmStateMachine.syncFromRoom(
                state = state,
                allTasks = allTasks,
                completedDatesByTaskId = completedDatesByTaskId,
                nowMillis = now,
                timeZone = TimeZone.currentSystemDefault()
            )
        }
    }

    @Synchronized
    fun peekPendingLockedCompletions(context: Context): List<PendingLockedCompletion> {
        val dpContext = toDeviceProtectedContext(context)
        return loadStateLocked(dpContext).pendingCompletions
    }

    @Synchronized
    fun removeFlushedPendingLockedCompletions(
        context: Context,
        flushedItems: Set<PendingLockedCompletion>
    ) {
        if (flushedItems.isEmpty()) return
        val dpContext = toDeviceProtectedContext(context)
        val current = loadStateLocked(dpContext)
        val updated = MultiAlarmStateMachine.removeFlushedPendingCompletions(current, flushedItems)
        if (updated != current) {
            saveStateLocked(dpContext, updated)
        }
    }

    @Synchronized
    fun getMissedAlarms(context: Context): List<DpMissedAlarmRecord> {
        val dpContext = toDeviceProtectedContext(context)
        return loadStateLocked(dpContext).missedAlarms
    }

    @Synchronized
    fun clearMissedAlarms(context: Context) {
        val dpContext = toDeviceProtectedContext(context)
        val state = loadStateLocked(dpContext)
        if (state.missedAlarms.isNotEmpty()) {
            saveStateLocked(dpContext, state.copy(missedAlarms = emptyList()))
        }
    }

    @Synchronized
    fun readSnapshot(context: Context): DpAlarmStoreState {
        return loadStateLocked(toDeviceProtectedContext(context))
    }
}
