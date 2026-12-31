package com.sinhluc.app.model

enum class OemProfile(val label: String) {
    XIAOMI_HYPEROS("Xiaomi / POCO (HyperOS)"),
    XIAOMI_MIUI("Xiaomi / Redmi / POCO (MIUI)"),
    SAMSUNG_ONEUI("Samsung (One UI)"),
    OPPO_COLOROS("OPPO / Realme / OnePlus"),
    VIVO_FUNTOUCH("Vivo / iQOO"),
    HUAWEI_HONOR("Huawei / Honor"),
    ASUS_ZENUI("Asus / ROG"),
    STOCK_ANDROID("Pixel / Android thuần")
}

data class OemAutostartGuide(
    val profile: OemProfile,
    val title: String,
    val steps: List<String>,
    val note: String
)

data class MissedAlarmInfo(
    val scheduledTimeFormatted: String,
    val detectedTimeFormatted: String,
    val reason: String
)

data class SystemPermissionState(
    val deviceSummary: String,
    val detectedProfile: OemProfile,
    val sdkInt: Int,
    val notificationGranted: Boolean,
    val notificationChannelEnabled: Boolean,
    val requiresRuntimeNotificationPermission: Boolean,
    val exactAlarmGranted: Boolean,
    val isApi31Or32: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val scheduledTriggerAtMillis: Long?,
    val scheduledTimeFormatted: String?,
    val missedAlarm: MissedAlarmInfo?
)

sealed interface ScheduleResult {
    data class Scheduled(val formattedTime: String, val triggerAtMillis: Long) : ScheduleResult
    data object MissingExactAlarmPermission : ScheduleResult
    data class InvalidInput(val message: String) : ScheduleResult
    data class Failed(val message: String) : ScheduleResult
}

interface Phase0PlatformController {
    fun readState(): SystemPermissionState
    fun scheduleAfterMinutes(minutes: Int): ScheduleResult
    fun cancelScheduledAlarm()
    fun clearMissedAlarm()
    fun requestNotificationPermissionOrOpenSettings()
    fun openNotificationSettings()
    fun openExactAlarmSettings()
    fun requestIgnoreBatteryOptimizations()
    fun openBatteryOptimizationListSettings()
    fun openAutostartOrAppSettings()
    fun getAllGuides(): List<OemAutostartGuide>
}
