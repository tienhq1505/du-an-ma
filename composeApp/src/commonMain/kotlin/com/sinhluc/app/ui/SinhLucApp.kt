package com.sinhluc.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.model.RepeatDays
import com.sinhluc.app.data.model.TaskCategory
import com.sinhluc.app.model.Phase0PlatformController

@Composable
fun SinhLucApp(
    viewModel: MainViewModel,
    controller: Phase0PlatformController,
    refreshKey: Int
) {
    val ui by viewModel.state.collectAsState()
    var sys by remember { mutableStateOf(controller.readState()) }
    LaunchedEffect(refreshKey, ui.loadTick) { sys = controller.readState() }
    var tab by remember { mutableIntStateOf(0) }

    SinhLucTheme {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("☑") }, label = { Text("Hôm nay") })
                    NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Text("📅") }, label = { Text("Lịch") })
                    NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("✎") }, label = { Text("Việc") })
                    NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Text("💾") }, label = { Text("Sao lưu") })
                    NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Text("⚙") }, label = { Text("Hệ thống") })
                }
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding).statusBarsPadding().fillMaxSize()) {
                when (tab) {
                    0 -> TodayTab(ui, sys.missedAlarm != null, sys, viewModel, controller)
                    1 -> CalendarTab(ui, viewModel)
                    2 -> ManageTab(ui, viewModel)
                    3 -> BackupTab(ui, viewModel, controller)
                    else -> SystemStatusScreen(sys, controller)
                }
            }
        }
    }
}

@Composable
private fun TodayTab(
    ui: MainUiState,
    hasMissed: Boolean,
    sys: com.sinhluc.app.model.SystemPermissionState,
    viewModel: MainViewModel,
    controller: Phase0PlatformController
) {
    val summary = ui.summary
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Hôm nay ${ui.today ?: ""}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        sys.missedAlarm?.let { missed ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("⚠ Có lần nhắc bị lỡ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text("${missed.scheduledTimeFormatted} — ${missed.reason}", color = MaterialTheme.colorScheme.onErrorContainer)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { controller.openNotificationSettings() }) { Text("Bật thông báo") }
                            OutlinedButton(onClick = { controller.clearMissedAlarm(); viewModel.refreshAfterSync() }) { Text("Đã biết") }
                        }
                    }
                }
            }
        }

        if (!sys.notificationGranted || !sys.exactAlarmGranted) {
            item {
                Text(
                    "⚠ Thiếu quyền thông báo hoặc báo thức chính xác — mở tab Hệ thống để cấp.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (summary != null) {
            item {
                val ev = summary.todayEvaluation
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${ev.completedCount}/${ev.totalCount} việc" + if (ev.isGoodDay) "  •  Đạt ngày tốt ✓" else "",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(progress = { ev.completionRatio }, modifier = Modifier.fillMaxWidth())
                        Text("Tuần này: ${summary.currentWeekGoodDays}/${summary.weeklyGoalGoodDays} ngày tốt")
                        Text("Chuỗi: ${summary.currentStreak} ngày  •  Tổng ngày tốt: ${summary.totalGoodDays}")
                    }
                }
            }
        }

        if (ui.items.isEmpty() && !ui.loading) {
            item { Text("Hôm nay chưa có việc nào được lên lịch.") }
        }

        items(ui.items, key = { it.log.id }) { item ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = item.log.isCompleted,
                        onCheckedChange = { viewModel.toggle(item.task.id, it) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.task.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            "${TaskCategory.fromCode(item.task.category).labelVi} • nhắc ${hhmm(item.task.reminderHour, item.task.reminderMinute)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        ui.message?.let { msg ->
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { viewModel.dismissMessage() }) { Text("Đóng") }
                }
            }
        }
    }
}

@Composable
private fun ManageTab(ui: MainUiState, viewModel: MainViewModel) {
    var editing by remember { mutableStateOf<TaskEntity?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TaskEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Quản lý việc", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Button(onClick = { editing = null; showForm = true }) { Text("+ Thêm việc") }
            }
        }
        items(ui.manageTasks, key = { it.id }) { task ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(task.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                "${TaskCategory.fromCode(task.category).labelVi} • ${hhmm(task.reminderHour, task.reminderMinute)} • ${RepeatDays.formatShortVi(task.repeatDaysMask)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = task.isEnabled, onCheckedChange = { viewModel.setEnabled(task.id, it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { editing = task; showForm = true }) { Text("Sửa") }
                        OutlinedButton(onClick = { viewModel.move(task.id, true) }) { Text("▲") }
                        OutlinedButton(onClick = { viewModel.move(task.id, false) }) { Text("▼") }
                        OutlinedButton(
                            onClick = { deleting = task },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Xóa") }
                    }
                }
            }
        }
        ui.message?.let { msg ->
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { viewModel.dismissMessage() }) { Text("Đóng") }
                }
            }
        }
    }

    if (showForm) {
        TaskEditDialog(
            initial = editing,
            onDismiss = { showForm = false },
            onSave = { form ->
                viewModel.saveTask(editing?.id, form)
                showForm = false
            }
        )
    }

    deleting?.let { task ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Xóa việc?") },
            text = { Text("\"${task.name}\" sẽ biến mất khỏi danh sách. Lịch sử các ngày cũ vẫn được giữ nguyên.") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteTask(task.id); deleting = null }) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun TaskEditDialog(
    initial: TaskEntity?,
    onDismiss: () -> Unit,
    onSave: (TaskFormData) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var category by remember(initial) { mutableStateOf(TaskCategory.fromCode(initial?.category ?: TaskCategory.HEALTH.code)) }
    var hourText by remember(initial) { mutableStateOf((initial?.reminderHour ?: 8).toString()) }
    var minuteText by remember(initial) { mutableStateOf((initial?.reminderMinute ?: 0).toString()) }
    var mask by remember(initial) { mutableStateOf(initial?.repeatDaysMask ?: RepeatDays.EVERY_DAY) }
    var enabled by remember(initial) { mutableStateOf(initial?.isEnabled ?: true) }
    var error by remember { mutableStateOf<String?>(null) }

    val dayLabels = listOf(
        RepeatDays.MONDAY to "T2", RepeatDays.TUESDAY to "T3", RepeatDays.WEDNESDAY to "T4",
        RepeatDays.THURSDAY to "T5", RepeatDays.FRIDAY to "T6", RepeatDays.SATURDAY to "T7",
        RepeatDays.SUNDAY to "CN"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Thêm việc" else "Sửa việc") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Tên việc") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TaskCategory.entries.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.labelVi) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hourText, onValueChange = { hourText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Giờ") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minuteText, onValueChange = { minuteText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Phút") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dayLabels.forEach { (bit, label) ->
                        FilterChip(
                            selected = (mask and bit) != 0,
                            onClick = { mask = mask xor bit },
                            label = { Text(label) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Đang bật", modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val h = hourText.toIntOrNull()
                val m = minuteText.toIntOrNull()
                when {
                    name.isBlank() -> error = "Vui lòng nhập tên việc."
                    h == null || h !in 0..23 -> error = "Giờ phải từ 0 đến 23."
                    m == null || m !in 0..59 -> error = "Phút phải từ 0 đến 59."
                    mask == 0 -> error = "Chọn ít nhất một ngày lặp."
                    else -> onSave(TaskFormData(name.trim(), category, h, m, mask, enabled))
                }
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

private fun hhmm(h: Int, m: Int): String = "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
