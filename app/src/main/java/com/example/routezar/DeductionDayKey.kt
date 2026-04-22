package com.example.routezar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object DeductionDayKey {
    private val formatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun today(): String = from(LocalDate.now())

    fun from(date: LocalDate): String = date.format(formatter)

    fun isWeekend(date: LocalDate): Boolean = when (date.dayOfWeek) {
        DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> true
        else -> false
    }
}
