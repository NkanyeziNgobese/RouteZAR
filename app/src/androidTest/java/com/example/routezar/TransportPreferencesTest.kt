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
    fun reminderSettings_defaultAndPersistedValues() = runBlocking {
        assertFalse(transportPrefs.remindersEnabledFlow.first())
        assertEquals("08:00", transportPrefs.morningReminderTimeFlow.first())
        assertEquals("17:30", transportPrefs.eveningReminderTimeFlow.first())

        transportPrefs.saveRemindersEnabled(true)
        transportPrefs.saveMorningReminderTime("07:45")
        transportPrefs.saveEveningReminderTime("18:05")

        val reloadedPrefs = TransportPreferences(context)
        assertTrue(reloadedPrefs.remindersEnabledFlow.first())
        assertEquals("07:45", reloadedPrefs.morningReminderTimeFlow.first())
        assertEquals("18:05", reloadedPrefs.eveningReminderTimeFlow.first())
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

    // ── Per-leg manual commute path ──────────────────────────────────────────

    @Test
    fun recordNextLeg_followsMorningThenEveningSequenceWithDefaultFare() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        val morningLeg1 = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        val morningLeg2 = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        val eveningLeg1 = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        val eveningLeg2 = transportPrefs.recordNextManualCommuteLegDeduction(weekday)

        assertTrue(morningLeg1.didDeduct)
        assertEquals(TripPeriod.MORNING, morningLeg1.legRef?.period)
        assertEquals(0, morningLeg1.legRef?.legIndex)
        assertEquals(22, morningLeg1.amount)

        assertTrue(morningLeg2.didDeduct)
        assertEquals(TripPeriod.MORNING, morningLeg2.legRef?.period)
        assertEquals(1, morningLeg2.legRef?.legIndex)

        assertTrue(eveningLeg1.didDeduct)
        assertEquals(TripPeriod.EVENING, eveningLeg1.legRef?.period)
        assertEquals(0, eveningLeg1.legRef?.legIndex)

        assertTrue(eveningLeg2.didDeduct)
        assertEquals(TripPeriod.EVENING, eveningLeg2.legRef?.period)
        assertEquals(1, eveningLeg2.legRef?.legIndex)

        // 500 - 22 - 22 - 22 - 22 = 412
        assertEquals(412, transportPrefs.balanceFlow.first())

        val history = transportPrefs.manualTripsFlow.first()
        assertEquals(4, history.size)
        assertEquals(ManualTripHistorySource.EVENING_COMMUTE, history[0].source)
        assertEquals(1, history[0].legIndex)
        assertEquals(ManualTripHistorySource.EVENING_COMMUTE, history[1].source)
        assertEquals(0, history[1].legIndex)
        assertEquals(ManualTripHistorySource.MORNING_COMMUTE, history[2].source)
        assertEquals(1, history[2].legIndex)
        assertEquals(ManualTripHistorySource.MORNING_COMMUTE, history[3].source)
        assertEquals(0, history[3].legIndex)
        history.forEach { entry ->
            assertEquals(22, entry.amount)
            assertEquals(DeductionDayKey.from(weekday), entry.serviceDateKey)
        }
        assertTrue(transportPrefs.manualFirstDeductionsEnabledFlow.first())
    }

    @Test
    fun recordNextLeg_returnsAlreadyCompleteWhenAllEnabledLegsDeductedToday() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.of(2026, 4, 27)

        repeat(4) { transportPrefs.recordNextManualCommuteLegDeduction(weekday) }

        val fifth = transportPrefs.recordNextManualCommuteLegDeduction(weekday)

        assertFalse(fifth.didDeduct)
        assertEquals(ManualCommuteLegDeductionOutcome.ALREADY_COMPLETE_TODAY, fifth.outcome)
        assertEquals(412, transportPrefs.balanceFlow.first())
        assertEquals(4, transportPrefs.manualTripsFlow.first().size)
    }

    @Test
    fun recordNextLeg_skipsDisabledLegsCompletely() = runBlocking {
        transportPrefs.forceSetBalance(500)
        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(
                    TripLeg(fare = 22, isEnabled = false),
                    TripLeg(fare = 22, isEnabled = true)
                ),
                eveningTripLegs = listOf(
                    TripLeg(fare = 22, isEnabled = true),
                    TripLeg(fare = 22, isEnabled = false)
                )
            )
        )
        val weekday = LocalDate.of(2026, 4, 27)

        val first = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        val second = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        val third = transportPrefs.recordNextManualCommuteLegDeduction(weekday)

        assertTrue(first.didDeduct)
        assertEquals(TripPeriod.MORNING, first.legRef?.period)
        assertEquals(1, first.legRef?.legIndex)

        assertTrue(second.didDeduct)
        assertEquals(TripPeriod.EVENING, second.legRef?.period)
        assertEquals(0, second.legRef?.legIndex)

        assertFalse(third.didDeduct)
        assertEquals(ManualCommuteLegDeductionOutcome.ALREADY_COMPLETE_TODAY, third.outcome)
        // Only two enabled legs (R22 each) deducted: 500 - 44 = 456
        assertEquals(456, transportPrefs.balanceFlow.first())
        assertEquals(2, transportPrefs.manualTripsFlow.first().size)
    }

    @Test
    fun recordNextLeg_returnsNoEnabledLegsWhenAllDisabledOrZeroFare() = runBlocking {
        transportPrefs.forceSetBalance(500)
        transportPrefs.saveFareSettings(
            FareSettings(
                morningTripLegs = listOf(TripLeg(fare = 0, isEnabled = true)),
                eveningTripLegs = listOf(TripLeg(fare = 22, isEnabled = false))
            )
        )

        val result = transportPrefs.recordNextManualCommuteLegDeduction(LocalDate.of(2026, 4, 27))

        assertFalse(result.didDeduct)
        assertEquals(ManualCommuteLegDeductionOutcome.NO_ENABLED_LEGS, result.outcome)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recordNextLeg_blocksWhenLegacyAutomaticAlreadyDeductedToday() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val todayKey = DeductionDayKey.today()
        transportPrefs.saveLastDeductionDate(TripPeriod.MORNING, todayKey)

        val first = transportPrefs.recordNextManualCommuteLegDeduction()

        // Morning is legacy-locked, so the next leg jumps to evening leg 0.
        assertTrue(first.didDeduct)
        assertEquals(TripPeriod.EVENING, first.legRef?.period)
        assertEquals(0, first.legRef?.legIndex)
        assertEquals(478, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recordNextLeg_blocksWhenLegacyPeriodLevelManualStateExistsToday() = runBlocking {
        // Simulate upgrade from a pre-per-leg install where today's morning was
        // deducted as a single R44 charge by the old period-level flow.
        transportPrefs.forceSetBalance(456)
        val today = LocalDate.now()
        val todayKey = DeductionDayKey.from(today)
        val legacyHistoryId = UUID.randomUUID().toString()
        transportPrefs.seedLegacyMorningCommuteForTesting(
            dayKey = todayKey,
            amount = 44,
            historyId = legacyHistoryId
        )

        val first = transportPrefs.recordNextManualCommuteLegDeduction(today)

        // Morning is fully locked by legacy state; next leg is evening leg 0.
        assertTrue(first.didDeduct)
        assertEquals(TripPeriod.EVENING, first.legRef?.period)
        assertEquals(0, first.legRef?.legIndex)
        // 456 - 22 (one evening leg) = 434
        assertEquals(434, transportPrefs.balanceFlow.first())
    }

    @Test
    fun recordNextLeg_progressPersistsAcrossNewPreferencesInstance() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.now()
        transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        transportPrefs.recordNextManualCommuteLegDeduction(weekday)

        // Simulate app restart by creating a fresh preferences instance.
        val reloaded = TransportPreferences(context)

        val nextAfterRestart = reloaded.recordNextManualCommuteLegDeduction(weekday)

        assertTrue(nextAfterRestart.didDeduct)
        // The third call should advance to evening leg 0, not re-deduct a morning leg.
        assertEquals(TripPeriod.EVENING, nextAfterRestart.legRef?.period)
        assertEquals(0, nextAfterRestart.legRef?.legIndex)
        assertEquals(434, reloaded.balanceFlow.first())
        assertEquals(3, reloaded.manualTripsFlow.first().size)
    }

    @Test
    fun reverseLatestLeg_refundsOnlyMostRecentLegAndAdvancesPointerBack() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.now()
        transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        // After 3 legs: 500 - 66 = 434, next would be evening leg 1.

        val undo = transportPrefs.reverseLatestManualCommuteLegDeductionForToday(weekday)

        assertTrue(undo.didReverse)
        assertEquals(22, undo.amount)
        assertEquals(TripPeriod.EVENING, undo.legRef?.period)
        assertEquals(0, undo.legRef?.legIndex)
        assertEquals(456, transportPrefs.balanceFlow.first())
        assertEquals(2, transportPrefs.manualTripsFlow.first().size)

        // After undo, the next leg should be the one that was just refunded.
        val redo = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        assertTrue(redo.didDeduct)
        assertEquals(TripPeriod.EVENING, redo.legRef?.period)
        assertEquals(0, redo.legRef?.legIndex)
    }

    @Test
    fun reverseLatestLeg_returnsNotDeductedTodayWhenNoProgressOrLegacyState() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val undo = transportPrefs.reverseLatestManualCommuteLegDeductionForToday()
        assertFalse(undo.didReverse)
        assertEquals(ManualCommuteLegReversalOutcome.NOT_DEDUCTED_TODAY, undo.outcome)
        assertEquals(500, transportPrefs.balanceFlow.first())
    }

    @Test
    fun reverseLatestLeg_fallsBackToLegacyPeriodStateWhenNoPerLegProgress() = runBlocking {
        // Upgrade case: today's morning was deducted as a single legacy R44 charge.
        transportPrefs.forceSetBalance(456)
        val today = LocalDate.now()
        val todayKey = DeductionDayKey.from(today)
        val legacyHistoryId = UUID.randomUUID().toString()
        transportPrefs.seedLegacyMorningCommuteForTesting(
            dayKey = todayKey,
            amount = 44,
            historyId = legacyHistoryId
        )

        val undo = transportPrefs.reverseLatestManualCommuteLegDeductionForToday(today)

        assertTrue(undo.didReverse)
        assertEquals(44, undo.amount)
        assertEquals(TripPeriod.MORNING, undo.legRef?.period)
        assertEquals(500, transportPrefs.balanceFlow.first())
        // Legacy guard is cleared so per-leg deductions can now run for morning.
        assertEquals("", transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.MORNING).first())
    }

    @Test
    fun recordNextLeg_isAtomicPerMutationAndDoesNotDoubleCharge() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.now()

        val first = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        val balanceAfterFirst = transportPrefs.balanceFlow.first()

        assertTrue(first.didDeduct)
        // Per-leg deduction must be the only balance write per call (R22, not R44).
        assertEquals(478, balanceAfterFirst)
        assertEquals(1, transportPrefs.manualTripsFlow.first().size)
    }

    @Test
    fun recordNextLeg_requiredPeriodDoesNotDeductWrongPeriod() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.now()

        val blocked = transportPrefs.recordNextManualCommuteLegDeduction(
            date = weekday,
            requiredPeriod = TripPeriod.EVENING
        )

        assertFalse(blocked.didDeduct)
        assertEquals(ManualCommuteLegDeductionOutcome.REQUESTED_PERIOD_NOT_NEXT, blocked.outcome)
        assertEquals(500, transportPrefs.balanceFlow.first())
        assertTrue(transportPrefs.manualTripsFlow.first().isEmpty())

        val allowed = transportPrefs.recordNextManualCommuteLegDeduction(
            date = weekday,
            requiredPeriod = TripPeriod.MORNING
        )

        assertTrue(allowed.didDeduct)
        assertEquals(TripPeriod.MORNING, allowed.legRef?.period)
        assertEquals(478, transportPrefs.balanceFlow.first())
    }

    @Test
    fun reverseManualHistoryEntry_refundsOnlyThatPerLegEntryAndKeepsOthers() = runBlocking {
        transportPrefs.forceSetBalance(500)
        val weekday = LocalDate.now()
        transportPrefs.recordNextManualCommuteLegDeduction(weekday) // M leg 0
        transportPrefs.recordNextManualCommuteLegDeduction(weekday) // M leg 1
        transportPrefs.recordNextManualCommuteLegDeduction(weekday) // E leg 0

        val history = transportPrefs.manualTripsFlow.first()
        // Pick the middle (M leg 1) entry to reverse from Recent Trips.
        val middle = history.first { it.source == ManualTripHistorySource.MORNING_COMMUTE && it.legIndex == 1 }

        val reverse = transportPrefs.reverseManualHistoryEntry(middle.id)

        assertTrue(reverse.didReverse)
        assertEquals(22, reverse.amount)
        assertEquals(456, transportPrefs.balanceFlow.first())
        assertEquals(2, transportPrefs.manualTripsFlow.first().size)

        // The reversed slot is now the next leg again, since the progress entry was
        // removed from today's list.
        val redo = transportPrefs.recordNextManualCommuteLegDeduction(weekday)
        assertTrue(redo.didDeduct)
        assertEquals(TripPeriod.MORNING, redo.legRef?.period)
        assertEquals(1, redo.legRef?.legIndex)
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
