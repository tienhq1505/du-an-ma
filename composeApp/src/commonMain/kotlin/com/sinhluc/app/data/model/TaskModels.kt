package com.sinhluc.app.data.model

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
fun generateUuid(): String = Uuid.random().toString()

enum class TaskCategory(val code: String, val labelVi: String) {
    HEALTH("HEALTH", "Sức khoẻ"),
    PERSONAL("PERSONAL", "Cá nhân"),
    WORK("WORK", "Công việc");

    companion object {
        fun fromCode(code: String): TaskCategory =
            entries.firstOrNull { it.code == code } ?: HEALTH
    }
}

object RepeatDays {
    const val MONDAY = 1 shl 0
    const val TUESDAY = 1 shl 1
    const val WEDNESDAY = 1 shl 2
    const val THURSDAY = 1 shl 3
    const val FRIDAY = 1 shl 4
    const val SATURDAY = 1 shl 5
    const val SUNDAY = 1 shl 6
    const val EVERY_DAY = 0b1111111 // 127

    fun bitFor(dayOfWeek: DayOfWeek): Int = 1 shl (dayOfWeek.isoDayNumber - 1)

    fun isScheduledOn(mask: Int, date: LocalDate): Boolean {
        return (mask and bitFor(date.dayOfWeek)) != 0
    }

    fun isScheduledOn(mask: Int, dayOfWeek: DayOfWeek): Boolean {
        return (mask and bitFor(dayOfWeek)) != 0
    }

    fun formatShortVi(mask: Int): String {
        if (mask == EVERY_DAY) return "Hằng ngày"
        if (mask == 0) return "Không lặp"
        val labels = listOf(
            MONDAY to "T2",
            TUESDAY to "T3",
            WEDNESDAY to "T4",
            THURSDAY to "T5",
            FRIDAY to "T6",
            SATURDAY to "T7",
            SUNDAY to "CN"
        )
        return labels.filter { (bit, _) -> (mask and bit) != 0 }
            .joinToString(", ") { it.second }
    }
}

data class DefaultTaskSpec(
    val name: String,
    val hour: Int,
    val minute: Int,
    val sortOrder: Int,
    val alarmSlotId: Int
)

object DefaultTasks {
    const val FIRST_ALARM_SLOT_ID = 10_001

    val specs: List<DefaultTaskSpec> = listOf(
        DefaultTaskSpec("Dậy trước 06:30", 6, 0, 0, 10_001),
        DefaultTaskSpec("Đi bộ 10 phút sau ăn tối", 18, 35, 1, 10_002),
        DefaultTaskSpec("Tắt máy tính lúc 23:00", 22, 45, 2, 10_003),
        DefaultTaskSpec("Lên giường trước 23:30", 23, 15, 3, 10_004)
    )
}
