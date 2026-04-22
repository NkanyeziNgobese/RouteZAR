package com.example.routezar

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastingTest {
    @Test
    fun findNextPayday_weekday25_returnsThe25th() {
        val beforePayday = calendarOf(2026, 8, 20)
        val onPayday = calendarOf(2026, 8, 25)

        assertCalendarDate(
            year = 2026,
            month = 8,
            day = 25,
            actual = PaydayForecasting.findNextPayday(beforePayday)
        )
        assertCalendarDate(
            year = 2026,
            month = 8,
            day = 25,
            actual = PaydayForecasting.findNextPayday(onPayday)
        )
    }

    @Test
    fun findNextPayday_when25thIsSaturday_usesPreviousFriday() {
        val beforeObservedPayday = calendarOf(2026, 4, 22)

        assertCalendarDate(
            year = 2026,
            month = 4,
            day = 24,
            actual = PaydayForecasting.findNextPayday(beforeObservedPayday)
        )
    }

    @Test
    fun findNextPayday_when25thIsSunday_usesPreviousFriday() {
        val beforeObservedPayday = calendarOf(2026, 10, 20)

        assertCalendarDate(
            year = 2026,
            month = 10,
            day = 23,
            actual = PaydayForecasting.findNextPayday(beforeObservedPayday)
        )
    }

    @Test
    fun findNextPayday_afterObservedWeekendPayday_returnsNextMonthPayday() {
        val afterObservedPayday = calendarOf(2026, 4, 25)

        assertCalendarDate(
            year = 2026,
            month = 5,
            day = 25,
            actual = PaydayForecasting.findNextPayday(afterObservedPayday)
        )
    }

    @Test
    fun countRemainingWorkdays_countsWeekdaysOnlyUntilObservedPayday() {
        val beforeObservedPayday = calendarOf(2026, 4, 22)
        val observedPayday = calendarOf(2026, 4, 24)
        val afterPayday = calendarOf(2026, 4, 27)
        val nextMonthPayday = calendarOf(2026, 5, 25)

        assertEquals(2, PaydayForecasting.countRemainingWorkdays(beforeObservedPayday, observedPayday))
        assertEquals(20, PaydayForecasting.countRemainingWorkdays(afterPayday, nextMonthPayday))
    }

    @Test
    fun calculateForecast_usesObservedPaydayForWeekend25th() {
        val forecast = PaydayForecasting.calculateForecast(
            balance = 150,
            fareSettings = FareSettings.default(),
            today = calendarOf(2026, 4, 22)
        )

        assertCalendarDate(2026, 4, 24, forecast.observedPayday)
        assertEquals(2, forecast.remainingWorkdays)
        assertEquals(176, forecast.projectedCommuteCost)
        assertFalse(forecast.isBalanceSufficient)
        assertEquals(26, forecast.shortfallAmount)
        assertEquals(26, forecast.requiredTopUpAmount)
        assertCalendarDate(2026, 4, 23, forecast.runOutDate)
    }

    @Test
    fun estimateRunOutDate_skipsWeekendAndReturnsNextWorkday() {
        val runOutDate = PaydayForecasting.estimateRunOutDate(
            balance = 100,
            dailyCommuteCost = FareSettings.default().totalDailyDeduction,
            today = calendarOf(2026, 5, 1),
            payday = calendarOf(2026, 5, 25)
        )

        assertCalendarDate(2026, 5, 4, runOutDate)
    }

    @Test
    fun calculateForecast_returnsCoveredStateWhenBalanceIsEnough() {
        val forecast = PaydayForecasting.calculateForecast(
            balance = 2000,
            fareSettings = FareSettings.default(),
            today = calendarOf(2026, 4, 27)
        )

        assertCalendarDate(2026, 5, 25, forecast.observedPayday)
        assertEquals(20, forecast.remainingWorkdays)
        assertEquals(1760, forecast.projectedCommuteCost)
        assertTrue(forecast.isBalanceSufficient)
        assertEquals(0, forecast.shortfallAmount)
        assertEquals(0, forecast.requiredTopUpAmount)
        assertNull(forecast.runOutDate)
    }

    private fun calendarOf(year: Int, month: Int, day: Int): Calendar = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, day)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun assertCalendarDate(
        year: Int,
        month: Int,
        day: Int,
        actual: Calendar?
    ) {
        requireNotNull(actual)
        assertEquals(year, actual.get(Calendar.YEAR))
        assertEquals(month - 1, actual.get(Calendar.MONTH))
        assertEquals(day, actual.get(Calendar.DAY_OF_MONTH))
    }
}
