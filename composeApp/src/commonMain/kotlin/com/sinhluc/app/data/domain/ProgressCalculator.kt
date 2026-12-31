package com.sinhluc.app.data.domain

import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.TaskLogEntity
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

enum class DayStatus {
    /** Đạt từ 75% số việc được giao trong ngày (ví dụ >= 3/4 việc). */
    GOOD_DAY,

    /** Có hoàn thành > 0 việc nhưng chưa đạt 75%. */
    PARTIAL_DAY,

    /** 0 việc hoàn thành, hoặc ngày thiếu dữ liệu nằm trong khoảng theo dõi. */
    ZERO_DAY,

    /** Ngày đã được chốt là không có việc nào được lên lịch (scheduledCount == 0). */
    REST_DAY,

    /** Ngày trước trackingStartDate hoặc ngày tương lai (> today). */
    OUT_OF_RANGE
}

data class DayEvaluation(
    val date: LocalDate,
    val completedCount: Int,
    val totalCount: Int,
    val status: DayStatus,
    val isEditable: Boolean
) {
    val completionRatio: Float
        get() = if (totalCount > 0) completedCount.toFloat() / totalCount.toFloat() else 0f

    val isGoodDay: Boolean
        get() = status == DayStatus.GOOD_DAY
}

data class ProgressSummary(
    val trackingStartDate: LocalDate,
    val today: LocalDate,
    val todayEvaluation: DayEvaluation,
    val totalGoodDays: Int,
    val currentStreak: Int,
    val currentWeekGoodDays: Int,
    val weeklyGoalGoodDays: Int = WEEKLY_GOOD_DAYS_TARGET
) {
    companion object {
        const val WEEKLY_GOOD_DAYS_TARGET = 5
    }
}

object ProgressCalculator {

    /**
     * Ngày tốt: hoàn thành từ 75% trở lên (done / total >= 3 / 4).
     * Dùng phép nhân số nguyên để không bao giờ gặp sai số dấu phẩy động.
     */
    fun isGoodDay(completedCount: Int, totalCount: Int): Boolean {
        return totalCount > 0 && completedCount * 4 >= totalCount * 3
    }

    /**
     * Đánh giá trạng thái một ngày bất kỳ.
     * - Chỉ cho phép tích bù (isEditable = true) trong đoạn `trackingStartDate..today`.
     * - "Ngày nghỉ" (REST_DAY) CHỈ là ngày không có dòng TaskLog active VÀ đã chốt materializedDay.scheduledCount == 0.
     * - Ngày thiếu dữ liệu (không có TaskLog active và không phải REST_DAY) trong `trackingStartDate..today`
     *   được tính là 0 việc xong (ZERO_DAY), làm ngắt chuỗi.
     */
    fun evaluateDay(
        date: LocalDate,
        trackingStartDate: LocalDate,
        today: LocalDate,
        activeLogsForDay: List<TaskLogEntity>,
        materializedDay: MaterializedDayEntity?
    ): DayEvaluation {
        if (date < trackingStartDate || date > today) {
            return DayEvaluation(
                date = date,
                completedCount = 0,
                totalCount = 0,
                status = DayStatus.OUT_OF_RANGE,
                isEditable = false
            )
        }

        if (activeLogsForDay.isNotEmpty()) {
            val total = activeLogsForDay.size
            val done = activeLogsForDay.count { it.isCompleted }
            val status = when {
                isGoodDay(done, total) -> DayStatus.GOOD_DAY
                done > 0 -> DayStatus.PARTIAL_DAY
                else -> DayStatus.ZERO_DAY
            }
            return DayEvaluation(
                date = date,
                completedCount = done,
                totalCount = total,
                status = status,
                isEditable = true
            )
        }

        if (materializedDay != null && materializedDay.scheduledCount == 0) {
            return DayEvaluation(
                date = date,
                completedCount = 0,
                totalCount = 0,
                status = DayStatus.REST_DAY,
                isEditable = true
            )
        }

        // Ngày thiếu dữ liệu trong khoảng theo dõi -> tính là 0 việc xong
        return DayEvaluation(
            date = date,
            completedCount = 0,
            totalCount = 0,
            status = DayStatus.ZERO_DAY,
            isEditable = true
        )
    }

    fun calculateSummary(
        trackingStartDate: LocalDate,
        today: LocalDate,
        allActiveLogs: List<TaskLogEntity>,
        materializedDays: List<MaterializedDayEntity>
    ): ProgressSummary {
        val logsByDate = allActiveLogs
            .filter { it.deletedAt == null }
            .groupBy { it.date }
        val materializedByDate = materializedDays.associateBy { it.date }

        fun eval(d: LocalDate): DayEvaluation {
            val key = d.toString()
            return evaluateDay(
                date = d,
                trackingStartDate = trackingStartDate,
                today = today,
                activeLogsForDay = logsByDate[key].orEmpty(),
                materializedDay = materializedByDate[key]
            )
        }

        val todayEval = eval(today)

        var totalGood = 0
        if (trackingStartDate <= today) {
            var d = trackingStartDate
            while (d <= today) {
                if (eval(d).isGoodDay) {
                    totalGood++
                }
                d = d.plus(1, DateTimeUnit.DAY)
            }
        }

        // Tuần hiện tại: Thứ Hai (isoDayNumber = 1) đến Chủ Nhật (isoDayNumber = 7)
        val mondayOffset = today.dayOfWeek.isoDayNumber - 1
        val weekMonday = today.minus(mondayOffset, DateTimeUnit.DAY)
        val weekSunday = weekMonday.plus(6, DateTimeUnit.DAY)
        var weekGood = 0
        var wd = weekMonday
        while (wd <= weekSunday) {
            if (wd in trackingStartDate..today && eval(wd).isGoodDay) {
                weekGood++
            }
            wd = wd.plus(1, DateTimeUnit.DAY)
        }

        // Chuỗi ngày tốt hiện tại:
        // - Nếu hôm nay đã đạt GOOD_DAY: tính từ today lùi về trước.
        // - Nếu hôm nay chưa đạt GOOD_DAY (ngày chưa kết thúc hoặc là ngày nghỉ): tính lùi từ hôm qua.
        // - Ngày nghỉ (REST_DAY) không cộng thêm chuỗi nhưng không làm đứt chuỗi.
        // - Ngày thiếu dữ liệu / ZERO_DAY / PARTIAL_DAY làm đứt chuỗi ngay lập tức.
        var streak = 0
        var cursor = if (todayEval.status == DayStatus.GOOD_DAY) {
            today
        } else {
            today.minus(1, DateTimeUnit.DAY)
        }
        while (cursor >= trackingStartDate) {
            when (eval(cursor).status) {
                DayStatus.GOOD_DAY -> {
                    streak++
                    cursor = cursor.minus(1, DateTimeUnit.DAY)
                }
                DayStatus.REST_DAY -> {
                    cursor = cursor.minus(1, DateTimeUnit.DAY)
                }
                DayStatus.PARTIAL_DAY,
                DayStatus.ZERO_DAY,
                DayStatus.OUT_OF_RANGE -> break
            }
        }

        return ProgressSummary(
            trackingStartDate = trackingStartDate,
            today = today,
            todayEvaluation = todayEval,
            totalGoodDays = totalGood,
            currentStreak = streak,
            currentWeekGoodDays = weekGood
        )
    }
}
