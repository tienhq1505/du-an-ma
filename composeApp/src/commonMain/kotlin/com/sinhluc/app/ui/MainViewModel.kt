package com.sinhluc.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.domain.ProgressSummary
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

data class MainUiState(
    val loading: Boolean = true,
    val today: LocalDate? = null,
    val summary: ProgressSummary? = null,
    val items: List<DayItem> = emptyList(),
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

    fun toggle(taskId: String, completed: Boolean) {
        viewModelScope.launch {
            val c = clock()
            val result = runCatching { repo.setTaskCompletion(taskId, c.today, completed, c.today, c.nowMillis) }
            val msg = when {
                result.isFailure -> "Không lưu được: ${result.exceptionOrNull()?.message}"
                result.getOrNull() is CheckInResult.Updated -> null
                else -> "Ngày này không nằm trong khoảng được phép tích."
            }
            load(msg)
        }
    }

    fun saveTask(editingId: String?, form: TaskFormData) {
        viewModelScope.launch {
            val c = clock()
            val r = runCatching {
                if (editingId == null) {
                    repo.createTask(form.name, form.category, form.hour, form.minute, form.repeatDaysMask, c.today, c.nowMillis)
                    if (!form.enabled) {
                        // Việc mới luôn bật; nếu người dùng muốn tắt ngay thì tắt sau khi tạo
                        val created = repo.getManageTasks().lastOrNull()
                        if (created != null) repo.setTaskEnabled(created.id, false, c.today, c.nowMillis)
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
            val summary = repo.getProgressSummary(c.today, c.nowMillis)
            MainUiState(
                loading = false,
                today = c.today,
                summary = summary,
                items = repo.getDayItems(c.today),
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
