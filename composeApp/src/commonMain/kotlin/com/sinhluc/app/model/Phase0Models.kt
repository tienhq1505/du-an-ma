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
    val missedAlarm: MissedAlarmInfo?
)

interface Phase0PlatformController {
    fun readState(): SystemPermissionState
    fun clearMissedAlarm()
    fun requestNotificationPermissionOrOpenSettings()
    fun openNotificationSettings()
    fun openExactAlarmSettings()
    fun requestIgnoreBatteryOptimizations()
    fun openBatteryOptimizationListSettings()
    fun openAutostartOrAppSettings()
    fun getAllGuides(): List<OemAutostartGuide>
    fun saveJsonToUserFile(
        suggestedFileName: String,
        jsonContent: String,
        onFinished: (Result<String>) -> Unit
    )
    fun pickJsonFromUserFile(
        onLoaded: (Result<String>) -> Unit
    )
}
