package com.sinhluc.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sinhluc.app.model.OemProfile
import com.sinhluc.app.model.Phase0PlatformController
import com.sinhluc.app.model.ScheduleResult
import kotlinx.coroutines.delay

@Composable
fun Phase0Screen(
    controller: Phase0PlatformController,
    externalRefreshKey: Int = 0
) {
    var state by remember { mutableStateOf(controller.readState()) }
    var customMinutesText by remember { mutableStateOf("") }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var selectedGuideProfile by remember(state.detectedProfile) {
        mutableStateOf<OemProfile?>(null)
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    // Làm mới trạng thái mỗi khi ON_RESUME (ví dụ vừa từ màn Cài đặt hệ thống quay lại)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state = controller.readState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Đồng bộ khi Activity nhận callback quyền hoặc sự kiện bên ngoài
    LaunchedEffect(externalRefreshKey) {
        state = controller.readState()
    }

    // Theo dõi mốc đang đặt mỗi giây khi màn hình đang mở để tự cập nhật ngay khi báo thức vừa nổ
    LaunchedEffect(state.scheduledTriggerAtMillis) {
        while (state.scheduledTriggerAtMillis != null) {
            delay(1_000L)
            state = controller.readState()
        }
    }

    fun triggerSchedule(minutes: Int) {
        when (val result = controller.scheduleAfterMinutes(minutes)) {
            is ScheduleResult.Scheduled -> {
                feedbackMessage = "Đã đặt báo thức sau $minutes phút (nhắc lúc ${result.formattedTime})."
                state = controller.readState()
            }
            ScheduleResult.MissingExactAlarmPermission -> {
                feedbackMessage = "Chưa có quyền báo thức chính xác. Đang mở màn hình cấp quyền..."
                controller.openExactAlarmSettings()
                state = controller.readState()
            }
            is ScheduleResult.InvalidInput -> {
                feedbackMessage = result.message
            }
            is ScheduleResult.Failed -> {
                feedbackMessage = result.message
                state = controller.readState()
            }
        }
    }

    val guides = remember { controller.getAllGuides() }
    val activeProfile = selectedGuideProfile ?: state.detectedProfile
    val activeGuide = guides.firstOrNull { it.profile == activeProfile } ?: guides.first()

    SinhLucTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Tiêu đề & dòng máy nhận diện
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Sinh Lực — Giai đoạn 0",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Thử thông báo chính xác & Direct Boot • ${state.deviceSummary}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Cảnh báo lần nhắc bị lỡ (lưu trong device-protected storage khi không gửi được thông báo)
                state.missedAlarm?.let { missed ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "⚠ Cảnh báo: Có lần nhắc bị lỡ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Mốc nhắc lúc ${missed.scheduledTimeFormatted} không gửi được thông báo (ghi nhận lúc ${missed.detectedTimeFormatted}).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Lý do: ${missed.reason}.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (state.requiresRuntimeNotificationPermission) {
                                            controller.requestNotificationPermissionOrOpenSettings()
                                        } else {
                                            controller.openNotificationSettings()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    Text("Bật thông báo")
                                }
                                OutlinedButton(
                                    onClick = {
                                        controller.clearMissedAlarm()
                                        state = controller.readState()
                                    }
                                ) {
                                    Text("Đã biết")
                                }
                            }
                        }
                    }
                }

                // 1. Thẻ Đặt nhắc thử
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Đặt nhắc thử (AlarmClock)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Hiện giờ sẽ nhắc (HH:mm:ss) + Nút Hủy
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = if (state.scheduledTimeFormatted != null) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.scheduledTimeFormatted != null) {
                                            "Giờ sẽ nhắc"
                                        } else {
                                            "Trạng thái lịch nhắc"
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        text = state.scheduledTimeFormatted ?: "Chưa đặt nhắc",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        controller.cancelScheduledAlarm()
                                        feedbackMessage = "Đã hủy báo thức đang chờ."
                                        state = controller.readState()
                                    },
                                    enabled = state.scheduledTriggerAtMillis != null,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                                ) {
                                    Text("Hủy")
                                }
                            }
                        }

                        // Nút nhanh 1 / 3 / 5 phút
                        Text(
                            text = "Nhắc nhanh sau:",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { triggerSchedule(1) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("1 phút")
                            }
                            Button(
                                onClick = { triggerSchedule(3) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("3 phút")
                            }
                            Button(
                                onClick = { triggerSchedule(5) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("5 phút")
                            }
                        }

                        // Nhập số phút tùy chọn
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = customMinutesText,
                                onValueChange = { input ->
                                    customMinutesText = input.filter { it.isDigit() }.take(4)
                                },
                                label = { Text("Nhập số phút") },
                                placeholder = { Text("VD: 2") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val mins = customMinutesText.trim().toIntOrNull()
                                    if (mins == null || mins <= 0) {
                                        feedbackMessage = "Vui lòng nhập số phút nguyên dương (>= 1)."
                                    } else {
                                        triggerSchedule(mins)
                                    }
                                }
                            ) {
                                Text("Đặt nhắc")
                            }
                        }

                        if (feedbackMessage != null) {
                            Text(
                                text = feedbackMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // 2. Thẻ Trạng thái quyền & tối ưu pin (tự làm mới khi ON_RESUME)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Trạng thái quyền & hệ thống (tự cập nhật khi quay lại)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Quyền thông báo
                        PermissionStatusRow(
                            title = "1. Quyền thông báo",
                            isOk = state.notificationGranted,
                            okText = "Đã bật thông báo và kênh nhắc việc",
                            warnText = if (!state.notificationChannelEnabled && !state.requiresRuntimeNotificationPermission) {
                                "Kênh thông báo 'Nhắc việc Sinh Lực' đang bị tắt"
                            } else {
                                "Chưa cấp quyền / Đang tắt thông báo"
                            },
                            primaryActionLabel = if (!state.notificationGranted && state.requiresRuntimeNotificationPermission) {
                                "Xin quyền"
                            } else {
                                "Mở cài đặt"
                            },
                            onPrimaryAction = {
                                if (!state.notificationGranted && state.requiresRuntimeNotificationPermission) {
                                    controller.requestNotificationPermissionOrOpenSettings()
                                } else {
                                    controller.openNotificationSettings()
                                }
                            },
                            secondaryActionLabel = if (!state.notificationGranted && state.requiresRuntimeNotificationPermission) {
                                "Cài đặt"
                            } else {
                                null
                            },
                            onSecondaryAction = { controller.openNotificationSettings() }
                        )

                        HorizontalDivider()

                        // Quyền báo thức chính xác
                        PermissionStatusRow(
                            title = "2. Quyền báo thức chính xác",
                            isOk = state.exactAlarmGranted,
                            okText = if (state.sdkInt >= 33) {
                                "Đã cấp (USE_EXACT_ALARM, API ${state.sdkInt})"
                            } else if (state.isApi31Or32) {
                                "Đã cấp (SCHEDULE_EXACT_ALARM)"
                            } else {
                                "Được phép mặc định (API ${state.sdkInt})"
                            },
                            warnText = "Chưa cấp quyền báo thức chính xác (cần bật để đặt nhắc)",
                            primaryActionLabel = "Mở cài đặt",
                            onPrimaryAction = { controller.openExactAlarmSettings() }
                        )

                        HorizontalDivider()

                        // Tối ưu pin
                        PermissionStatusRow(
                            title = "3. Tối ưu pin",
                            isOk = state.batteryOptimizationIgnored,
                            okText = "Đã tắt tối ưu pin (Không hạn chế)",
                            warnText = "Đang bị tối ưu pin (nên chọn Không hạn chế)",
                            primaryActionLabel = if (!state.batteryOptimizationIgnored) {
                                "Tắt tối ưu pin"
                            } else {
                                "Mở danh sách"
                            },
                            onPrimaryAction = {
                                if (!state.batteryOptimizationIgnored) {
                                    controller.requestIgnoreBatteryOptimizations()
                                } else {
                                    controller.openBatteryOptimizationListSettings()
                                }
                            },
                            secondaryActionLabel = if (!state.batteryOptimizationIgnored) {
                                "Danh sách"
                            } else {
                                null
                            },
                            onSecondaryAction = { controller.openBatteryOptimizationListSettings() }
                        )
                    }
                }

                // 3. Thẻ Hướng dẫn bật Autostart / Chạy nền đúng với dòng máy
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Hướng dẫn Autostart / Chạy nền",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Phát hiện tự động trên máy: ${state.deviceSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Chip chọn nhanh (mặc định tự khớp theo dòng máy thực tế)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedGuideProfile == null,
                                onClick = { selectedGuideProfile = null },
                                label = { Text("Máy này (${state.detectedProfile.label})") }
                            )
                            guides.filter { it.profile != state.detectedProfile }.forEach { guide ->
                                FilterChip(
                                    selected = selectedGuideProfile == guide.profile,
                                    onClick = { selectedGuideProfile = guide.profile },
                                    label = { Text(guide.profile.label) }
                                )
                            }
                        }

                        Text(
                            text = activeGuide.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )

                        activeGuide.steps.forEachIndexed { index, step ->
                            Text(
                                text = "${index + 1}. $step",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Text(
                            text = "Lưu ý: ${activeGuide.note}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        Button(
                            onClick = { controller.openAutostartOrAppSettings() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Mở cài đặt Tự khởi chạy / Thông tin ứng dụng")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    isOk: Boolean,
    okText: String,
    warnText: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = if (isOk) "✓ $okText" else "⚠ $warnText",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isOk) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
            fontWeight = FontWeight.SemiBold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPrimaryAction) {
                Text(primaryActionLabel)
            }
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                Spacer(modifier = Modifier.width(2.dp))
                OutlinedButton(onClick = onSecondaryAction) {
                    Text(secondaryActionLabel)
                }
            }
        }
    }
}
