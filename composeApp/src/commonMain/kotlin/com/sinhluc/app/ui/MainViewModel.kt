package com.sinhluc.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinhluc.app.data.backup.AutoBackupMeta
import com.sinhluc.app.data.backup.FullBackupPreview
import com.sinhluc.app.data.backup.ValidationOutcome
import com.sinhluc.app.data.backup.WebImportPreview
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.domain.CalendarMonthData
import com.sinhluc.app.data.domain.DayEvaluation
import com.sinhluc.app.data.domain.ProgressSummary
import com.sinhluc.app.data.domain.YearMonthKey
import com.sinhluc.app.data.model.TaskCategory
import com.sinhluc.app.data.repository.CheckInResult
import com.sinhluc.app.data.repository.DayItem
import com.sinhluc.app.data.repository.SinhLucRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class SelectedCalendarDayState(
    val date: LocalDate,
    val evaluation: DayEvaluation,
    val items: List<DayItem>
)

data class MainUiState(
    val loading: Boolean = true,
    val today: LocalDate? = null,
    val summary: ProgressSummary? = null,
    val items: List<DayItem> = emptyList(),
    val calendarMonth: CalendarMonthData? = null,
    val selectedCalendarDay: SelectedCalendarDayState? = null,
    val manageTasks: List<TaskEntity> = emptyList(),
    val autoBackups: List<AutoBackupMeta> = emptyList(),
    val pendingFullRestorePreview: FullBackupPreview? = null,
    val pendingWebImportPreview: WebImportPreview? = null,
    val isBusyBackupAction: Boolean = false,
    val message: String? = null,
    val isErrorMessage: Boolean = false,
    val loadTick: Int = 0
)

data class TaskFormData(
    val name: String,
    val category: TaskCategory,
    val hour: Int,
    val minute: Int,
    val repeatDaysMask: Int,
    val enabled: Boolean
)

class MainViewModel(
    private val repo: SinhLucRepository,
    private val syncAll: suspend () -> Unit
) : ViewModel() {

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var currentYearMonth: YearMonthKey? = null
    private var selectedCalendarDate: LocalDate? = null

    private data class Clk(val today: LocalDate, val nowMillis: Long)

    private fun clock(): Clk {
        val now = Clock.System.now()
        return Clk(now.toLocalDateTime(TimeZone.currentSystemDefault()).date, now.toEpochMilliseconds())
    }

    /** Xả hàng đợi Direct Boot vào Room, đồng bộ báo thức, rồi làm mới màn hình. */
    fun refreshAfterSync() {
        viewModelScope.launch {
            runCatching { syncAll() }
            load(null, isError = false)
        }
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null, isErrorMessage = false)
    }

    fun showInfoMessage(msg: String, isError: Boolean = false) {
        _state.value = _state.value.copy(message = msg, isErrorMessage = isError)
    }

    /** Tích / bỏ tích trên màn Hôm nay. */
    fun toggle(taskId: String, completed: Boolean) {
        val today = clock().today
        toggleForDate(taskId = taskId, date = today, completed = completed)
    }

    /**
     * Tích / bỏ tích cho một ngày bất kỳ (từ màn Hôm nay hoặc màn Lịch).
     * - Repository tự đảm bảo chỉ cho phép trong `trackingStartDate..today`.
     * - Nếu `date == today`: tự đồng bộ màn Hôm nay, thông báo và lịch nhắc.
     * - Nếu `date < today`: chỉ cập nhật TaskLog và thống kê, không đụng lịch nhắc.
     */
    fun toggleForDate(taskId: String, date: LocalDate, completed: Boolean) {
        viewModelScope.launch {
            val c = clock()
            val result = runCatching {
                repo.setTaskCompletion(
                    taskId = taskId,
                    date = date,
                    completed = completed,
                    today = c.today,
                    nowMillis = c.nowMillis
                )
            }
            val (msg, err) = when {
                result.isFailure -> "Không lưu được: ${result.exceptionOrNull()?.message}" to true
                result.getOrNull() is CheckInResult.Updated -> null to false
                result.getOrNull() is CheckInResult.OutOfTrackingRange -> {
                    val range = result.getOrNull() as CheckInResult.OutOfTrackingRange
                    "Chỉ được tích từ ${formatDateVi(range.trackingStartDate)} đến ${formatDateVi(range.today)}." to true
                }
                else -> "Không tìm thấy dòng việc của ngày này." to true
            }
            load(msg, isError = err)
        }
    }

    fun changeCalendarMonth(previous: Boolean) {
        viewModelScope.launch {
            val c = clock()
            val activeMonth = currentYearMonth ?: YearMonthKey.fromDate(c.today)
            currentYearMonth = if (previous) activeMonth.previousMonth() else activeMonth.nextMonth()
            load(null, isError = false)
        }
    }

    fun goToCurrentMonth() {
        viewModelScope.launch {
            val c = clock()
            currentYearMonth = YearMonthKey.fromDate(c.today)
            load(null, isError = false)
        }
    }

    fun selectCalendarDate(date: LocalDate) {
        viewModelScope.launch {
            val c = clock()
            val eval = repo.getDayEvaluation(date, c.today, c.nowMillis)
            if (!eval.isEditable) {
                val startDate = repo.getTrackingStartDate(c.today)
                val reason = if (date > c.today) {
                    "Không thể tích trước cho ngày tương lai (${formatDateVi(date)})."
                } else {
                    "Ngày ${formatDateVi(date)} nằm trước ngày bắt đầu theo dõi (${formatDateVi(startDate)})."
                }
                _state.value = _state.value.copy(message = reason, isErrorMessage = true)
                return@launch
            }
            selectedCalendarDate = date
            load(null, isError = false)
        }
    }

    fun closeSelectedCalendarDate() {
        selectedCalendarDate = null
        _state.value = _state.value.copy(selectedCalendarDay = null)
    }

    fun saveTask(editingId: String?, form: TaskFormData) {
        viewModelScope.launch {
            val c = clock()
            val r = runCatching {
                if (editingId == null) {
                    val created = repo.createTask(
                        name = form.name,
                        category = form.category,
                        reminderHour = form.hour,
                        reminderMinute = form.minute,
                        repeatDaysMask = form.repeatDaysMask,
                        today = c.today,
                        nowMillis = c.nowMillis
                    )
                    if (!form.enabled) {
                        repo.setTaskEnabled(created.id, false, c.today, c.nowMillis)
                    }
                } else {
                    repo.updateTask(
                        taskId = editingId,
                        name = form.name,
                        category = form.category,
                        reminderHour = form.hour,
                        reminderMinute = form.minute,
                        repeatDaysMask = form.repeatDaysMask,
                        isEnabled = form.enabled,
                        today = c.today,
                        nowMillis = c.nowMillis
                    )
                }
            }
            if (r.isFailure) {
                load("Không lưu được: ${r.exceptionOrNull()?.message}", isError = true)
            } else {
                load("Đã lưu việc.", isError = false)
            }
        }
    }

    fun setEnabled(taskId: String, enabled: Boolean) {
        viewModelScope.launch {
            val c = clock()
            runCatching { repo.setTaskEnabled(taskId, enabled, c.today, c.nowMillis) }
            load(null, isError = false)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            val c = clock()
            runCatching { repo.softDeleteTask(taskId, c.today, c.nowMillis) }
            load("Đã xóa việc (lịch sử cũ vẫn được giữ).", isError = false)
        }
    }

    fun move(taskId: String, up: Boolean) {
        viewModelScope.launch {
            val c = clock()
            runCatching { repo.moveTaskOrder(taskId, up, c.today, c.nowMillis) }
            load(null, isError = false)
        }
    }

    // =========================================================================
    // Bước 6: Sao lưu / Khôi phục JSON & Nhập dữ liệu từ bản web
    // =========================================================================

    fun prepareFullBackupExport(onReady: (suggestedFileName: String, jsonContent: String) -> Unit) {
        viewModelScope.launch {
            val c = clock()
            _state.value = _state.value.copy(isBusyBackupAction = true)
            val res = runCatching {
                val json = repo.exportFullBackupJson(c.today, c.nowMillis)
                "sinhluc-backup-${c.today}.json" to json
            }
            _state.value = _state.value.copy(isBusyBackupAction = false)
            res.fold(
                onSuccess = { (name, json) -> onReady(name, json) },
                onFailure = { e ->
                    showInfoMessage("Không thể tạo nội dung sao lưu: ${e.message}", isError = true)
                }
            )
        }
    }

    fun prepareAutoBackupExport(
        fileName: String,
        onReady: (suggestedFileName: String, jsonContent: String) -> Unit
    ) {
        viewModelScope.launch {
            val json = repo.readAutoBackupJson(fileName)
            if (json == null) {
                showInfoMessage("Không đọc được file tự sao lưu $fileName.", isError = true)
            } else {
                onReady(fileName, json)
            }
        }
    }

    fun onFullBackupJsonProvided(rawJson: String) {
        val c = clock()
        when (val check = repo.previewFullBackupRestore(rawJson, c.today)) {
            is ValidationOutcome.Invalid -> {
                _state.value = _state.value.copy(
                    pendingFullRestorePreview = null,
                    message = "File sao lưu không hợp lệ (dữ liệu hiện tại được giữ nguyên): ${check.reasonVi}",
                    isErrorMessage = true
                )
            }
            is ValidationOutcome.Valid -> {
                _state.value = _state.value.copy(
                    pendingFullRestorePreview = check.value,
                    message = null,
                    isErrorMessage = false
                )
            }
        }
    }

    fun requestPreviewAutoBackupRestore(fileName: String) {
        viewModelScope.launch {
            val json = repo.readAutoBackupJson(fileName)
            if (json == null) {
                showInfoMessage("Không tìm thấy bản tự sao lưu $fileName.", isError = true)
                return@launch
            }
            onFullBackupJsonProvided(json)
        }
    }

    fun dismissFullRestorePreview() {
        _state.value = _state.value.copy(pendingFullRestorePreview = null)
    }

    fun confirmFullBackupRestore() {
        val preview = _state.value.pendingFullRestorePreview ?: return
        viewModelScope.launch {
            val c = clock()
            _state.value = _state.value.copy(
                isBusyBackupAction = true,
                pendingFullRestorePreview = null
            )
            val res = runCatching {
                repo.executeFullBackupRestore(preview, c.today, c.nowMillis)
            }
            _state.value = _state.value.copy(isBusyBackupAction = false)
            res.fold(
                onSuccess = { autoMeta ->
                    currentYearMonth = YearMonthKey.fromDate(c.today)
                    val backupNote = autoMeta?.fileName?.let { " (đã tự sao lưu bản cũ: $it)" }.orEmpty()
                    load("Đã khôi phục dữ liệu sao lưu thành công$backupNote.", isError = false)
                },
                onFailure = { e ->
                    load("Khôi phục thất bại, dữ liệu cũ được giữ nguyên: ${e.message}", isError = true)
                }
            )
        }
    }

    fun onWebImportJsonProvided(rawJson: String) {
        viewModelScope.launch {
            val c = clock()
            when (val check = repo.previewWebJsonImport(rawJson, c.today, c.nowMillis)) {
                is ValidationOutcome.Invalid -> {
                    _state.value = _state.value.copy(
                        pendingWebImportPreview = null,
                        message = "Dữ liệu bản web không hợp lệ (chưa thay đổi gì): ${check.reasonVi}",
                        isErrorMessage = true
                    )
                }
                is ValidationOutcome.Valid -> {
                    _state.value = _state.value.copy(
                        pendingWebImportPreview = check.value,
                        message = null,
                        isErrorMessage = false
                    )
                }
            }
        }
    }

    fun dismissWebImportPreview() {
        _state.value = _state.value.copy(pendingWebImportPreview = null)
    }

    fun confirmWebImport(onSuccessClearInput: () -> Unit = {}) {
        val preview = _state.value.pendingWebImportPreview ?: return
        viewModelScope.launch {
            val c = clock()
            _state.value = _state.value.copy(
                isBusyBackupAction = true,
                pendingWebImportPreview = null
            )
            val res = runCatching {
                repo.executeWebJsonImport(preview, c.today, c.nowMillis)
            }
            _state.value = _state.value.copy(isBusyBackupAction = false)
            res.fold(
                onSuccess = { autoMeta ->
                    onSuccessClearInput()
                    currentYearMonth = YearMonthKey.fromDate(c.today)
                    val backupNote = autoMeta?.fileName?.let { " (đã tự sao lưu bản cũ: $it)" }.orEmpty()
                    load(
                        "Đã nhập ${preview.daysInFileCount} ngày từ bản web và chốt đủ khoảng theo dõi$backupNote.",
                        isError = false
                    )
                },
                onFailure = { e ->
                    load("Nhập dữ liệu thất bại, dữ liệu cũ được giữ nguyên: ${e.message}", isError = true)
                }
            )
        }
    }

    private suspend fun load(message: String?, isError: Boolean) {
        val c = clock()
        val next = runCatching {
            repo.ensureInitialized(c.today, c.nowMillis)
            val ym = currentYearMonth ?: YearMonthKey.fromDate(c.today).also { currentYearMonth = it }
            val summary = repo.getProgressSummary(c.today, c.nowMillis)
            val calendarData = repo.getCalendarMonthData(ym, c.today, c.nowMillis)
            val autoBackups = repo.listAutoBackups()

            val selectedState = selectedCalendarDate?.let { selDate ->
                val eval = repo.getDayEvaluation(selDate, c.today, c.nowMillis)
                if (eval.isEditable) {
                    SelectedCalendarDayState(
                        date = selDate,
                        evaluation = eval,
                        items = repo.getDayItems(selDate)
                    )
                } else {
                    selectedCalendarDate = null
                    null
                }
            }

            MainUiState(
                loading = false,
                today = c.today,
                summary = summary,
                items = repo.getDayItems(c.today),
                calendarMonth = calendarData,
                selectedCalendarDay = selectedState,
                manageTasks = repo.getManageTasks(),
                autoBackups = autoBackups,
                pendingFullRestorePreview = _state.value.pendingFullRestorePreview,
                pendingWebImportPreview = _state.value.pendingWebImportPreview,
                isBusyBackupAction = _state.value.isBusyBackupAction,
                message = message,
                isErrorMessage = isError,
                loadTick = _state.value.loadTick + 1
            )
        }.getOrElse {
            _state.value.copy(
                loading = false,
                message = "Lỗi đọc dữ liệu: ${it.message}",
                isErrorMessage = true
            )
        }
        _state.value = next
    }
}

internal fun formatDateVi(date: LocalDate): String =
    "${date.dayOfMonth.toString().padStart(2, '0')}/${date.monthNumber.toString().padStart(2, '0')}/${date.year}"
