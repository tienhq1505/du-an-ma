package com.sinhluc.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sinhluc.app.data.backup.FullBackupPreview
import com.sinhluc.app.data.backup.WebImportPreview
import com.sinhluc.app.data.backup.WebTaskMatchPlan
import com.sinhluc.app.model.Phase0PlatformController

@Composable
fun BackupTab(
    ui: MainUiState,
    viewModel: MainViewModel,
    controller: Phase0PlatformController
) {
    var webJsonInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Sao lưu & Nhập dữ liệu",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        ui.message?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (ui.isErrorMessage) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                )
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ui.isErrorMessage) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                    TextButton(onClick = { viewModel.dismissMessage() }) {
                        Text("Đóng")
                    }
                }
            }
        }

        // 1. Thẻ Sao lưu & Khôi phục JSON toàn bộ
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
                    text = "1. Sao lưu & Khôi phục toàn bộ (.json)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Xuất toàn bộ danh sách việc và lịch sử ra file JSON cá nhân, hoặc khôi phục lại từ file đã lưu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        viewModel.prepareFullBackupExport { suggestedName, jsonContent ->
                            controller.saveJsonToUserFile(suggestedName, jsonContent) { res ->
                                res.fold(
                                    onSuccess = { label ->
                                        viewModel.showInfoMessage("Đã xuất file sao lưu: $label")
                                    },
                                    onFailure = { e ->
                                        if (e.message != "CANCELED") {
                                            viewModel.showInfoMessage(
                                                "Không lưu được file: ${e.message}",
                                                isError = true
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    },
                    enabled = !ui.isBusyBackupAction,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Xuất file sao lưu (.json)")
                }

                OutlinedButton(
                    onClick = {
                        controller.pickJsonFromUserFile { res ->
                            res.fold(
                                onSuccess = { raw -> viewModel.onFullBackupJsonProvided(raw) },
                                onFailure = { e ->
                                    if (e.message != "CANCELED") {
                                        viewModel.showInfoMessage(
                                            "Không đọc được file: ${e.message}",
                                            isError = true
                                        )
                                    }
                                }
                            )
                        }
                    },
                    enabled = !ui.isBusyBackupAction,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Chọn file sao lưu để khôi phục")
                }
            }
        }

        // 2. Thẻ Nhập dữ liệu từ bản web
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
                    text = "2. Nhập dữ liệu từ bản web",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Định dạng: {\"names\":[4 tên], \"days\":{\"YYYY-MM-DD\":[4 giá trị true/false]}}. App sẽ kiểm tra toàn bộ dữ liệu và cho xem trước kết quả khớp tên trước khi nhập.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = {
                        controller.pickJsonFromUserFile { res ->
                            res.fold(
                                onSuccess = { raw -> viewModel.onWebImportJsonProvided(raw) },
                                onFailure = { e ->
                                    if (e.message != "CANCELED") {
                                        viewModel.showInfoMessage(
                                            "Không đọc được file JSON bản web: ${e.message}",
                                            isError = true
                                        )
                                    }
                                }
                            )
                        }
                    },
                    enabled = !ui.isBusyBackupAction,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Chọn file JSON bản web")
                }

                OutlinedTextField(
                    value = webJsonInput,
                    onValueChange = { webJsonInput = it },
                    label = { Text("Hoặc dán nội dung JSON bản web") },
                    placeholder = {
                        Text("{\"names\":[\"Việc 1\",\"Việc 2\",\"Việc 3\",\"Việc 4\"],\"days\":{\"2026-12-01\":[true,true,true,false]}}")
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = { viewModel.onWebImportJsonProvided(webJsonInput) },
                    enabled = !ui.isBusyBackupAction && webJsonInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kiểm tra & Xem trước dữ liệu bản web")
                }
            }
        }

        // 3. Thẻ Các bản tự sao lưu dự phòng (tạo tự động trước mỗi lần nhập / khôi phục)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "3. Bản tự sao lưu trước khi nhập (${ui.autoBackups.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Trước mỗi lần nhập hoặc khôi phục, ứng dụng tự động lưu lại dữ liệu hiện tại trong bộ nhớ riêng trên máy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (ui.autoBackups.isEmpty()) {
                    Text(
                        text = "Chưa có bản tự sao lưu nào.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    ui.autoBackups.take(5).forEachIndexed { idx, meta ->
                        if (idx > 0) HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = meta.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            val kb = ((meta.sizeBytes + 1023L) / 1024L).coerceAtLeast(1L)
                            Text(
                                text = "Dung lượng: ~$kb KB",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { viewModel.requestPreviewAutoBackupRestore(meta.fileName) },
                                    enabled = !ui.isBusyBackupAction
                                ) {
                                    Text("Xem & Khôi phục")
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.prepareAutoBackupExport(meta.fileName) { name, json ->
                                            controller.saveJsonToUserFile(name, json) { res ->
                                                res.onSuccess { label ->
                                                    viewModel.showInfoMessage("Đã lưu bản tự sao lưu ra: $label")
                                                }
                                            }
                                        }
                                    },
                                    enabled = !ui.isBusyBackupAction
                                ) {
                                    Text("Lưu ra máy")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Hộp thoại Xem trước & Xác nhận Khôi phục bản sao lưu đầy đủ
    ui.pendingFullRestorePreview?.let { preview ->
        FullRestorePreviewDialog(
            preview = preview,
            onConfirm = { viewModel.confirmFullBackupRestore() },
            onDismiss = { viewModel.dismissFullRestorePreview() }
        )
    }

    // Hộp thoại Xem trước Kết quả Khớp tên & Xác nhận Nhập từ bản web
    ui.pendingWebImportPreview?.let { preview ->
        WebImportPreviewDialog(
            preview = preview,
            onConfirm = {
                viewModel.confirmWebImport {
                    webJsonInput = ""
                }
            },
            onDismiss = { viewModel.dismissWebImportPreview() }
        )
    }
}

@Composable
private fun FullRestorePreviewDialog(
    preview: FullBackupPreview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Xem trước khôi phục sao lưu", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("File hợp lệ. Vui lòng kiểm tra thông tin trước khi xác nhận:")
                Text("• Ngày bắt đầu theo dõi: ${formatDateVi(preview.parsedTrackingStartDate)}")
                Text("• Đầu việc đang bật: ${preview.activeTaskCount} việc")
                if (preview.disabledOrDeletedTaskCount > 0) {
                    Text("• Đầu việc đang tắt / đã xóa mềm: ${preview.disabledOrDeletedTaskCount} việc")
                }
                Text("• Số dòng lịch sử (TaskLog): ${preview.activeLogCount} dòng")
                if (preview.minLogDate != null && preview.maxLogDate != null) {
                    Text("• Khoảng ngày có lịch sử: ${formatDateVi(preview.minLogDate)} → ${formatDateVi(preview.maxLogDate)}")
                }
                HorizontalDivider()
                Text(
                    text = "An toàn dữ liệu: Hệ thống sẽ tự động lưu một bản sao lưu dữ liệu hiện tại trước, sau đó khôi phục toàn bộ trong một giao dịch (transaction) duy nhất.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Xác nhận khôi phục")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

@Composable
private fun WebImportPreviewDialog(
    preview: WebImportPreview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Xem trước nhập dữ liệu bản web", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Kết quả khớp 4 đầu việc:",
                    fontWeight = FontWeight.SemiBold
                )
                preview.matchPlans.forEach { plan ->
                    val desc = when (plan) {
                        is WebTaskMatchPlan.MatchExisting ->
                            "${plan.webIndex + 1}. \"${plan.webName}\" → Khớp việc hiện có \"${plan.existingTaskName}\""
                        is WebTaskMatchPlan.RenameDefault ->
                            "${plan.webIndex + 1}. \"${plan.webName}\" → Ánh xạ & cập nhật tên việc mặc định \"${plan.oldDefaultName}\""
                        is WebTaskMatchPlan.CreateNew -> {
                            val hh = plan.reminderHour.toString().padStart(2, '0')
                            val mm = plan.reminderMinute.toString().padStart(2, '0')
                            "${plan.webIndex + 1}. \"${plan.webName}\" → Tạo việc mới (nhắc $hh:$mm)"
                        }
                    }
                    Text(text = desc, style = MaterialTheme.typography.bodyMedium)
                }

                HorizontalDivider()
                Text(
                    text = "Thống kê khoảng ngày:",
                    fontWeight = FontWeight.SemiBold
                )
                Text("• Khoảng theo dõi sau nhập: ${formatDateVi(preview.effectiveStartDate)} → ${formatDateVi(preview.effectiveEndDate)}")
                Text("• Số ngày có trong file: ${preview.daysInFileCount} ngày")
                Text("• Số ngày khuyết trong khoảng (sẽ tạo đủ dòng 0 việc xong): ${preview.missingGapDaysCount} ngày")
                if (preview.overlappingExistingDaysCount > 0) {
                    Text("• Số ngày trùng dữ liệu hiện có (sẽ ghi đè theo file nhập): ${preview.overlappingExistingDaysCount} ngày")
                }

                HorizontalDivider()
                Text(
                    text = "An toàn dữ liệu: Dữ liệu hiện tại sẽ được tự động sao lưu trước khi nhập trong một giao dịch (transaction) duy nhất.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Xác nhận nhập")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
