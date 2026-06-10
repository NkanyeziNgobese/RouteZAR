package com.example.routezar

import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class DeductionDayKeyParameterizedTest {

    // ── isWeekend — weekdays across several months ────────────────────────────
    //
    // DeductionDayKeyTest already verifies Apr 22/25/26. These cases extend
    // coverage to weekdays in months throughout 2026.

    @ParameterizedTest(name = "{0} is a weekday")
    @CsvSource(
        "2026-01-19",  // Monday
        "2026-02-11",  // Wednesday
        "2026-03-13",  // Friday
        "2026-06-01",  // Monday
        "2026-07-14",  // Tuesday
        "2026-08-20",  // Thursday
        "2026-11-04",  // Wednesday
        "2026-12-23"   // Wednesday
    )
    fun isWeekend_returnsFalseForWeekdays(dateStr: String) {
        assertFalse(DeductionDayKey.isWeekend(LocalDate.parse(dateStr)), dateStr)
    }

    @ParameterizedTest(name = "{0} is a weekend")
    @CsvSource(
        "2026-01-03",  // Saturday
        "2026-01-04",  // Sunday
        "2026-02-07",  // Saturday
        "2026-03-08",  // Sunday
        "2026-06-06",  // Saturday
        "2026-07-05",  // Sunday
        "2026-11-07",  // Saturday
        "2026-12-27"   // Sunday
    )
    fun isWeekend_returnsTrueForWeekends(dateStr: String) {
        assertTrue(DeductionDayKey.isWeekend(LocalDate.parse(dateStr)), dateStr)
    }

    // ── from — ISO key format for multiple dates ──────────────────────────────

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        "2026-01-01, 2026-01-01",
        "2026-06-10, 2026-06-10",
        "2026-12-25, 2026-12-25",
        "2026-04-05, 2026-04-05"
    )
    fun from_producesIsoKey(dateStr: String, expectedKey: String) {
        assertEquals(expectedKey, DeductionDayKey.from(LocalDate.parse(dateStr)))
    }
}
