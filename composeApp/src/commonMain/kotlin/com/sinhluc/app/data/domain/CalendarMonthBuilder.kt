package com.sinhluc.app.data.domain

import com.sinhluc.app.data.db.MaterializedDayEntity
import com.sinhluc.app.data.db.TaskLogEntity
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

data class YearMonthKey(
    val year: Int,
    val monthNumber: Int
) : Comparable<YearMonthKey> {

    init {
        require(monthNumber in 1..12) { "monthNumber must be in 1..12" }
    }

    fun previousMonth(): YearMonthKey {
        return if (monthNumber == 1) {
            YearMonthKey(year - 1, 12)
        } else {
            YearMonthKey(year, monthNumber - 1)
        }
    }

    fun nextMonth(): YearMonthKey {
        return if (monthNumber == 12) {
            YearMonthKey(year + 1, 1)
        } else {
            YearMonthKey(year, monthNumber + 1)
        }
    }

    fun firstDay(): LocalDate = LocalDate(year, monthNumber, 1)

    fun formatTitleVi(): String = "Tháng ${monthNumber.toString().padStart(2, '0')}/$year"

    override fun compareTo(other: YearMonthKey): Int {
        val y = year.compareTo(other.year)
        return if (y != 0) y else monthNumber.compareTo(other.monthNumber)
    }

    companion object {
        fun fromDate(date: LocalDate): YearMonthKey =
            YearMonthKey(date.year, date.monthNumber)
    }
}

data class CalendarDayCell(
    val date: LocalDate,
    val dayOfMonth: Int,
    val isToday: Boolean,
    val evaluation: DayEvaluation
)

data class CalendarMonthData(
    val yearMonth: YearMonthKey,
    val trackingStartDate: LocalDate,
    val today: LocalDate,
    /** Lưới các tuần trong tháng; mỗi hàng luôn gồm đúng 7 cột từ Thứ Hai (0) đến Chủ Nhật (6). */
    val weeks: List<List<CalendarDayCell?>>
) {
    val days: List<CalendarDayCell>
        get() = weeks.flatten().filterNotNull()
}

/**
 * Dựng lưới lịch tháng (tuần bắt đầu từ Thứ Hai) bằng cách gọi lại trực tiếp
 * `ProgressCalculator.evaluateDay` — không viết công thức tính điểm thứ hai.
 */
object CalendarMonthBuilder {

    fun buildMonth(
        yearMonth: YearMonthKey,
        trackingStartDate: LocalDate,
        today: LocalDate,
        allActiveLogs: List<TaskLogEntity>,
        materializedDays: List<MaterializedDayEntity>
    ): CalendarMonthData {
        val firstOfMonth = yearMonth.firstDay()
        val firstOfNextMonth = yearMonth.nextMonth().firstDay()

        val logsByDate = allActiveLogs
            .filter { it.deletedAt == null }
            .groupBy { it.date }
        val materializedByDate = materializedDays.associateBy { it.date }

        val leadingBlanks = firstOfMonth.dayOfWeek.isoDayNumber - 1 // T2 = 0 .. CN = 6
        val flatCells = mutableListOf<CalendarDayCell?>()
        repeat(leadingBlanks) {
            flatCells += null
        }

        var cursor = firstOfMonth
        while (cursor < firstOfNextMonth) {
            val key = cursor.toString()
            val evaluation = ProgressCalculator.evaluateDay(
                date = cursor,
                trackingStartDate = trackingStartDate,
                today = today,
                activeLogsForDay = logsByDate[key].orEmpty(),
                materializedDay = materializedByDate[key]
            )
            flatCells += CalendarDayCell(
                date = cursor,
                dayOfMonth = cursor.dayOfMonth,
                isToday = cursor == today,
                evaluation = evaluation
            )
            cursor = cursor.plus(1, DateTimeUnit.DAY)
        }

        while (flatCells.size % 7 != 0) {
            flatCells += null
        }

        val weeks = flatCells.chunked(7)
        return CalendarMonthData(
            yearMonth = yearMonth,
            trackingStartDate = trackingStartDate,
            today = today,
            weeks = weeks
        )
    }
}
