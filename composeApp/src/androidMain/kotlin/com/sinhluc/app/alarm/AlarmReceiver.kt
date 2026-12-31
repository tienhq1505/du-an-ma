package com.sinhluc.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Nhận broadcast tường minh khi AlarmManager.setAlarmClock kích hoạt.
 * directBootAware="true" — không truy cập bộ nhớ cần mở khóa.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AlarmCoordinator.consumeAndNotifyIfPresent(
            context = context,
            isCatchUp = false
        )
    }
}
