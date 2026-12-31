package com.sinhluc.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinhluc.app.data.domain.CalendarDayCell
import com.sinhluc.app.data.domain.DayStatus
import com.sinhluc.app.data.domain.YearMonthKey
import com.sinhluc.app.data.model.TaskCategory

private data class DayCellPalette(
    val background: Color,
    val content: Color
)

@Composable
private fun paletteForStatus(status: DayStatus): DayCellPalette {
    val dark = isSystemInDarkTheme()
    return when (status) {
        DayStatus.GOOD_DAY -> if (dark) {
            DayCellPalette(Color(0xFF115E59), Color(0xFFCCFBF1))
        } else {
            DayCellPalette(Color(0xFF0F766E), Color.White)
        }
        DayStatus.PARTIAL_DAY -> if (dark) {
            DayCellPalette(Color(0xFF854D0E), Color(0xFFFEF9C3))
        } else {
            DayCellPalette(Color(0xFFFDE68A), Color(0xFF78350F))
        }
        DayStatus.ZERO_DAY -> if (dark) {
            DayCellPalette(Color(0xFF7F1D1D), Color(0xFFFEE2E2))
        } else {
            DayCellPalette(Color(0xFFFECACA), Color(0xFF7F1D1D))
        }
        DayStatus.REST_DAY -> if (dark) {
            DayCellPalette(Color(0xFF1E3A8A), Color(0xFFDBEAFE))
        } else {
            DayCellPalette(Color(0xFFDBEAFE), Color(0xFF1E3A8A))
        }
        DayStatus.OUT_OF_RANGE -> if (dark) {
            DayCellPalette(Color(0xFF1E293B), Color(0xFF64748B))
        } else {
            DayCellPalette(Color(0xFFF1F5F9), Color(0xFF94A3B8))
        }
    }
}

@Composable
fun CalendarTab(
    ui: MainUiState,
    viewModel: MainViewModel
) {
    val summary = ui.summary
    val monthData = ui.calendarMonth
    val today = ui.today
    val isCurrentMonth = monthData != null && today != null &&
        monthData.yearMonth == YearMonthKey.fromDate(today)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Lịch tiến độ",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // 1. Thẻ thống kê: Tổng ngày tốt, Chuỗi hiện tại, Tuần này X/5
        if (summary != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatColumn(label = "Tổng ngày tốt", value = "${summary.totalGoodDays}")
                    StatColumn(label = "Chuỗi hiện tại", value = "${summary.currentStreak} ngày")
                    StatColumn(
                        label = "Tuần này",
                        value = "${summary.currentWeekGoodDays}/${summary.weeklyGoalGoodDays}"
                    )
                }
            }
        }

        // 2. Thẻ Lưới lịch theo tháng (Thứ Hai -> Chủ Nhật)
        if (monthData != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Thanh chuyển tháng
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(onClick = { viewModel.changeCalendarMonth(previous = true) }) {
                            Text("◀")
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = monthData.yearMonth.formatTitleVi(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (!isCurrentMonth) {
                                TextButton(onClick = { viewModel.goToCurrentMonth() }) {
                                    Text("Về tháng này")
                                }
                            }
                        }
                        OutlinedButton(onClick = { viewModel.changeCalendarMonth(previous = false) }) {
                            Text("▶")
                        }
                    }

                    // Tiêu đề thứ trong tuần (bắt đầu từ Thứ Hai)
                    val weekdays = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        weekdays.forEach { label ->
                            Text(
                                text = label,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Lưới các tuần trong tháng
                    monthData.weeks.forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            week.forEach { cell ->
                                if (cell == null) {
                                    Spacer(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                    )
                                } else {
                                    CalendarDayCellBox(
                                        cell = cell,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f),
                                        onClick = { viewModel.selectCalendarDate(cell.date) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Chú thích màu & ký hiệu
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Chú thích màu (chạm ngày từ ${formatDateVi(monthData.trackingStartDate)} đến hôm nay để xem / tích bù)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LegendSwatch(
                            palette = paletteForStatus(DayStatus.GOOD_DAY),
                            label = "Từ 75% (Ngày tốt)",
                            modifier = Modifier.weight(1f)
                        )
                        LegendSwatch(
                            palette = paletteForStatus(DayStatus.PARTIAL_DAY),
                            label = "Dưới 75%",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LegendSwatch(
                            palette = paletteForStatus(DayStatus.ZERO_DAY),
                            label = "0% (0 việc xong)",
                            modifier = Modifier.weight(1f)
                        )
                        LegendSwatch(
                            palette = paletteForStatus(DayStatus.REST_DAY),
                            label = "Ngày nghỉ (0 việc)",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendSwatch(
                            palette = paletteForStatus(DayStatus.OUT_OF_RANGE),
                            label = "Chưa có dữ liệu / Tương lai",
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .border(
                                        BorderStroke(2.5.dp, MaterialTheme.colorScheme.onBackground),
                                        RoundedCornerShape(4.dp)
                                    )
                            )
                            Text("Viền đậm: Hôm nay", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        ui.message?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = { viewModel.dismissMessage() }) {
                        Text("Đóng")
                    }
                }
            }
        }
    }

    // 4. Hộp thoại xem việc của ngày & tích bù / bỏ tích
    ui.selectedCalendarDay?.let { selected ->
        DayCheckInDialog(
            selected = selected,
            isToday = selected.date == ui.today,
            onToggle = { taskId, completed ->
                viewModel.toggleForDate(taskId = taskId, date = selected.date, completed = completed)
            },
            onClose = { viewModel.closeSelectedCalendarDate() }
        )
    }
}

@Composable
private fun StatColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun CalendarDayCellBox(
    cell: CalendarDayCell,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val palette = paletteForStatus(cell.evaluation.status)
    val shape = RoundedCornerShape(8.dp)
    val borderMod = if (cell.isToday) {
        Modifier.border(BorderStroke(2.5.dp, MaterialTheme.colorScheme.onBackground), shape)
    } else {
        Modifier
    }

    val subLabel = when (cell.evaluation.status) {
        DayStatus.GOOD_DAY,
        DayStatus.PARTIAL_DAY,
        DayStatus.ZERO_DAY -> {
            if (cell.evaluation.totalCount > 0) {
                "${cell.evaluation.completedCount}/${cell.evaluation.totalCount}"
            } else {
                "0%"
            }
        }
        DayStatus.REST_DAY -> "Nghỉ"
        DayStatus.OUT_OF_RANGE -> if (cell.isToday) "H.nay" else ""
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.background)
            .then(borderMod)
            .clickable(onClick = onClick)
            .padding(2.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = cell.dayOfMonth.toString(),
                color = palette.content,
                fontWeight = if (cell.isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 14.sp
            )
            if (subLabel.isNotEmpty()) {
                Text(
                    text = subLabel,
                    color = palette.content.copy(alpha = 0.92f),
                    fontSize = 9.sp,
                    lineHeight = 10.sp
                )
            }
        }
    }
}

@Composable
private fun LegendSwatch(
    palette: DayCellPalette,
    label: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(palette.background)
        )
        Text(text = label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DayCheckInDialog(
    selected: SelectedCalendarDayState,
    isToday: Boolean,
    onToggle: (String, Boolean) -> Unit,
    onClose: () -> Unit
) {
    val ev = selected.evaluation
    val statusLine = when (ev.status) {
        DayStatus.GOOD_DAY -> "${ev.completedCount}/${ev.totalCount} việc • Đạt ngày tốt ✓"
        DayStatus.PARTIAL_DAY -> "${ev.completedCount}/${ev.totalCount} việc • Dưới 75%"
        DayStatus.ZERO_DAY -> if (ev.totalCount > 0) {
            "0/${ev.totalCount} việc • 0%"
        } else {
            "Ngày thiếu dữ liệu • Tính 0 việc xong"
        }
        DayStatus.REST_DAY -> "Ngày nghỉ — không có việc nào được lên lịch"
        DayStatus.OUT_OF_RANGE -> "Ngoài khoảng theo dõi"
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Ngày ${formatDateVi(selected.date)}" + if (isToday) " (Hôm nay)" else "",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ev.isGoodDay) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        text = {
            if (selected.items.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (ev.status == DayStatus.REST_DAY) {
                            "Ngày nghỉ: không có việc nào được lên lịch trong ngày này."
                        } else {
                            "Không có đầu việc nào được ghi nhận cho ngày này."
                        },
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(selected.items, key = { it.log.id }) { item ->
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggle(item.task.id, !item.log.isCompleted) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = item.log.isCompleted,
                                    onCheckedChange = { checked ->
                                        onToggle(item.task.id, checked)
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.task.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val h = item.task.reminderHour.toString().padStart(2, '0')
                                    val m = item.task.reminderMinute.toString().padStart(2, '0')
                                    Text(
                                        text = "${TaskCategory.fromCode(item.task.category).labelVi} • $h:$m",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text("Xong")
            }
        }
    )
}
