package com.sinhluc.app.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Nhận các sự kiện khởi động máy (kể cả Direct Boot), đổi giờ/múi giờ, cập nhật gói ứng dụng,
 * và thay đổi trạng thái quyền SCHEDULE_EXACT_ALARM để đặt lại lịch hoặc báo bù đúng 1 lần.
 * directBootAware="true" — không truy cập bộ nhớ cần mở khóa.
 */
class RescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) {
            return
        }
        AlarmCoordinator.rescheduleOrCatchUp(context)
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_TIME_CHANGED, // "android.intent.action.TIME_SET"
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
    }
}
