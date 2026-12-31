package com.sinhluc.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
    val message: String? = null,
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
            load(null)
        }
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null)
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
            val msg = when {
                result.isFailure -> "Không lưu được: ${result.exceptionOrNull()?.message}"
                result.getOrNull() is CheckInResult.Updated -> null
                result.getOrNull() is CheckInResult.OutOfTrackingRange -> {
                    val range = result.getOrNull() as CheckInResult.OutOfTrackingRange
                    "Chỉ được tích từ ${formatDateVi(range.trackingStartDate)} đến ${formatDateVi(range.today)}."
                }
                else -> "Không tìm thấy dòng việc của ngày này."
            }
            load(msg)
        }
    }

    fun changeCalendarMonth(previous: Boolean) {
        viewModelScope.launch {
            val c = clock()
            val activeMonth = currentYearMonth ?: YearMonthKey.fromDate(c.today)
            currentYearMonth = if (previous) activeMonth.previousMonth() else activeMonth.nextMonth()
            load(null)
        }
    }

    fun goToCurrentMonth() {
        viewModelScope.launch {
            val c = clock()
            currentYearMonth = YearMonthKey.fromDate(c.today)
            load(null)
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
                _state.value = _state.value.copy(message = reason)
                return@launch
            }
            selectedCalendarDate = date
            load(null)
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
            load(if (r.isFailure) "Không lưu được: ${r.exceptionOrNull()?.message}" else "Đã lưu việc.")
        }
    }

    fun setEnabled(taskId: String, enabled: Boolean) {
        viewModelScope.launch {
            val c = clock()
            runCatching { repo.setTaskEnabled(taskId, enabled, c.today, c.nowMillis) }
            load(null)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            val c = clock()
            runCatching { repo.softDeleteTask(taskId, c.today, c.nowMillis) }
            load("Đã xóa việc (lịch sử cũ vẫn được giữ).")
        }
    }

    fun move(taskId: String, up: Boolean) {
        viewModelScope.launch {
            val c = clock()
            runCatching { repo.moveTaskOrder(taskId, up, c.today, c.nowMillis) }
            load(null)
        }
    }

    private suspend fun load(message: String?) {
        val c = clock()
        val next = runCatching {
            repo.ensureInitialized(c.today, c.nowMillis)
            val ym = currentYearMonth ?: YearMonthKey.fromDate(c.today).also { currentYearMonth = it }
            val summary = repo.getProgressSummary(c.today, c.nowMillis)
            val calendarData = repo.getCalendarMonthData(ym, c.today, c.nowMillis)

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
                message = message,
                loadTick = _state.value.loadTick + 1
            )
        }.getOrElse {
            _state.value.copy(loading = false, message = "Lỗi đọc dữ liệu: ${it.message}")
        }
        _state.value = next
    }
}

internal fun formatDateVi(date: LocalDate): String =
    "${date.dayOfMonth.toString().padStart(2, '0')}/${date.monthNumber.toString().padStart(2, '0')}/${date.year}"
