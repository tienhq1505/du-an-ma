package com.sinhluc.app.data.backup

import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.TaskEntity
import com.sinhluc.app.data.db.TaskLogEntity
import com.sinhluc.app.data.model.DefaultTasks
import com.sinhluc.app.data.model.RepeatDays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

@Serializable
data class FullBackupPayload(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val appId: String = EXPECTED_APP_ID,
    val exportedAtMillis: Long,
    val trackingStartDate: String,
    val tasks: List<TaskEntity>,
    val taskLogs: List<TaskLogEntity>,
    val materializedDays: List<MaterializedDayEntity> = emptyList()
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
        const val EXPECTED_APP_ID = "com.sinhluc.app"
    }
}

data class FullBackupPreview(
    val payload: FullBackupPayload,
    val parsedTrackingStartDate: LocalDate,
    val activeTaskCount: Int,
    val disabledOrDeletedTaskCount: Int,
    val activeLogCount: Int,
    val minLogDate: LocalDate?,
    val maxLogDate: LocalDate?
)

data class ValidatedWebImportPayload(
    val names: List<String>,
    val days: Map<LocalDate, List<Boolean>>,
    val minDate: LocalDate,
    val maxDate: LocalDate
)

sealed interface WebTaskMatchPlan {
    val webIndex: Int
    val webName: String

    data class MatchExisting(
        override val webIndex: Int,
        override val webName: String,
        val existingTaskId: String,
        val existingTaskName: String
    ) : WebTaskMatchPlan

    data class RenameDefault(
        override val webIndex: Int,
        override val webName: String,
        val existingTaskId: String,
        val oldDefaultName: String
    ) : WebTaskMatchPlan

    data class CreateNew(
        override val webIndex: Int,
        override val webName: String,
        val reminderHour: Int,
        val reminderMinute: Int
    ) : WebTaskMatchPlan
}

data class WebImportPreview(
    val payload: ValidatedWebImportPayload,
    val matchPlans: List<WebTaskMatchPlan>,
    val effectiveStartDate: LocalDate,
    val effectiveEndDate: LocalDate,
    val totalSpanDays: Int,
    val daysInFileCount: Int,
    val missingGapDaysCount: Int,
    val overlappingExistingDaysCount: Int
)

sealed interface ValidationOutcome<out T> {
    data class Valid<T>(val value: T) : ValidationOutcome<T>
    data class Invalid(val reasonVi: String) : ValidationOutcome<Nothing>
}

object BackupJsonCodec {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    private val strictDecodeJson = Json {
        ignoreUnknownKeys = false
    }

    private val validCategoryCodes = setOf("HEALTH", "PERSONAL", "WORK")

    fun encodeFullBackup(payload: FullBackupPayload): String {
        return prettyJson.encodeToString(payload)
    }

    /**
     * Kiểm tra toàn bộ file sao lưu JSON trước khi cho phép xem trước hoặc khôi phục.
     * Bất kỳ lỗi cú pháp, sai phiên bản, sai khóa ngoại, trùng khóa hoặc ngày tương lai đều bị từ chối.
     */
    fun validateFullBackup(
        rawJson: String,
        today: LocalDate
    ): ValidationOutcome<FullBackupPreview> {
        if (rawJson.isBlank()) {
            return ValidationOutcome.Invalid("Nội dung file sao lưu đang trống.")
        }

        val payload = try {
            strictDecodeJson.decodeFromString<FullBackupPayload>(rawJson)
        } catch (e: Throwable) {
            return ValidationOutcome.Invalid("File JSON không đúng cấu trúc sao lưu Sinh Lực: ${e.message?.take(120)}")
        }

        if (payload.appId != FullBackupPayload.EXPECTED_APP_ID) {
            return ValidationOutcome.Invalid("Mã ứng dụng trong file không khớp (${payload.appId}).")
        }
        if (payload.formatVersion != FullBackupPayload.CURRENT_FORMAT_VERSION) {
            return ValidationOutcome.Invalid("Phiên bản định dạng sao lưu không hỗ trợ (${payload.formatVersion}).")
        }
        if (payload.exportedAtMillis <= 0L) {
            return ValidationOutcome.Invalid("Thời điểm xuất sao lưu không hợp lệ.")
        }

        val parsedTrackingStart = runCatching { LocalDate.parse(payload.trackingStartDate) }.getOrNull()
            ?: return ValidationOutcome.Invalid("Ngày bắt đầu theo dõi '${payload.trackingStartDate}' không đúng định dạng YYYY-MM-DD.")
        if (parsedTrackingStart > today) {
            return ValidationOutcome.Invalid("Ngày bắt đầu theo dõi ($parsedTrackingStart) không được lớn hơn hôm nay ($today).")
        }

        if (payload.tasks.isEmpty()) {
            return ValidationOutcome.Invalid("File sao lưu không có đầu việc nào.")
        }

        val seenTaskIds = HashSet<String>()
        val seenSlotIds = HashSet<Int>()
        for (task in payload.tasks) {
            if (task.id.isBlank()) {
                return ValidationOutcome.Invalid("Phát hiện đầu việc có mã ID rỗng.")
            }
            if (!seenTaskIds.add(task.id)) {
                return ValidationOutcome.Invalid("Phát hiện mã việc bị trùng lặp: ${task.id}.")
            }
            if (task.alarmSlotId <= 0) {
                return ValidationOutcome.Invalid("Mã báo thức của việc '${task.name}' không hợp lệ (${task.alarmSlotId}).")
            }
            if (!seenSlotIds.add(task.alarmSlotId)) {
                return ValidationOutcome.Invalid("Mã kênh báo thức bị trùng lặp (${task.alarmSlotId}).")
            }
            if (task.name.isBlank()) {
                return ValidationOutcome.Invalid("Phát hiện đầu việc có tên để trống.")
            }
            if (task.category !in validCategoryCodes) {
                return ValidationOutcome.Invalid("Nhóm việc '${task.category}' không hợp lệ.")
            }
            if (task.reminderHour !in 0..23 || task.reminderMinute !in 0..59) {
                return ValidationOutcome.Invalid("Giờ nhắc của việc '${task.name}' không hợp lệ (${task.reminderHour}:${task.reminderMinute}).")
            }
            if (task.repeatDaysMask !in 0..RepeatDays.EVERY_DAY) {
                return ValidationOutcome.Invalid("Cấu hình ngày lặp của việc '${task.name}' không hợp lệ.")
            }
            if (task.deletedAt == null && task.isEnabled && task.repeatDaysMask == 0) {
                return ValidationOutcome.Invalid("Việc đang bật '${task.name}' phải có ít nhất 1 ngày lặp.")
            }
        }

        val seenLogIds = HashSet<String>()
        val seenTaskDatePairs = HashSet<Pair<String, String>>()
        var minLogDate: LocalDate? = null
        var maxLogDate: LocalDate? = null
        var activeLogCount = 0

        for (log in payload.taskLogs) {
            if (log.id.isBlank()) {
                return ValidationOutcome.Invalid("Phát hiện dòng lịch sử có ID rỗng.")
            }
            if (!seenLogIds.add(log.id)) {
                return ValidationOutcome.Invalid("Phát hiện dòng lịch sử trùng ID: ${log.id}.")
            }
            if (log.taskId !in seenTaskIds) {
                return ValidationOutcome.Invalid("Dòng lịch sử ngày ${log.date} tham chiếu tới mã việc không tồn tại (${log.taskId}).")
            }
            val parsedDate = runCatching { LocalDate.parse(log.date) }.getOrNull()
                ?: return ValidationOutcome.Invalid("Ngày lịch sử '${log.date}' không đúng định dạng YYYY-MM-DD.")
            if (parsedDate > today) {
                return ValidationOutcome.Invalid("File sao lưu chứa dữ liệu của ngày tương lai ($parsedDate > $today).")
            }
            if (!seenTaskDatePairs.add(log.taskId to log.date)) {
                return ValidationOutcome.Invalid("Dữ liệu bị trùng cặp (taskId=${log.taskId}, ngày=${log.date}).")
            }
            if (log.deletedAt == null) {
                activeLogCount++
                if (minLogDate == null || parsedDate < minLogDate) minLogDate = parsedDate
                if (maxLogDate == null || parsedDate > maxLogDate) maxLogDate = parsedDate
            }
        }

        val seenMatDates = HashSet<String>()
        for (mat in payload.materializedDays) {
            val parsedDate = runCatching { LocalDate.parse(mat.date) }.getOrNull()
                ?: return ValidationOutcome.Invalid("Ngày chốt '${mat.date}' không đúng định dạng YYYY-MM-DD.")
            if (parsedDate > today) {
                return ValidationOutcome.Invalid("Ngày chốt '$parsedDate' nằm ở tương lai (> $today).")
            }
            if (mat.scheduledCount < 0) {
                return ValidationOutcome.Invalid("Số lượng việc của ngày ${mat.date} không được âm.")
            }
            if (!seenMatDates.add(mat.date)) {
                return ValidationOutcome.Invalid("Trùng lặp bản ghi chốt ngày ${mat.date}.")
            }
        }

        val effectiveStart = if (minLogDate != null && minLogDate < parsedTrackingStart) {
            minLogDate
        } else {
            parsedTrackingStart
        }

        val activeTaskCount = payload.tasks.count { it.deletedAt == null && it.isEnabled }
        val disabledOrDeleted = payload.tasks.size - activeTaskCount

        return ValidationOutcome.Valid(
            FullBackupPreview(
                payload = payload.copy(trackingStartDate = effectiveStart.toString()),
                parsedTrackingStartDate = effectiveStart,
                activeTaskCount = activeTaskCount,
                disabledOrDeletedTaskCount = disabledOrDeleted,
                activeLogCount = activeLogCount,
                minLogDate = minLogDate,
                maxLogDate = maxLogDate
            )
        )
    }

    /**
     * Kiểm tra nghiêm ngặt định dạng dữ liệu từ bản web:
     * `{"names":[4 tên], "days":{"YYYY-MM-DD":[4 giá trị true/false]}}`
     */
    fun validateWebImportJson(
        rawJson: String,
        today: LocalDate
    ): ValidationOutcome<ValidatedWebImportPayload> {
        if (rawJson.isBlank()) {
            return ValidationOutcome.Invalid("Nội dung JSON bản web đang trống.")
        }

        val rootElement = try {
            Json.parseToJsonElement(rawJson)
        } catch (e: Throwable) {
            return ValidationOutcome.Invalid("JSON không hợp lệ: ${e.message?.take(120)}")
        }

        val rootObj = rootElement as? JsonObject
            ?: return ValidationOutcome.Invalid("Gốc dữ liệu JSON phải là một đối tượng { ... }.")

        val allowedKeys = setOf("names", "days")
        val unknownKeys = rootObj.keys - allowedKeys
        if (unknownKeys.isNotEmpty()) {
            return ValidationOutcome.Invalid("Phát hiện trường lạ không thuộc định dạng bản web: ${unknownKeys.joinToString(", ")}.")
        }

        val namesArray = rootObj["names"] as? JsonArray
            ?: return ValidationOutcome.Invalid("Thiếu mảng 'names' (gồm 4 tên việc).")
        if (namesArray.size != 4) {
            return ValidationOutcome.Invalid("Mảng 'names' của bản web phải có đúng 4 tên việc (hiện có ${namesArray.size}).")
        }

        val names = mutableListOf<String>()
        val seenNormalizedNames = HashSet<String>()
        for ((idx, el) in namesArray.withIndex()) {
            val prim = el as? JsonPrimitive
            if (prim == null || !prim.isString) {
                return ValidationOutcome.Invalid("Phần tử thứ ${idx + 1} trong 'names' phải là chuỗi văn bản.")
            }
            val cleaned = prim.content.trim()
            if (cleaned.isEmpty()) {
                return ValidationOutcome.Invalid("Tên việc thứ ${idx + 1} trong 'names' không được để trống.")
            }
            val norm = normalizeTaskName(cleaned)
            if (!seenNormalizedNames.add(norm)) {
                return ValidationOutcome.Invalid("Tên việc '$cleaned' bị trùng lặp trong mảng 'names'.")
            }
            names += cleaned
        }

        val daysObj = rootObj["days"] as? JsonObject
            ?: return ValidationOutcome.Invalid("Thiếu đối tượng 'days' chứa lịch sử theo ngày.")
        if (daysObj.isEmpty()) {
            return ValidationOutcome.Invalid("Đối tượng 'days' không có ngày dữ liệu nào.")
        }

        val parsedDays = linkedMapOf<LocalDate, List<Boolean>>()
        var minDate: LocalDate? = null
        var maxDate: LocalDate? = null

        for ((dateKey, valueEl) in daysObj.entries) {
            val date = runCatching { LocalDate.parse(dateKey) }.getOrNull()
                ?: return ValidationOutcome.Invalid("Ngày '$dateKey' trong 'days' không đúng định dạng YYYY-MM-DD.")
            if (date > today) {
                return ValidationOutcome.Invalid("Ngày '$dateKey' nằm ở tương lai (> hôm nay $today).")
            }
            if (parsedDays.containsKey(date)) {
                return ValidationOutcome.Invalid("Ngày '$dateKey' bị lặp lại trong 'days'.")
            }

            val boolArray = valueEl as? JsonArray
                ?: return ValidationOutcome.Invalid("Dữ liệu ngày '$dateKey' phải là mảng 4 giá trị true/false.")
            if (boolArray.size != 4) {
                return ValidationOutcome.Invalid("Ngày '$dateKey' phải có đúng 4 giá trị true/false (hiện có ${boolArray.size}).")
            }

            val flags = mutableListOf<Boolean>()
            for ((bIdx, bEl) in boolArray.withIndex()) {
                val prim = bEl as? JsonPrimitive
                if (prim == null || prim.isString || prim.booleanOrNull == null) {
                    return ValidationOutcome.Invalid("Giá trị thứ ${bIdx + 1} của ngày '$dateKey' phải là kiểu boolean true/false.")
                }
                flags += prim.booleanOrNull!!
            }

            parsedDays[date] = flags
            if (minDate == null || date < minDate) minDate = date
            if (maxDate == null || date > maxDate) maxDate = date
        }

        val sortedDays = parsedDays.entries
            .sortedBy { it.key }
            .associate { it.key to it.value }

        return ValidationOutcome.Valid(
            ValidatedWebImportPayload(
                names = names,
                days = sortedDays,
                minDate = minDate!!,
                maxDate = maxDate!!
            )
        )
    }

    /**
     * Lập phương án khớp 4 tên từ bản web với danh sách việc hiện có để người dùng xem trước.
     */
    fun buildWebImportPreview(
        validated: ValidatedWebImportPayload,
        existingNonDeletedTasks: List<TaskEntity>,
        existingActiveLogDates: Set<String>,
        currentTrackingStartDate: LocalDate,
        today: LocalDate
    ): WebImportPreview {
        val plans = arrayOfNulls<WebTaskMatchPlan>(4)
        val claimedTaskIds = HashSet<String>()

        // Bước 1: Ưu tiên khớp chính xác theo tên chuẩn hóa (không phân biệt hoa/thường, khoảng trắng thừa)
        for (i in 0 until 4) {
            val webName = validated.names[i]
            val targetNorm = normalizeTaskName(webName)
            val matched = existingNonDeletedTasks.firstOrNull { task ->
                task.id !in claimedTaskIds && normalizeTaskName(task.name) == targetNorm
            }
            if (matched != null) {
                claimedTaskIds += matched.id
                plans[i] = WebTaskMatchPlan.MatchExisting(
                    webIndex = i,
                    webName = webName,
                    existingTaskId = matched.id,
                    existingTaskName = matched.name
                )
            }
        }

        // Bước 2: Với tên chưa khớp, nếu vị trí mặc định i (0..3) vẫn đang giữ nguyên tên mặc định lúc mới cài -> ánh xạ & đổi tên
        for (i in 0 until 4) {
            if (plans[i] != null) continue
            val webName = validated.names[i]
            val defaultSpec = DefaultTasks.specs[i]
            val defaultCandidate = existingNonDeletedTasks.firstOrNull { task ->
                task.id !in claimedTaskIds &&
                    task.sortOrder == i &&
                    normalizeTaskName(task.name) == normalizeTaskName(defaultSpec.name)
            }
            if (defaultCandidate != null) {
                claimedTaskIds += defaultCandidate.id
                plans[i] = WebTaskMatchPlan.RenameDefault(
                    webIndex = i,
                    webName = webName,
                    existingTaskId = defaultCandidate.id,
                    oldDefaultName = defaultCandidate.name
                )
            } else {
                plans[i] = WebTaskMatchPlan.CreateNew(
                    webIndex = i,
                    webName = webName,
                    reminderHour = defaultSpec.hour,
                    reminderMinute = defaultSpec.minute
                )
            }
        }

        val effectiveStart = minOf(validated.minDate, currentTrackingStartDate)
        val spanStartForGapCount = validated.minDate
        val spanEnd = today

        var totalSpanDays = 0
        var missingGapDays = 0
        var overlappingDays = 0
        var cursor = spanStartForGapCount
        while (cursor <= spanEnd) {
            totalSpanDays++
            if (!validated.days.containsKey(cursor)) {
                missingGapDays++
            } else if (cursor.toString() in existingActiveLogDates) {
                overlappingDays++
            }
            cursor = cursor.plus(1, DateTimeUnit.DAY)
        }

        return WebImportPreview(
            payload = validated,
            matchPlans = plans.filterNotNull(),
            effectiveStartDate = effectiveStart,
            effectiveEndDate = spanEnd,
            totalSpanDays = totalSpanDays,
            daysInFileCount = validated.days.size,
            missingGapDaysCount = missingGapDays,
            overlappingExistingDaysCount = overlappingDays
        )
    }

    fun normalizeTaskName(name: String): String =
        name.trim().replace(Regex("\\s+"), " ").lowercase()
}
