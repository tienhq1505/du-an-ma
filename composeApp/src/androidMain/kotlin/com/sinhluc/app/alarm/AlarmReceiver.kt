package com.sinhluc.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Nhận broadcast tường minh từ AlarmManager.setAlarmClock cho cả lịch nhắc định kỳ
 * (regularTriggerRequestCode) lẫn lịch hoãn 15 phút riêng biệt (snoozeTriggerRequestCode).
 * directBootAware="true" — không truy cập bộ nhớ cần mở khóa.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val taskId = intent.getStringExtra(AlarmCoordinator.EXTRA_TASK_ID) ?: return

        when (action) {
            AlarmCoordinator.ACTION_TRIGGER_REGULAR_ALARM -> {
                AlarmCoordinator.handleRegularAlarmBroadcast(context, taskId)
            }
            AlarmCoordinator.ACTION_TRIGGER_SNOOZE_ALARM -> {
                AlarmCoordinator.handleSnoozeAlarmBroadcast(context, taskId)
            }
        }
    }
}
