package com.sinhluc.app.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Nhận sự kiện khởi động máy (kể cả LOCKED_BOOT_COMPLETED Direct Boot), đổi giờ/múi giờ,
 * cập nhật gói ứng dụng và thay đổi quyền SCHEDULE_EXACT_ALARM:
 * - Đặt lại đủ tất cả báo thức còn chờ hoặc báo bù đúng 1 lần cho từng việc từ DP Storage.
 * - Khi máy đã mở khóa (ví dụ BOOT_COMPLETED / MY_PACKAGE_REPLACED), tự xả hàng đợi Direct Boot về Room.
 */
class RescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) {
            return
        }

        // 1. Luôn khôi phục ngay lập tức toàn bộ lịch / báo bù từ Device-Protected Storage
        AlarmCoordinator.rescheduleOrCatchUp(context)

        // 2. Nếu người dùng đã mở khóa máy, xả hàng đợi Direct Boot và đồng bộ với Room
        if (AlarmSyncManager.isUserUnlocked(context)) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    AlarmSyncManager.flushAndSyncAllIfUnlocked(context)
                } finally {
                    pendingResult.finish()
                }
            }
        }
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
