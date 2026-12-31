package com.sinhluc.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sinhluc.app.model.OemProfile
import com.sinhluc.app.model.Phase0PlatformController
import com.sinhluc.app.model.SystemPermissionState

@Composable
fun SystemStatusScreen(
    state: SystemPermissionState,
    controller: Phase0PlatformController
) {
    val guides = remember { controller.getAllGuides() }
    var selected by remember(state.detectedProfile) { mutableStateOf<OemProfile?>(null) }
    val active = selected ?: state.detectedProfile
    val guide = guides.firstOrNull { it.profile == active } ?: guides.first()

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Hệ thống & quyền", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(state.deviceSummary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PermissionRow(
                    title = "1. Quyền thông báo",
                    isOk = state.notificationGranted,
                    okText = "Đã bật thông báo và kênh nhắc việc",
                    warnText = if (!state.notificationChannelEnabled && !state.requiresRuntimeNotificationPermission) {
                        "Kênh thông báo 'Nhắc việc Sinh Lực' đang bị tắt"
                    } else {
                        "Chưa cấp quyền / Đang tắt thông báo"
                    },
                    actionLabel = if (state.requiresRuntimeNotificationPermission) "Xin quyền" else "Mở cài đặt",
                    onAction = {
                        if (state.requiresRuntimeNotificationPermission) {
                            controller.requestNotificationPermissionOrOpenSettings()
                        } else {
                            controller.openNotificationSettings()
                        }
                    }
                )
                HorizontalDivider()
                PermissionRow(
                    title = "2. Quyền báo thức chính xác",
                    isOk = state.exactAlarmGranted,
                    okText = "Đã cấp (API ${state.sdkInt})",
                    warnText = "Chưa cấp quyền báo thức chính xác",
                    actionLabel = "Mở cài đặt",
                    onAction = { controller.openExactAlarmSettings() }
                )
                HorizontalDivider()
                PermissionRow(
                    title = "3. Tối ưu pin",
                    isOk = state.batteryOptimizationIgnored,
                    okText = "Đã tắt tối ưu pin (Không hạn chế)",
                    warnText = "Đang bị tối ưu pin (nên chọn Không hạn chế)",
                    actionLabel = if (state.batteryOptimizationIgnored) "Mở danh sách" else "Tắt tối ưu pin",
                    onAction = {
                        if (state.batteryOptimizationIgnored) {
                            controller.openBatteryOptimizationListSettings()
                        } else {
                            controller.requestIgnoreBatteryOptimizations()
                        }
                    }
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Hướng dẫn Autostart / Chạy nền", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selected == null,
                        onClick = { selected = null },
                        label = { Text("Máy này (${state.detectedProfile.label})") }
                    )
                    guides.filter { it.profile != state.detectedProfile }.forEach { g ->
                        FilterChip(
                            selected = selected == g.profile,
                            onClick = { selected = g.profile },
                            label = { Text(g.profile.label) }
                        )
                    }
                }
                Text(guide.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                guide.steps.forEachIndexed { i, s ->
                    Text("${i + 1}. $s", style = MaterialTheme.typography.bodyMedium)
                }
                Text("Lưu ý: ${guide.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { controller.openAutostartOrAppSettings() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Mở cài đặt Tự khởi chạy / Thông tin ứng dụng")
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    isOk: Boolean,
    okText: String,
    warnText: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            text = if (isOk) "✓ $okText" else "⚠ $warnText",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedButton(onClick = onAction) { Text(actionLabel) }
    }
}
