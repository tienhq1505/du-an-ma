package com.sinhluc.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Xử lý nút "Xong" và "Hoãn 15 phút" trực tiếp từ thanh thông báo (kể cả trên màn hình khóa Direct Boot).
 * directBootAware="true" — chỉ chạm tới Room khi UserManager.isUserUnlocked == true.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val taskId = intent.getStringExtra(AlarmCoordinator.EXTRA_TASK_ID) ?: return
        val alarmSlotId = intent.getIntExtra(AlarmCoordinator.EXTRA_ALARM_SLOT_ID, -1)
        val scheduledForDate = intent.getStringExtra(AlarmCoordinator.EXTRA_SCHEDULED_FOR_DATE).orEmpty()

        when (action) {
            ACTION_NOTIFICATION_DONE -> {
                AlarmCoordinator.handleDoneActionBroadcast(
                    context = context,
                    taskId = taskId,
                    alarmSlotId = alarmSlotId,
                    scheduledForDate = scheduledForDate
                )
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
            ACTION_NOTIFICATION_SNOOZE -> {
                AlarmCoordinator.handleSnoozeActionBroadcast(
                    context = context,
                    taskId = taskId,
                    scheduledForDate = scheduledForDate
                )
            }
        }
    }

    companion object {
        const val ACTION_NOTIFICATION_DONE = "com.sinhluc.app.action.NOTIFICATION_DONE"
        const val ACTION_NOTIFICATION_SNOOZE = "com.sinhluc.app.action.NOTIFICATION_SNOOZE"
    }
}
