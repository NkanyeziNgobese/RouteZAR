package com.example.routezar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransportPreferencesTest {

    private lateinit var context: Context
    private lateinit var transportPrefs: TransportPreferences

    @Before
    fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        transportPrefs = TransportPreferences(context)
        // Full wipe gives each test a deterministic clean slate without fragile manual cleanup.
        transportPrefs.clearAllStateForTesting()
    }

    // ── Balance defaults ──────────────────────────────────────────────────────

    @Test
    fun balance_defaultsToZeroWhenNothingStored() = runBlocking {
        // Regression: default must be 0, not any hardcoded seed value.
        val balance = transportPrefs.balanceFlow.first()
        assertEquals(0, balance)
    }

    // ── Startup safety ────────────────────────────────────────────────────────

    @Test
    fun migrateLegacySkipToday_doesNotAffectBalance() = runBlocking {
        // Regression guard: startup migration must never touch balance.
        transportPrefs.forceSetBalance(750)
        transportPrefs.migrateLegacySkipTodayIfNeeded()
        assertEquals(750, transportPrefs.balanceFlow.first())
    }

    @Test
    fun migrateManualFirstDeductions_enablesManualModeAndDoesNotAffectBalance() = runBlocking {
        transportPrefs.forceSetBalance(750)
        transportPrefs.saveSkipToday(true)

        transportPrefs.migrateManualFirstDeductionsIfNeeded()

        assertEquals(750, transportPrefs.balanceFlow.first())
        assertTrue(transportPrefs.manualFirstDeductionsEnabledFlow.first())
        assertFalse(transportPrefs.skipTodayFlow.first())
    }

    // ── adjustBalance (top-up path) ───────────────────────────────────────────

    @Test
    fun adjustBalance_addsPositiveDeltaToCurrentBalance() = runBlocking {
        transportPrefs.forceSetBalance(300)
        val result = transportPrefs.adjustBalance(200)
        assertEquals(500, result)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun adjustBalance_subtractsNegativeDeltaFromCurrentBalance() = runBlocking {
        transportPrefs.forceSetBalance(300)
        val result = transportPrefs.adjustBalance(-100)
        assertEquals(200, result)
        assertEquals(200, transportPrefs.balanceFlow.first())
    }

    // ── Manual trip path ─────────────────────────────────────────────────────

    @Test
    fun recordManualTrip_subtractsAmountFromBalance() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val trip = ManualTripRecord(
            id = "t1",
            type = ManualTripType.TAXI,
            amount = 44,
            timestampMillis = 1000L
        )
        val result = transportPrefs.recordManualTrip(trip)
        assertEquals(456, result)
        assertEquals(456, transportPrefs.balanceFlow.first())
        val historyEntry = transportPrefs.manualTripsFlow.first().single()
        assertEquals("t1", historyEntry.id)
        assertEquals(ManualTripHistorySource.ONCE_OFF, historyEntry.source)
        assertEquals(ManualTripType.TAXI, historyEntry.type)
        assertEquals(456, historyEntry.balanceAfter)
    }

    @Test
    fun setCalendarDayUnavailable_persistsAcrossInstancesAndCanBeRemoved() = runBlocking {
        val workday = LocalDate.of(2026, 4, 22)
        val workdayKey = DeductionDayKey.from(workday)

        transportPrefs.setCalendarDayUnavailable(workday, true)

        assertEquals(setOf(workdayKey), transportPrefs.unavailableCalendarDatesFlow.first())

        val reloadedPrefs = TransportPreferences(context)
        assertEquals(setOf(workdayKey), reloadedPrefs.unavailableCalendarDatesFlow.first())

        reloadedPrefs.setCalendarDayUnavailable(workday, false)

        assertTrue(transportPrefs.unavailableCalendarDatesFlow.first().isEmpty())
    }

    @Test
    fun setCalendarDayUnavailable_doesNotAffectBalance() = runBlocking {
        transportPrefs.forceSetBalance(750)

        transportPrefs.setCalendarDayUnavailable(LocalDate.of(2026, 4, 22), true)

        assertEquals(750, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recordManualTrip_preservesPlannedServiceDateKey() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val plannedDate = LocalDate.of(2026, 6, 1)
        val trip = ManualTripRecord(
            id = "planned-trip",
            type = ManualTripType.UBER,
            amount = 75,
            note = "Future ride",
            timestampMillis = 1000L,
            serviceDateKey = DeductionDayKey.from(plannedDate)
        )

        val updatedBalance = transportPrefs.recordManualTrip(trip)

        assertEquals(425, updatedBalance)
        val historyEntry = transportPrefs.manualTripsFlow.first().single()
        assertEquals("planned-trip", historyEntry.id)
        assertEquals(ManualTripHistorySource.ONCE_OFF, historyEntry.source)
        assertEquals("2026-06-01", historyEntry.serviceDateKey)
        assertEquals(425, historyEntry.balanceAfter)
    }

    @Test
    fun recordManualTrip_onNonWorkdayDate_doesNotTouchManualCommuteState() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val saturday = LocalDate.of(2026, 5, 30)
        val saturdayKey = DeductionDayKey.from(saturday)
        val trip = ManualTripRecord(
            id = "weekend-trip",
            type = ManualTripType.UBER,
            amount = 90,
            note = "Saturday outing",
            timestampMillis = 1000L,
            serviceDateKey = saturdayKey
        )

        val updatedBalance = transportPrefs.recordManualTrip(trip)

        // Only the trip amount is deducted; no Morning/Evening commute state is implied.
        assertEquals(410, updatedBalance)
        assertEquals(410, transportPrefs.balanceFlow.first())
        assertEquals(saturdayKey, transportPrefs.manualTripsFlow.first().single().serviceDateKey)
        assertEquals("", transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.MORNING).first())
        assertEquals(0, transportPrefs.manualCommuteDeductionAmountFlow(TripPeriod.MORNING).first())
        assertEquals("", transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.EVENING).first())
        assertEquals(0, transportPrefs.manualCommuteDeductionAmountFlow(TripPeriod.EVENING).first())
        assertEquals("", transportPrefs.lastDeductionDateFlow(TripPeriod.MORNING).first())
        assertEquals("", transportPrefs.lastDeductionDateFlow(TripPeriod.EVENING).first())
    }

    @Test
    fun reverseManualTrip_restoresBalanceAndRemovesTrip() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val tripId = UUID.randomUUID().toString()
        val trip = ManualTripRecord(
            id = tripId,
            type = ManualTripType.UBER,
            amount = 150,
            note = "Test trip",
            timestampMillis = System.currentTimeMillis()
        )

        val balanceAfterTrip = transportPrefs.recordManualTrip(trip)
        assertEquals(350, balanceAfterTrip)
        assertEquals(1, transportPrefs.manualTripsFlow.first().size)

        val balanceAfterReverse = transportPrefs.reverseManualTrip(tripId)
        assertEquals(500, balanceAfterReverse)
        assertTrue(transportPrefs.manualTripsFlow.first().isEmpty())
    }

    @Test
    fun manualCommuteDeduction_subtractsConfiguredPeriodFareAndPersistsDate() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        val result = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING, weekday)

        assertTrue(result.didDeduct)
        assertEquals(44, result.amount)
        assertEquals(456, result.updatedBalance)
        assertEquals(456, transportPrefs.balanceFlow.first())
        assertEquals(
            DeductionDayKey.from(weekday),
            transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.MORNING).first()
        )
        assertEquals(44, transportPrefs.manualCommuteDeductionAmountFlow(TripPeriod.MORNING).first())
        val historyEntry = transportPrefs.manualTripsFlow.first().single()
        assertEquals(ManualTripHistorySource.MORNING_COMMUTE, historyEntry.source)
        assertEquals(44, historyEntry.amount)
        assertEquals(DeductionDayKey.from(weekday), historyEntry.serviceDateKey)
        assertEquals(456, historyEntry.balanceAfter)
        assertTrue(transportPrefs.manualFirstDeductionsEnabledFlow.first())
    }

    @Test
    fun manualCommuteDeduction_isIdempotentWithinSameDayAndPeriod() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        val first = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING, weekday)
        val second = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING, weekday)

        assertTrue(first.didDeduct)
        assertFalse(second.didDeduct)
        assertEquals(ManualCommuteDeductionOutcome.ALREADY_MANUALLY_DEDUCTED, second.outcome)
        assertEquals(456, transportPrefs.balanceFlow.first())
        assertEquals(1, transportPrefs.manualTripsFlow.first().size)
    }

    @Test
    fun manualCommuteDeduction_morningAndEveningAreIndependentGuards() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        val morning = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING, weekday)
        val evening = transportPrefs.recordManualCommuteDeduction(TripPeriod.EVENING, weekday)

        assertTrue(morning.didDeduct)
        assertTrue(evening.didDeduct)
        assertEquals(412, transportPrefs.balanceFlow.first())
        val history = transportPrefs.manualTripsFlow.first()
        assertEquals(2, history.size)
        assertEquals(ManualTripHistorySource.EVENING_COMMUTE, history[0].source)
        assertEquals(ManualTripHistorySource.MORNING_COMMUTE, history[1].source)
    }

    @Test
    fun manualCommuteDeduction_blocksWhenLegacyAutomaticAlreadyRecordedToday() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val todayKey = DeductionDayKey.today()
        transportPrefs.saveLastDeductionDate(TripPeriod.MORNING, todayKey)

        val result = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING)

        assertFalse(result.didDeduct)
        assertEquals(ManualCommuteDeductionOutcome.LEGACY_AUTOMATIC_ALREADY_DEDUCTED, result.outcome)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun reverseManualCommuteDeduction_refundsRecordedAmountOnceAndAllowsManualRetry() = runBlocking {
        transportPrefs.forceSetBalance(500)
        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(TripLeg(fare = 30)),
                eveningTripLegs = listOf(TripLeg(fare = 0))
            )
        )

        val deduction = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING)
        assertTrue(deduction.didDeduct)
        assertEquals(470, transportPrefs.balanceFlow.first())

        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(TripLeg(fare = 99)),
                eveningTripLegs = listOf(TripLeg(fare = 0))
            )
        )

        val reverse = transportPrefs.reverseManualCommuteDeductionForToday(TripPeriod.MORNING)
        assertTrue(reverse.didReverse)
        assertEquals(30, reverse.amount)
        assertEquals(500, transportPrefs.balanceFlow.first())
        assertTrue(transportPrefs.manualTripsFlow.first().isEmpty())

        val secondReverse = transportPrefs.reverseManualCommuteDeductionForToday(TripPeriod.MORNING)
        assertFalse(secondReverse.didReverse)
        assertEquals(500, transportPrefs.balanceFlow.first())

        val retry = transportPrefs.recordManualCommuteDeduction(TripPeriod.MORNING)
        assertTrue(retry.didDeduct)
        assertEquals(99, retry.amount)
        assertEquals(401, transportPrefs.balanceFlow.first())
        assertEquals(1, transportPrefs.manualTripsFlow.first().size)
    }

    @Test
    fun reverseManualHistoryEntry_refundsCommuteDeductionOnceAndClearsManualGuard() = runBlocking {
        transportPrefs.forceSetBalance(500)

        val deduction = transportPrefs.recordManualCommuteDeduction(TripPeriod.EVENING)
        assertTrue(deduction.didDeduct)
        val historyEntry = transportPrefs.manualTripsFlow.first().single()

        val reverse = transportPrefs.reverseManualHistoryEntry(historyEntry.id)

        assertTrue(reverse.didReverse)
        assertEquals(44, reverse.amount)
        assertEquals(500, reverse.updatedBalance)
        assertEquals(500, transportPrefs.balanceFlow.first())
        assertTrue(transportPrefs.manualTripsFlow.first().isEmpty())
        assertEquals("", transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.EVENING).first())
        assertEquals(0, transportPrefs.manualCommuteDeductionAmountFlow(TripPeriod.EVENING).first())

        val secondReverse = transportPrefs.reverseManualHistoryEntry(historyEntry.id)
        assertFalse(secondReverse.didReverse)
        assertEquals(500, secondReverse.updatedBalance)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    // ── Recurring deduction path ──────────────────────────────────────────────

    @Test
    fun recurringDeduction_subtractsDefaultFareOnFirstEligibleCall() = runBlocking {
        transportPrefs.forceSetBalance(500)
        // Default fare settings are used when nothing is stored (2 legs × R22 = R44 morning).
        val weekday = LocalDate.of(2026, 4, 27) // Monday
        val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, weekday)
        assertTrue(didDeduct)
        assertEquals(456, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recurringDeduction_isIdempotentWithinSameDayAndPeriod() = runBlocking {
        // Regression: second call for the same period+day must not deduct again.
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        val first = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, weekday)
        val balanceAfterFirst = transportPrefs.balanceFlow.first()

        val second = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, weekday)
        val balanceAfterSecond = transportPrefs.balanceFlow.first()

        assertTrue(first)
        assertFalse(second)
        assertEquals(balanceAfterFirst, balanceAfterSecond)
    }

    @Test
    fun recurringDeduction_morningAndEveningAreIndependentGuards() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        val didMorning = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, weekday)
        val didEvening = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.EVENING, weekday)

        assertTrue(didMorning)
        assertTrue(didEvening)
        // Both R44 deductions applied: 500 - 44 - 44 = 412
        assertEquals(412, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recurringDeduction_skippedWhenSkipDateMatchesDeductionDate() = runBlocking {
        // Regression: skip-today must block the deduction and leave balance unchanged.
        transportPrefs.forceSetBalance(500)
        // saveSkipToday uses DeductionDayKey.today(); we match it with LocalDate.now().
        transportPrefs.saveSkipToday(true)
        val today = LocalDate.now()

        val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, today)

        assertFalse(didDeduct)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recurringDeduction_skipOnlyAffectsMatchingDate() = runBlocking {
        // A skip stored for one date must not prevent deduction on a different date.
        transportPrefs.forceSetBalance(500)
        transportPrefs.saveSkipToday(true) // skip = today

        val differentDay = LocalDate.of(2026, 4, 27) // a fixed past weekday, not today
        if (differentDay != LocalDate.now()) {
            val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, differentDay)
            assertTrue("Deduction on a non-skipped date should proceed", didDeduct)
        }
    }

    @Test
    fun recurringDeduction_zeroFareSettingsDoNotDeduct() = runBlocking {
        transportPrefs.forceSetBalance(500)
        // Save fare settings with all zero/disabled legs so deduction amount resolves to 0.
        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(TripLeg(fare = 0)),
                eveningTripLegs = listOf(TripLeg(fare = 0))
            )
        )
        val weekday = LocalDate.of(2026, 4, 27)
        val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, weekday)
        assertFalse(didDeduct)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recurringDeduction_noOpsWhenManualFirstModeEnabled() = runBlocking {
        transportPrefs.forceSetBalance(500)
        transportPrefs.migrateManualFirstDeductionsIfNeeded()
        val weekday = LocalDate.of(2026, 4, 27)

        val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, weekday)

        assertFalse(didDeduct)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun revertRecurringDeduction_refundsPeriodAndBlocksSameDayReapply() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val today = LocalDate.now()
        val todayKey = DeductionDayKey.from(today)

        val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, today)
        assertTrue(didDeduct)
        assertEquals(456, transportPrefs.balanceFlow.first())

        val result = transportPrefs.revertRecurringDeductionsForToday(listOf(TripPeriod.MORNING))

        assertEquals(44, result.refundAmount)
        assertEquals(500, result.updatedBalance)
        assertEquals(500, transportPrefs.balanceFlow.first())
        assertEquals("", transportPrefs.lastDeductionDateFlow(TripPeriod.MORNING).first())
        assertEquals(todayKey, transportPrefs.revertedDeductionDateFlow(TripPeriod.MORNING).first())

        val secondDeduction = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, today)
        assertFalse(secondDeduction)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun revertRecurringDeduction_wholeDayBlocksUndeductedSelectedPeriod() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val today = LocalDate.now()
        val todayKey = DeductionDayKey.from(today)

        val didDeductMorning = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, today)
        assertTrue(didDeductMorning)

        val result = transportPrefs.revertRecurringDeductionsForToday(
            listOf(TripPeriod.MORNING, TripPeriod.EVENING)
        )

        assertEquals(44, result.refundAmount)
        assertEquals(500, transportPrefs.balanceFlow.first())
        assertEquals(todayKey, transportPrefs.revertedDeductionDateFlow(TripPeriod.MORNING).first())
        assertEquals(todayKey, transportPrefs.revertedDeductionDateFlow(TripPeriod.EVENING).first())

        val didDeductEvening = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.EVENING, today)
        assertFalse(didDeductEvening)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun revertRecurringDeduction_usesRecordedAmountWhenFareSettingsChanged() = runBlocking {
        transportPrefs.forceSetBalance(500)
        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(TripLeg(fare = 30)),
                eveningTripLegs = listOf(TripLeg(fare = 0))
            )
        )
        val today = LocalDate.now()

        val didDeduct = transportPrefs.applyRecurringDeductionIfEligible(TripPeriod.MORNING, today)
        assertTrue(didDeduct)
        assertEquals(470, transportPrefs.balanceFlow.first())

        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(TripLeg(fare = 99)),
                eveningTripLegs = listOf(TripLeg(fare = 0))
            )
        )

        val result = transportPrefs.revertRecurringDeductionsForToday(listOf(TripPeriod.MORNING))

        assertEquals(30, result.refundAmount)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }
}
