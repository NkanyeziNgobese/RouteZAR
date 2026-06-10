package com.example.routezar

import java.util.Calendar
import java.util.stream.Stream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

class ForecastingParameterizedTest {

    // ── findNextPayday — months not yet covered by ForecastingTest ────────────
    //
    // 2026 payday map (25th day-of-week → observed payday):
    //   Jan Sun→Fri 23, Feb Wed→25, Mar Wed→25, Apr Sat→Fri 24 (in ForecastingTest),
    //   May Mon→25 (in ForecastingTest), Jun Thu→25, Jul Sat→Fri 24, Aug Tue→25 (in ForecastingTest),
    //   Sep Fri→25, Oct Sun→Fri 23 (in ForecastingTest), Nov Wed→25, Dec Fri→25

    data class PaydayCase(
        val label: String,
        val todayYear: Int, val todayMonth: Int, val todayDay: Int,
        val expectedYear: Int, val expectedMonth: Int, val expectedDay: Int
    ) {
        override fun toString() = label
    }

    data class ForecastCostCase(
        val label: String,
        val todayYear: Int, val todayMonth: Int, val todayDay: Int,
        val balance: Int,
        val expectedWorkdays: Int,
        val expectedProjectedCost: Int
    ) {
        override fun toString() = label
    }

    companion object {
        @JvmStatic
        fun paydayCases(): Stream<PaydayCase> = Stream.of(
            // Jan 25 = Sunday → observed Fri Jan 23
            PaydayCase("Jan: before observed Fri payday", 2026, 1, 20, 2026, 1, 23),
            PaydayCase("Jan: on observed Fri payday, rolls to Feb 25 (Wed)", 2026, 1, 23, 2026, 2, 25),
            // Feb 25 = Wednesday → no shift
            PaydayCase("Feb: before weekday 25th", 2026, 2, 20, 2026, 2, 25),
            PaydayCase("Feb: on payday, rolls to Mar 25 (Wed)", 2026, 2, 25, 2026, 3, 25),
            // Mar 25 = Wednesday → no shift
            PaydayCase("Mar: before weekday 25th", 2026, 3, 20, 2026, 3, 25),
            // Jun 25 = Thursday → no shift
            PaydayCase("Jun: before weekday 25th", 2026, 6, 20, 2026, 6, 25),
            PaydayCase("Jun: on payday, rolls to Jul 24 (Sat 25 → Fri 24)", 2026, 6, 25, 2026, 7, 24),
            // Jul 25 = Saturday → observed Fri Jul 24
            PaydayCase("Jul: before observed Fri payday", 2026, 7, 20, 2026, 7, 24),
            PaydayCase("Jul: on observed Fri payday, rolls to Aug 25 (Tue)", 2026, 7, 24, 2026, 8, 25),
            // Sep 25 = Friday → no shift
            PaydayCase("Sep: before weekday 25th", 2026, 9, 20, 2026, 9, 25),
            PaydayCase("Sep: on payday, rolls to Oct 23 (Sun 25 → Fri 23)", 2026, 9, 25, 2026, 10, 23),
            // Nov 25 = Wednesday → no shift
            PaydayCase("Nov: before weekday 25th", 2026, 11, 20, 2026, 11, 25),
            PaydayCase("Nov: on payday, rolls to Dec 25 (Fri)", 2026, 11, 25, 2026, 12, 25),
            // Dec 25 = Friday → no shift
            PaydayCase("Dec: before weekday 25th", 2026, 12, 20, 2026, 12, 25)
        )

        @JvmStatic
        fun forecastCostCases(): Stream<ForecastCostCase> = Stream.of(
            // Jun 19 (Fri) → payday Jun 25 (Thu): Mon-Thu = 4 workdays, 4×88=352
            ForecastCostCase("Jun: 4 workdays to payday", 2026, 6, 19, 500, 4, 352),
            // Nov 20 (Fri) → payday Nov 25 (Wed): Mon-Wed = 3 workdays, 3×88=264
            ForecastCostCase("Nov: 3 workdays to payday", 2026, 11, 20, 500, 3, 264),
            // Dec 20 (Sun) → payday Dec 25 (Fri): loop is exclusive of payday,
            // so counts Dec 20 (skip Sun), 21 Mon, 22 Tue, 23 Wed, 24 Thu = 4 workdays
            ForecastCostCase("Dec: 4 workdays to payday (payday excluded)", 2026, 12, 20, 500, 4, 352)
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("paydayCases")
    fun findNextPayday_allMonths2026(case: PaydayCase) {
        val today = calendarOf(case.todayYear, case.todayMonth, case.todayDay)
        val result = PaydayForecasting.findNextPayday(today)
        requireNotNull(result)
        assertEquals(case.expectedYear, result.get(Calendar.YEAR), "year")
        assertEquals(case.expectedMonth - 1, result.get(Calendar.MONTH), "month")
        assertEquals(case.expectedDay, result.get(Calendar.DAY_OF_MONTH), "day")
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("forecastCostCases")
    fun calculateForecast_projectedCostScalesWithWorkdays(case: ForecastCostCase) {
        val result = PaydayForecasting.calculateForecast(
            balance = case.balance,
            fareSettings = FareSettings.default(),
            today = calendarOf(case.todayYear, case.todayMonth, case.todayDay)
        )
        assertEquals(case.expectedWorkdays, result.remainingWorkdays, "workdays for: ${case.label}")
        assertEquals(case.expectedProjectedCost, result.projectedCommuteCost, "cost for: ${case.label}")
        assertEquals(case.expectedWorkdays, result.workdayDates.size, "workdayDates.size for: ${case.label}")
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
}
