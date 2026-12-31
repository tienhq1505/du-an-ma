package com.sinhluc.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Nhận broadcast tường minh từ AlarmManager.setAlarmClock cho từng đầu việc.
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
                snoozeHandler?.invoke(context, taskId)
            }
        }
    }

    companion object {
        @Volatile
        var snoozeHandler: ((Context, String) -> Unit)? = null
    }
}
