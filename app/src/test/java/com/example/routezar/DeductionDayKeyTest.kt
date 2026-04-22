package com.example.routezar

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeductionDayKeyTest {
    @Test
    fun from_usesIsoLocalDateFormat() {
        assertEquals("2026-04-22", DeductionDayKey.from(LocalDate.of(2026, 4, 22)))
    }

    @Test
    fun isWeekend_matchesSaturdayAndSunday() {
        assertFalse(DeductionDayKey.isWeekend(LocalDate.of(2026, 4, 22)))
        assertTrue(DeductionDayKey.isWeekend(LocalDate.of(2026, 4, 25)))
        assertTrue(DeductionDayKey.isWeekend(LocalDate.of(2026, 4, 26)))
    }
}
