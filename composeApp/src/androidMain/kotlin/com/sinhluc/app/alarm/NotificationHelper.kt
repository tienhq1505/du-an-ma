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
 * Hiển thị thông báo báo thức của Giai đoạn 0.
 * An toàn trong Direct Boot: tuyệt đối không truy cập bộ nhớ cần mở khóa (Credential-Encrypted).
 */
object NotificationHelper {

    const val CHANNEL_ID = "sinhluc_alarm_high_v1"
    const val ALARM_NOTIFICATION_ID = 1001
    private const val CONTENT_INTENT_REQUEST_CODE = 1003

    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss (dd/MM)")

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

    fun showAlarmNotification(
        context: Context,
        scheduledTriggerAtMillis: Long,
        isCatchUp: Boolean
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

        val scheduledTimeText = formatTimeHhMmSs(scheduledTriggerAtMillis)
        val nowTimeText = formatTimeHhMmSs(System.currentTimeMillis())

        val title = if (isCatchUp) {
            "Sinh Lực: Báo bù nhắc việc ($scheduledTimeText)"
        } else {
            "Sinh Lực: Đến giờ nhắc ($scheduledTimeText)"
        }

        val body = if (isCatchUp) {
            "Mốc hẹn lúc $scheduledTimeText đã qua (báo bù 1 lần lúc $nowTimeText)."
        } else {
            "Đã đến mốc hẹn lúc $scheduledTimeText."
        }

        val openAppIntent = Intent(dpContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            dpContext,
            CONTENT_INTENT_REQUEST_CODE,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(dpContext, CHANNEL_ID)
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
            .build()

        return try {
            manager.notify(ALARM_NOTIFICATION_ID, notification)
            NotificationSendOutcome.SENT
        } catch (_: Throwable) {
            NotificationSendOutcome.FAILED_EXCEPTION
        }
    }
}
