package com.sinhluc.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import com.sinhluc.app.MainActivity

/**
 * Điều phối lưu trữ mốc báo thức trong device-protected storage ("sinhluc_alarm_dp"),
 * đặt lịch bằng AlarmManager.setAlarmClock và chống nổ thông báo hai lần.
 *
 * Tất cả các hàm truy cập đều an toàn trong Direct Boot (trước khi mở khóa màn hình lần đầu).
 */
object AlarmCoordinator {

    const val PREFS_NAME = "sinhluc_alarm_dp"
    const val KEY_TRIGGER_AT_MILLIS = "trigger_at_millis"
    const val KEY_MISSED_TRIGGER_AT_MILLIS = "missed_trigger_at_millis"
    const val KEY_MISSED_DETECTED_AT_MILLIS = "missed_detected_at_millis"
    const val KEY_MISSED_REASON = "missed_reason"

    const val ALARM_BROADCAST_REQUEST_CODE = 1001
    const val SHOW_ACTIVITY_REQUEST_CODE = 1002
    const val ACTION_TRIGGER_ALARM = "com.sinhluc.app.action.TRIGGER_ALARM"

    data class StoredMissedAlarm(
        val triggerAtMillis: Long,
        val detectedAtMillis: Long,
        val reason: String
    )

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

    private fun buildShowActivityPendingIntent(dpContext: Context): PendingIntent {
        val showIntent = Intent(dpContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            dpContext,
            SHOW_ACTIVITY_REQUEST_CODE,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildTriggerBroadcastPendingIntent(dpContext: Context): PendingIntent {
        val broadcastIntent = Intent(dpContext, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_ALARM
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(
            dpContext,
            ALARM_BROADCAST_REQUEST_CODE,
            broadcastIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setAlarmClockInternal(dpContext: Context, triggerAtMillis: Long) {
        val alarmManager = dpContext.getSystemService(AlarmManager::class.java)
            ?: throw IllegalStateException("Không lấy được AlarmManager")
        val showIntent = buildShowActivityPendingIntent(dpContext)
        val triggerIntent = buildTriggerBroadcastPendingIntent(dpContext)
        val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
        alarmManager.setAlarmClock(alarmClockInfo, triggerIntent)
    }

    @Synchronized
    fun getStoredTriggerAtMillis(context: Context): Long? {
        val dpContext = toDeviceProtectedContext(context)
        val p = prefs(dpContext)
        if (!p.contains(KEY_TRIGGER_AT_MILLIS)) {
            return null
        }
        val value = p.getLong(KEY_TRIGGER_AT_MILLIS, -1L)
        return if (value > 0L) value else null
    }

    /**
     * Đặt mốc báo thức mới từ giao diện người dùng.
     * Lưu đồng bộ bằng commit() trong device-protected storage trước khi gọi setAlarmClock.
     */
    @Synchronized
    fun scheduleAlarm(context: Context, triggerAtMillis: Long): Boolean {
        val dpContext = toDeviceProtectedContext(context)
        if (!canScheduleExactAlarms(dpContext)) {
            return false
        }
        val p = prefs(dpContext)
        val saved = p.edit().putLong(KEY_TRIGGER_AT_MILLIS, triggerAtMillis).commit()
        if (!saved) {
            return false
        }
        return try {
            setAlarmClockInternal(dpContext, triggerAtMillis)
            true
        } catch (_: SecurityException) {
            p.edit().remove(KEY_TRIGGER_AT_MILLIS).commit()
            false
        }
    }

    /**
     * Hủy báo thức đang chờ và xóa mốc khỏi device-protected storage (commit).
     */
    @Synchronized
    fun cancelAlarm(context: Context) {
        val dpContext = toDeviceProtectedContext(context)
        prefs(dpContext).edit().remove(KEY_TRIGGER_AT_MILLIS).commit()
        val alarmManager = dpContext.getSystemService(AlarmManager::class.java)
        val triggerIntent = buildTriggerBroadcastPendingIntent(dpContext)
        alarmManager?.cancel(triggerIntent)
    }

    @Synchronized
    fun getStoredMissedAlarm(context: Context): StoredMissedAlarm? {
        val dpContext = toDeviceProtectedContext(context)
        val p = prefs(dpContext)
        if (!p.contains(KEY_MISSED_TRIGGER_AT_MILLIS)) {
            return null
        }
        val triggerAt = p.getLong(KEY_MISSED_TRIGGER_AT_MILLIS, -1L)
        if (triggerAt <= 0L) {
            return null
        }
        val detectedAt = p.getLong(KEY_MISSED_DETECTED_AT_MILLIS, triggerAt)
        val reason = p.getString(KEY_MISSED_REASON, null) ?: "Không gửi được thông báo"
        return StoredMissedAlarm(
            triggerAtMillis = triggerAt,
            detectedAtMillis = detectedAt,
            reason = reason
        )
    }

    @Synchronized
    fun clearStoredMissedAlarm(context: Context) {
        val dpContext = toDeviceProtectedContext(context)
        prefs(dpContext).edit()
            .remove(KEY_MISSED_TRIGGER_AT_MILLIS)
            .remove(KEY_MISSED_DETECTED_AT_MILLIS)
            .remove(KEY_MISSED_REASON)
            .commit()
    }

    /**
     * Hàm đồng bộ DÙNG CHUNG cho cả AlarmReceiver và RescheduleReceiver:
     * đọc và xóa mốc bằng commit(), chỉ phát thông báo (cùng ALARM_NOTIFICATION_ID)
     * nếu mốc còn tồn tại trong sinhluc_alarm_dp.
     * Nếu không gửi được thông báo (thiếu quyền hoặc kênh bị tắt), lưu "lần nhắc bị lỡ"
     * vào device-protected storage để cảnh báo trên màn hình.
     */
    @Synchronized
    fun consumeAndNotifyIfPresent(context: Context, isCatchUp: Boolean): Boolean {
        val dpContext = toDeviceProtectedContext(context)
        val p = prefs(dpContext)
        if (!p.contains(KEY_TRIGGER_AT_MILLIS)) {
            return false
        }
        val triggerAtMillis = p.getLong(KEY_TRIGGER_AT_MILLIS, -1L)
        val removed = p.edit().remove(KEY_TRIGGER_AT_MILLIS).commit()
        if (!removed || triggerAtMillis <= 0L) {
            return false
        }

        // Hủy PendingIntent còn sót trong AlarmManager (nếu hàm được gọi từ nhánh báo bù)
        val alarmManager = dpContext.getSystemService(AlarmManager::class.java)
        alarmManager?.cancel(buildTriggerBroadcastPendingIntent(dpContext))

        val outcome = NotificationHelper.showAlarmNotification(
            context = dpContext,
            scheduledTriggerAtMillis = triggerAtMillis,
            isCatchUp = isCatchUp
        )
        if (outcome != NotificationSendOutcome.SENT) {
            p.edit()
                .putLong(KEY_MISSED_TRIGGER_AT_MILLIS, triggerAtMillis)
                .putLong(KEY_MISSED_DETECTED_AT_MILLIS, System.currentTimeMillis())
                .putString(
                    KEY_MISSED_REASON,
                    outcome.failureReasonVi ?: "Không gửi được thông báo"
                )
                .commit()
        }
        return true
    }

    /**
     * Xử lý đặt lại lịch hoặc báo bù khi khởi động máy, đổi giờ/múi giờ, cập nhật app
     * hoặc thay đổi quyền báo thức chính xác.
     */
    @Synchronized
    fun rescheduleOrCatchUp(context: Context) {
        val dpContext = toDeviceProtectedContext(context)
        val p = prefs(dpContext)
        if (!p.contains(KEY_TRIGGER_AT_MILLIS)) {
            return
        }
        val triggerAtMillis = p.getLong(KEY_TRIGGER_AT_MILLIS, -1L)
        if (triggerAtMillis <= 0L) {
            p.edit().remove(KEY_TRIGGER_AT_MILLIS).commit()
            return
        }

        val now = System.currentTimeMillis()
        if (triggerAtMillis <= now) {
            // Mốc đã qua: báo bù đúng 1 lần qua hàm đồng bộ dùng chung
            consumeAndNotifyIfPresent(dpContext, isCatchUp = true)
        } else {
            // Mốc còn ở tương lai: đặt lại bằng setAlarmClock.
            // Trên API 31-32 nếu canScheduleExactAlarms() == false thì giữ nguyên mốc giờ, không crash.
            if (!canScheduleExactAlarms(dpContext)) {
                return
            }
            try {
                setAlarmClockInternal(dpContext, triggerAtMillis)
            } catch (_: SecurityException) {
                // Giữ nguyên mốc giờ trong sinhluc_alarm_dp, không crash
            }
        }
    }
}
