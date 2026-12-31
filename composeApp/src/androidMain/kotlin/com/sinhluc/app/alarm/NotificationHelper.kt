package com.sinhluc.app.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sinhluc.app.MainActivity
import com.sinhluc.app.R
import com.sinhluc.app.data.alarm.AlarmCommand
import com.sinhluc.app.data.alarm.AlarmRequestCodes
import com.sinhluc.app.data.alarm.MultiAlarmStateMachine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class NotificationSendOutcome(val failureReasonVi: String?) {
    SENT(null),
    MISSING_PERMISSION("Thiếu quyền thông báo (POST_NOTIFICATIONS)"),
    APP_NOTIFICATIONS_DISABLED("Thông báo của ứng dụng đang bị tắt trong Cài đặt"),
    CHANNEL_DISABLED("Kênh thông báo 'Nhắc việc Sinh Lực' đang bị tắt"),
    FAILED_EXCEPTION("Hệ thống không cho phép gửi thông báo")
}

/**
 * Hiển thị thông báo nhắc việc đa đầu việc của Giai đoạn 1.
 * An toàn tuyệt đối trong Direct Boot: không truy cập bộ nhớ cần mở khóa (Credential-Encrypted).
 */
object NotificationHelper {

    const val CHANNEL_ID = "sinhluc_alarm_high_v1"

    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm (dd/MM)")

    private fun toDeviceProtectedContext(context: Context): Context {
        return if (context.isDeviceProtectedStorage) {
            context
        } else {
            context.createDeviceProtectedStorageContext()
        }
    }

    fun ensureChannel(context: Context) {
        val dpContext = toDeviceProtectedContext(context)
        val manager = dpContext.getSystemService(NotificationManager::class.java) ?: return

        val soundUri = Settings.System.DEFAULT_NOTIFICATION_URI
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Nhắc việc Sinh Lực",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Thông báo nhắc đúng giờ của Sinh Lực (hiển thị cả trên màn hình khóa)"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(soundUri, audioAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 500L, 250L, 500L)
            enableLights(true)
        }

        manager.createNotificationChannel(channel)
    }

    fun isChannelEnabled(context: Context): Boolean {
        val dpContext = toDeviceProtectedContext(context)
        ensureChannel(dpContext)
        val manager = dpContext.getSystemService(NotificationManager::class.java) ?: return false
        val channel = manager.getNotificationChannel(CHANNEL_ID) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
            return false
        }
        val groupId = channel.group
        if (groupId != null) {
            val group = manager.getNotificationChannelGroup(groupId)
            if (group != null && group.isBlocked) {
                return false
            }
        }
        return true
    }

    fun formatTimeHhMmSs(epochMillis: Long): String {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(timeFormatter)
    }

    fun formatTimeWithDate(epochMillis: Long): String {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(dateTimeFormatter)
    }

    fun dismissNotification(context: Context, alarmSlotId: Int) {
        val dpContext = toDeviceProtectedContext(context)
        val manager = dpContext.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(AlarmRequestCodes.notificationId(alarmSlotId))
    }

    fun showTaskNotification(
        context: Context,
        cmd: AlarmCommand.ShowTaskNotification,
        actionProvider: ((Context, AlarmCommand.ShowTaskNotification) -> List<NotificationCompat.Action>)? = null
    ): NotificationSendOutcome {
        val dpContext = toDeviceProtectedContext(context)
        ensureChannel(dpContext)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                dpContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                return NotificationSendOutcome.MISSING_PERMISSION
            }
        }

        val manager = dpContext.getSystemService(NotificationManager::class.java)
            ?: return NotificationSendOutcome.FAILED_EXCEPTION

        if (!manager.areNotificationsEnabled()) {
            return NotificationSendOutcome.APP_NOTIFICATIONS_DISABLED
        }

        if (!isChannelEnabled(dpContext)) {
            return NotificationSendOutcome.CHANNEL_DISABLED
        }

        val hhMm = "%02d:%02d".format(cmd.reminderHour, cmd.reminderMinute)
        val title = if (cmd.isCatchUp) {
            "Báo bù: ${cmd.title}"
        } else {
            cmd.title
        }

        val body = buildString {
            if (cmd.isCatchUp) {
                append("Mốc $hhMm (${cmd.scheduledForDate}) đã qua — báo bù 1 lần.")
            } else if (cmd.snoozeCount > 0) {
                append("Nhắc lại lần ${cmd.snoozeCount}/2 cho mốc $hhMm (${cmd.scheduledForDate}).")
            } else {
                append("Đến giờ thực hiện việc ($hhMm • ${cmd.scheduledForDate}).")
            }
        }

        val openAppIntent = Intent(dpContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            dpContext,
            AlarmRequestCodes.showActivityRequestCode(cmd.alarmSlotId),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(dpContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(Settings.System.DEFAULT_NOTIFICATION_URI)
            .setVibrate(longArrayOf(0L, 500L, 250L, 500L))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        val actions = actionProvider?.invoke(dpContext, cmd)
            ?: buildDefaultActions(dpContext, cmd)
        actions.forEach { action ->
            builder.addAction(action)
        }

        return try {
            manager.notify(AlarmRequestCodes.notificationId(cmd.alarmSlotId), builder.build())
            NotificationSendOutcome.SENT
        } catch (_: Throwable) {
            NotificationSendOutcome.FAILED_EXCEPTION
        }
    }

    /**
     * Xây dựng trực tiếp nút "Xong" và "Hoãn 15 phút" (tối đa 2 lần) bằng Broadcast PendingIntent.
     * Hoạt động ngay cả khi tiến trình vừa khởi động lạnh trong chế độ Direct Boot (chưa mở khóa).
     */
    private fun buildDefaultActions(
        dpContext: Context,
        cmd: AlarmCommand.ShowTaskNotification
    ): List<NotificationCompat.Action> {
        val list = mutableListOf<NotificationCompat.Action>()

        val doneIntent = Intent(dpContext, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_NOTIFICATION_DONE
            putExtra(AlarmCoordinator.EXTRA_TASK_ID, cmd.taskId)
            putExtra(AlarmCoordinator.EXTRA_ALARM_SLOT_ID, cmd.alarmSlotId)
            putExtra(AlarmCoordinator.EXTRA_SCHEDULED_FOR_DATE, cmd.scheduledForDate)
            putExtra(AlarmCoordinator.EXTRA_SNOOZE_COUNT, cmd.snoozeCount)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        val donePi = PendingIntent.getBroadcast(
            dpContext,
            AlarmRequestCodes.doneActionRequestCode(cmd.alarmSlotId),
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        list += NotificationCompat.Action.Builder(0, "Xong", donePi).build()

        if (MultiAlarmStateMachine.canSnooze(cmd.snoozeCount)) {
            val snoozeIntent = Intent(dpContext, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_NOTIFICATION_SNOOZE
                putExtra(AlarmCoordinator.EXTRA_TASK_ID, cmd.taskId)
                putExtra(AlarmCoordinator.EXTRA_ALARM_SLOT_ID, cmd.alarmSlotId)
                putExtra(AlarmCoordinator.EXTRA_SCHEDULED_FOR_DATE, cmd.scheduledForDate)
                putExtra(AlarmCoordinator.EXTRA_SNOOZE_COUNT, cmd.snoozeCount)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            }
            val snoozePi = PendingIntent.getBroadcast(
                dpContext,
                AlarmRequestCodes.snoozeActionRequestCode(cmd.alarmSlotId),
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            list += NotificationCompat.Action.Builder(0, "Hoãn 15 phút", snoozePi).build()
        }

        return list
    }
}
