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
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import com.sinhluc.app.alarm.AlarmSyncManager
import com.sinhluc.app.ui.MainViewModel
import com.sinhluc.app.ui.SinhLucApp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sinhluc.app.alarm.AlarmCoordinator
import com.sinhluc.app.alarm.NotificationHelper
import com.sinhluc.app.model.MissedAlarmInfo
import com.sinhluc.app.model.OemAutostartGuide
import com.sinhluc.app.model.Phase0PlatformController
import com.sinhluc.app.model.SystemPermissionState
import com.sinhluc.app.system.OemDeviceHelper

class MainActivity : ComponentActivity(), Phase0PlatformController {

    private var refreshTick by mutableIntStateOf(0)
    private var askedNotificationPermissionInSession = false

    private var pendingExportContent: String? = null
    private var pendingExportCallback: ((Result<String>) -> Unit)? = null
    private var pendingImportCallback: ((Result<String>) -> Unit)? = null

    private val createJsonDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val content = pendingExportContent
            val callback = pendingExportCallback
            pendingExportContent = null
            pendingExportCallback = null

            if (callback == null) return@registerForActivityResult
            if (uri == null || content == null) {
                callback(Result.failure(IOException("CANCELED")))
                return@registerForActivityResult
            }

            lifecycleScope.launch {
                val writeResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val out = contentResolver.openOutputStream(uri, "wt")
                            ?: contentResolver.openOutputStream(uri)
                            ?: throw IOException("Không mở được luồng ghi file đã chọn.")
                        out.use { stream ->
                            stream.write(content.toByteArray(Charsets.UTF_8))
                            stream.flush()
                        }
                        uri.lastPathSegment ?: uri.toString()
                    }
                }
                callback(writeResult)
            }
        }

    private val openJsonDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val callback = pendingImportCallback
            pendingImportCallback = null

            if (callback == null) return@registerForActivityResult
            if (uri == null) {
                callback(Result.failure(IOException("CANCELED")))
                return@registerForActivityResult
            }

            lifecycleScope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val input = contentResolver.openInputStream(uri)
                            ?: throw IOException("Không mở được file đã chọn.")
                        input.use { stream ->
                            val maxBytes = 10 * 1024 * 1024
                            val bytes = stream.readBytes()
                            if (bytes.size > maxBytes) {
                                throw IOException("File quá lớn (> 10 MB), không phải file JSON sao lưu.")
                            }
                            bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                        }
                    }
                }
                callback(readResult)
            }
        }

    private val viewModel: MainViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appCtx = applicationContext
                val repo = AlarmSyncManager.buildRepository(appCtx)
                return MainViewModel(repo) {
                    withContext(Dispatchers.IO) { AlarmSyncManager.flushAndSyncAllIfUnlocked(appCtx) }
                } as T
            }
        }
    }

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
            SinhLucApp(
                viewModel = viewModel,
                controller = this,
                refreshKey = refreshTick
            )
        }
    }

    override fun onResume() {
        // Đặt lại báo thức còn chờ hoặc báo bù trước, rồi mới làm mới màn hình
        AlarmCoordinator.rescheduleOrCatchUp(this)
        super.onResume()
        refreshTick++
        // Xả hàng đợi Direct Boot vào Room, đồng bộ báo thức rồi làm mới màn hình
        viewModel.refreshAfterSync()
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

        val missedAlarm = AlarmCoordinator.getMissedAlarms(this).lastOrNull()?.let { stored ->
            MissedAlarmInfo(
                scheduledTimeFormatted = "${stored.taskTitle} • ${NotificationHelper.formatTimeWithDate(stored.triggerAtMillis)}",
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
            missedAlarm = missedAlarm
        )
    }

    override fun clearMissedAlarm() {
        AlarmCoordinator.clearMissedAlarms(this)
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

    override fun saveJsonToUserFile(
        suggestedFileName: String,
        jsonContent: String,
        onFinished: (Result<String>) -> Unit
    ) {
        pendingExportContent = jsonContent
        pendingExportCallback = onFinished
        try {
            createJsonDocumentLauncher.launch(suggestedFileName)
        } catch (t: Throwable) {
            pendingExportContent = null
            pendingExportCallback = null
            onFinished(Result.failure(t))
        }
    }

    override fun pickJsonFromUserFile(onLoaded: (Result<String>) -> Unit) {
        pendingImportCallback = onLoaded
        try {
            openJsonDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        } catch (t: Throwable) {
            pendingImportCallback = null
            onLoaded(Result.failure(t))
        }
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
