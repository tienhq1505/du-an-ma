package com.sinhluc.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sinhluc.app.alarm.AlarmCoordinator
import com.sinhluc.app.alarm.NotificationHelper
import com.sinhluc.app.model.MissedAlarmInfo
import com.sinhluc.app.model.OemAutostartGuide
import com.sinhluc.app.model.Phase0PlatformController
import com.sinhluc.app.model.ScheduleResult
import com.sinhluc.app.model.SystemPermissionState
import com.sinhluc.app.system.OemDeviceHelper
import com.sinhluc.app.ui.Phase0Screen

class MainActivity : ComponentActivity(), Phase0PlatformController {

    private var refreshTick by mutableIntStateOf(0)
    private var askedNotificationPermissionInSession = false

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            refreshTick++
            if (!isGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val canShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                )
                if (!canShowRationale && askedNotificationPermissionInSession) {
                    openNotificationSettings()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Khởi tạo sẵn kênh thông báo IMPORTANCE_HIGH để người dùng kiểm tra ngay được trong Cài đặt
        NotificationHelper.ensureChannel(this)

        // Xin quyền POST_NOTIFICATIONS lúc chạy trên API 33+ nếu chưa được cấp
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            Phase0Screen(
                controller = this,
                externalRefreshKey = refreshTick
            )
        }
    }

    override fun onResume() {
        // Đặt lại báo thức còn chờ hoặc báo bù trước, rồi mới làm mới màn hình
        AlarmCoordinator.rescheduleOrCatchUp(this)
        super.onResume()
        refreshTick++
    }

    override fun readState(): SystemPermissionState {
        val sdk = Build.VERSION.SDK_INT
        val notificationsEnabledInSystem = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val runtimePostNotificationGranted = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val channelEnabled = NotificationHelper.isChannelEnabled(this)
        val notificationGranted =
            runtimePostNotificationGranted && notificationsEnabledInSystem && channelEnabled

        val exactAlarmGranted = AlarmCoordinator.canScheduleExactAlarms(this)

        val powerManager = getSystemService(PowerManager::class.java)
        val batteryIgnored = powerManager?.isIgnoringBatteryOptimizations(packageName) == true

        val storedMillis = AlarmCoordinator.getStoredTriggerAtMillis(this)
        val formattedTime = storedMillis?.let { NotificationHelper.formatTimeHhMmSs(it) }

        val missedAlarm = AlarmCoordinator.getStoredMissedAlarm(this)?.let { stored ->
            MissedAlarmInfo(
                scheduledTimeFormatted = NotificationHelper.formatTimeWithDate(stored.triggerAtMillis),
                detectedTimeFormatted = NotificationHelper.formatTimeWithDate(stored.detectedAtMillis),
                reason = stored.reason
            )
        }

        return SystemPermissionState(
            deviceSummary = OemDeviceHelper.buildDeviceSummary(),
            detectedProfile = OemDeviceHelper.detectOemProfile(),
            sdkInt = sdk,
            notificationGranted = notificationGranted,
            notificationChannelEnabled = channelEnabled,
            requiresRuntimeNotificationPermission = sdk >= Build.VERSION_CODES.TIRAMISU && !runtimePostNotificationGranted,
            exactAlarmGranted = exactAlarmGranted,
            isApi31Or32 = sdk in Build.VERSION_CODES.S..Build.VERSION_CODES.S_V2,
            batteryOptimizationIgnored = batteryIgnored,
            scheduledTriggerAtMillis = storedMillis,
            scheduledTimeFormatted = formattedTime,
            missedAlarm = missedAlarm
        )
    }

    override fun scheduleAfterMinutes(minutes: Int): ScheduleResult {
        if (minutes <= 0 || minutes > 10_080) {
            return ScheduleResult.InvalidInput("Số phút phải nằm trong khoảng từ 1 đến 10080.")
        }
        if (!AlarmCoordinator.canScheduleExactAlarms(this)) {
            return ScheduleResult.MissingExactAlarmPermission
        }
        val triggerAtMillis = System.currentTimeMillis() + minutes * 60_000L
        val scheduled = AlarmCoordinator.scheduleAlarm(this, triggerAtMillis)
        return if (scheduled) {
            val formatted = NotificationHelper.formatTimeHhMmSs(triggerAtMillis)
            ScheduleResult.Scheduled(
                formattedTime = formatted,
                triggerAtMillis = triggerAtMillis
            )
        } else {
            if (!AlarmCoordinator.canScheduleExactAlarms(this)) {
                ScheduleResult.MissingExactAlarmPermission
            } else {
                ScheduleResult.Failed("Không thể đặt báo thức. Vui lòng kiểm tra quyền hệ thống.")
            }
        }
    }

    override fun cancelScheduledAlarm() {
        AlarmCoordinator.cancelAlarm(this)
    }

    override fun clearMissedAlarm() {
        AlarmCoordinator.clearStoredMissedAlarm(this)
    }

    override fun requestNotificationPermissionOrOpenSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                askedNotificationPermissionInSession = true
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        openNotificationSettings()
    }

    override fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        startActivitySafely(intent)
    }

    override fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val exactIntent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            if (tryStartActivity(exactIntent)) return

            val exactFallback = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            if (tryStartActivity(exactFallback)) return
        }
        openAppDetailsSettings()
    }

    @SuppressLint("BatteryLife")
    override fun requestIgnoreBatteryOptimizations() {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        if (tryStartActivity(directIntent)) return
        openBatteryOptimizationListSettings()
    }

    override fun openBatteryOptimizationListSettings() {
        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (tryStartActivity(listIntent)) return
        openAppDetailsSettings()
    }

    override fun openAutostartOrAppSettings() {
        OemDeviceHelper.openAutostartOrAppDetails(this)
    }

    override fun getAllGuides(): List<OemAutostartGuide> {
        return OemDeviceHelper.getAllGuides()
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        tryStartActivity(intent)
    }

    private fun startActivitySafely(intent: Intent) {
        if (!tryStartActivity(intent)) {
            openAppDetailsSettings()
        }
    }

    private fun tryStartActivity(intent: Intent): Boolean {
        return try {
            startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
