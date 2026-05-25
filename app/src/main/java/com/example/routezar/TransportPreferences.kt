package com.example.routezar

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// Singleton DataStore instance for the app. One instance per process — do not rename the store.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "transport_prefs")

/**
 * Single source of truth for all persistent transport state.
 *
 * ## Approved balance mutation paths
 * All changes to the stored balance must go through exactly one of these:
 *   - [adjustBalance]                        — relative delta (top-up, positive or negative)
 *   - [recordManualTrip]                     — subtracts trip amount, appends trip log entry
 *   - [reverseManualTrip]                    — refunds a previously logged trip
 *   - [reverseManualHistoryEntry]            - refunds one visible manual history entry
 *   - [recordManualCommuteDeduction]         - subtracts an explicit same-day commute period
 *   - [reverseManualCommuteDeductionForToday] - refunds an explicit same-day commute period
 *   - [applyRecurringDeductionIfEligible]    - legacy compatibility path
 *   - [revertRecurringDeductionsForToday]    - legacy compatibility path
 *   - [forceSetBalance]                      — ABSOLUTE OVERWRITE — tests and migrations only
 *
 * ## Invariants
 *   1. The DataStore value is the authoritative balance. Nothing else is canonical.
 *   2. Defaults apply ONLY when the DataStore key is absent (first-ever install).
 *   3. App startup MUST NOT write balance. No silent reseeding on launch.
 *   4. Every mutation is atomic inside a single [DataStore.edit] call.
 */
class TransportPreferences(private val context: Context) {

    companion object {
        private const val DEFAULT_BALANCE = 0
        val BALANCE_KEY = intPreferencesKey("balance")
        private val LEGACY_SKIP_TODAY_KEY = booleanPreferencesKey("skip_today")
        val SKIP_DEDUCTION_DATE_KEY = stringPreferencesKey("skip_deduction_date")
        val LAST_MORNING_DEDUCTION_DATE_KEY = stringPreferencesKey("last_morning_date")
        val LAST_EVENING_DEDUCTION_DATE_KEY = stringPreferencesKey("last_evening_date")
        val LAST_MORNING_DEDUCTION_AMOUNT_KEY = intPreferencesKey("last_morning_amount")
        val LAST_EVENING_DEDUCTION_AMOUNT_KEY = intPreferencesKey("last_evening_amount")
        val REVERTED_MORNING_DEDUCTION_DATE_KEY = stringPreferencesKey("reverted_morning_date")
        val REVERTED_EVENING_DEDUCTION_DATE_KEY = stringPreferencesKey("reverted_evening_date")
        val MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY = booleanPreferencesKey("manual_first_deductions_enabled")
        val MANUAL_MORNING_DEDUCTION_DATE_KEY = stringPreferencesKey("manual_morning_date")
        val MANUAL_EVENING_DEDUCTION_DATE_KEY = stringPreferencesKey("manual_evening_date")
        val MANUAL_MORNING_DEDUCTION_AMOUNT_KEY = intPreferencesKey("manual_morning_amount")
        val MANUAL_EVENING_DEDUCTION_AMOUNT_KEY = intPreferencesKey("manual_evening_amount")
        val MANUAL_MORNING_DEDUCTION_HISTORY_ID_KEY = stringPreferencesKey("manual_morning_history_id")
        val MANUAL_EVENING_DEDUCTION_HISTORY_ID_KEY = stringPreferencesKey("manual_evening_history_id")
        val FARE_SETTINGS_JSON_KEY = stringPreferencesKey("fare_settings_json")
        val MANUAL_TRIPS_JSON_KEY = stringPreferencesKey("manual_trips_json")
        val CALENDAR_UNAVAILABLE_DATES_KEY = stringSetPreferencesKey("calendar_unavailable_dates")
    }

    private val preferencesFlow: Flow<Preferences> = context.dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val balanceFlow: Flow<Int> = preferencesFlow.map { preferences ->
        preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
    }

    val skipTodayFlow: Flow<Boolean> = preferencesFlow.map { preferences ->
        effectiveSkipDeductionDate(preferences) == DeductionDayKey.today()
    }

    val skipDeductionDateFlow: Flow<String?> = preferencesFlow.map { preferences ->
        effectiveSkipDeductionDate(preferences)
    }

    val fareSettingsFlow: Flow<FareSettings> = preferencesFlow.map { preferences ->
        FareSettingsJson.deserialize(preferences[FARE_SETTINGS_JSON_KEY])
    }

    val manualTripsFlow: Flow<List<ManualTripRecord>> = preferencesFlow.map { preferences ->
        ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
    }

    val unavailableCalendarDatesFlow: Flow<Set<String>> = preferencesFlow.map { preferences ->
        preferences[CALENDAR_UNAVAILABLE_DATES_KEY] ?: emptySet()
    }

    val manualFirstDeductionsEnabledFlow: Flow<Boolean> = preferencesFlow.map { preferences ->
        preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] ?: false
    }

    /**
     * Absolute balance overwrite. Replaces whatever is stored with [balance] unconditionally.
     *
     * **Use only in tests or one-time data migrations.** For normal balance changes use
     * [adjustBalance], [recordManualTrip], or [recordManualCommuteDeduction].
     *
     * Calling this unconditionally at startup was the root cause of the balance-reset bug
     * (hardcoded value silently overwrote the user's real balance). Never do that.
     */
    internal suspend fun forceSetBalance(balance: Int) {
        context.dataStore.edit { preferences ->
            preferences[BALANCE_KEY] = balance
        }
    }

    /**
     * Wipes all DataStore state. For instrumented tests only — never call in production code.
     */
    internal suspend fun clearAllStateForTesting() {
        context.dataStore.edit { preferences ->
            preferences.clear()
        }
    }

    suspend fun adjustBalance(amountDelta: Int): Int {
        var updatedBalance = 0

        context.dataStore.edit { preferences ->
            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            updatedBalance = currentBalance + amountDelta
            preferences[BALANCE_KEY] = updatedBalance
        }

        return updatedBalance
    }

    suspend fun saveSkipToday(skipToday: Boolean) {
        context.dataStore.edit { preferences ->
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            if (skipToday) {
                preferences[SKIP_DEDUCTION_DATE_KEY] = DeductionDayKey.today()
            } else {
                preferences.remove(SKIP_DEDUCTION_DATE_KEY)
            }
        }
    }

    /**
     * Migrates legacy boolean skip state to dated skip state and cleans up expired skip dates.
     * Kept for compatibility with pre-manual-first installs and tests.
     */
    suspend fun migrateLegacySkipTodayIfNeeded() {
        val todayKey = DeductionDayKey.today()
        context.dataStore.edit { preferences ->
            // 1. Migrate legacy boolean to current dated key if needed
            if (preferences[SKIP_DEDUCTION_DATE_KEY] == null && preferences[LEGACY_SKIP_TODAY_KEY] == true) {
                preferences[SKIP_DEDUCTION_DATE_KEY] = todayKey
            }
            preferences.remove(LEGACY_SKIP_TODAY_KEY)

            // 2. Auto-reset: If the stored skip date is NOT today, it has expired.
            val storedSkipDate = preferences[SKIP_DEDUCTION_DATE_KEY]
            if (storedSkipDate != null && storedSkipDate != todayKey) {
                preferences.remove(SKIP_DEDUCTION_DATE_KEY)
            }
        }
    }

    /**
     * Enables the manual-first commute model and clears legacy skip state.
     *
     * This startup migration does not touch balance. Existing automatic deduction dates/amounts
     * are deliberately preserved as duplicate-charge guards for the current day.
     */
    suspend fun migrateManualFirstDeductionsIfNeeded() {
        context.dataStore.edit { preferences ->
            preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] = true
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            preferences.remove(SKIP_DEDUCTION_DATE_KEY)
        }
    }

    suspend fun getFareSettings(): FareSettings {
        val rawFareSettings = preferencesFlow.first()[FARE_SETTINGS_JSON_KEY]
        val fareSettings = FareSettingsJson.deserialize(rawFareSettings)

        if (rawFareSettings != FareSettingsJson.serialize(fareSettings)) {
            saveFareSettings(fareSettings)
        }

        return fareSettings
    }

    suspend fun saveFareSettings(fareSettings: FareSettings) {
        val normalizedFareSettings = fareSettings.normalized()
        context.dataStore.edit { preferences ->
            preferences[FARE_SETTINGS_JSON_KEY] = FareSettingsJson.serialize(normalizedFareSettings)
        }
    }

    suspend fun setCalendarDayUnavailable(date: LocalDate, isUnavailable: Boolean) {
        val dayKey = DeductionDayKey.from(date)
        context.dataStore.edit { preferences ->
            val unavailableDates = preferences[CALENDAR_UNAVAILABLE_DATES_KEY] ?: emptySet()
            val updatedUnavailableDates = if (isUnavailable) {
                unavailableDates + dayKey
            } else {
                unavailableDates - dayKey
            }

            if (updatedUnavailableDates.isEmpty()) {
                preferences.remove(CALENDAR_UNAVAILABLE_DATES_KEY)
            } else {
                preferences[CALENDAR_UNAVAILABLE_DATES_KEY] = updatedUnavailableDates
            }
        }
    }

    suspend fun recordManualTrip(trip: ManualTripRecord): Int {
        val normalizedTrip = trip.copy(source = ManualTripHistorySource.ONCE_OFF).normalized()
        require(normalizedTrip.amount > 0) {
            "Manual trip amount must be greater than zero."
        }
        require(normalizedTrip.type != null) {
            "Manual trip type is required for once-off trips."
        }

        var updatedBalance = 0

        context.dataStore.edit { preferences ->
            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            updatedBalance = currentBalance - normalizedTrip.amount
            preferences[BALANCE_KEY] = updatedBalance

            val tripToRecord = normalizedTrip.copy(balanceAfter = updatedBalance)
            val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
            preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(
                listOf(tripToRecord) + existingTrips
            )
        }

        return updatedBalance
    }

    suspend fun reverseManualHistoryEntry(entryId: String): ManualHistoryReversalResult {
        var result = ManualHistoryReversalResult(
            entryId = entryId,
            amount = 0,
            updatedBalance = DEFAULT_BALANCE,
            outcome = ManualHistoryReversalOutcome.NOT_FOUND
        )
        context.dataStore.edit { preferences ->
            result = reverseManualHistoryEntryInPreferences(
                preferences = preferences,
                entryId = entryId
            )
        }
        return result
    }

    suspend fun reverseManualTrip(tripId: String): Int {
        return reverseManualHistoryEntry(tripId).updatedBalance
    }

    private fun reverseManualHistoryEntryInPreferences(
        preferences: MutablePreferences,
        entryId: String,
        canReverse: (ManualTripRecord) -> Boolean = { true }
    ): ManualHistoryReversalResult {
        val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
        val tripToReverse = existingTrips.find { trip -> trip.id == entryId }
        val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE

        if (tripToReverse == null || !canReverse(tripToReverse)) {
            return ManualHistoryReversalResult(
                entryId = entryId,
                amount = 0,
                updatedBalance = currentBalance,
                outcome = ManualHistoryReversalOutcome.NOT_FOUND
            )
        }

        val updatedBalance = currentBalance + tripToReverse.amount
        preferences[BALANCE_KEY] = updatedBalance

        val updatedTrips = existingTrips.filter { trip -> trip.id != entryId }
        preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(updatedTrips)
        clearManualCommuteStateForHistoryEntry(preferences, tripToReverse)

        return ManualHistoryReversalResult(
            entryId = entryId,
            amount = tripToReverse.amount,
            updatedBalance = updatedBalance,
            outcome = ManualHistoryReversalOutcome.REVERSED
        )
    }

    fun lastDeductionDateFlow(type: TripPeriod): Flow<String> = preferencesFlow.map { preferences ->
        val key = lastDeductionDateKey(type)
        preferences[key] ?: ""
    }

    fun lastDeductionAmountFlow(type: TripPeriod): Flow<Int> = preferencesFlow.map { preferences ->
        val key = lastDeductionAmountKey(type)
        preferences[key] ?: 0
    }

    fun revertedDeductionDateFlow(type: TripPeriod): Flow<String> = preferencesFlow.map { preferences ->
        val key = revertedDeductionDateKey(type)
        preferences[key] ?: ""
    }

    fun manualCommuteDeductionDateFlow(type: TripPeriod): Flow<String> = preferencesFlow.map { preferences ->
        val key = manualDeductionDateKey(type)
        preferences[key] ?: ""
    }

    fun manualCommuteDeductionAmountFlow(type: TripPeriod): Flow<Int> = preferencesFlow.map { preferences ->
        val key = manualDeductionAmountKey(type)
        preferences[key] ?: 0
    }

    suspend fun saveLastDeductionDate(type: TripPeriod, dateStr: String) {
        context.dataStore.edit { preferences ->
            val key = lastDeductionDateKey(type)
            preferences[key] = dateStr
        }
    }

    suspend fun recordManualCommuteDeduction(
        type: TripPeriod,
        date: LocalDate = LocalDate.now()
    ): ManualCommuteDeductionResult {
        val dayKey = DeductionDayKey.from(date)
        var result = ManualCommuteDeductionResult(
            period = type,
            date = dayKey,
            amount = 0,
            updatedBalance = DEFAULT_BALANCE,
            outcome = ManualCommuteDeductionOutcome.NO_CONFIGURED_FARE
        )

        context.dataStore.edit { preferences ->
            preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] = true
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            preferences.remove(SKIP_DEDUCTION_DATE_KEY)

            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            val manualDateKey = manualDeductionDateKey(type)
            val manualAmountKey = manualDeductionAmountKey(type)
            val manualHistoryIdKey = manualDeductionHistoryIdKey(type)
            val legacyDateKey = lastDeductionDateKey(type)
            val legacyAmountKey = lastDeductionAmountKey(type)

            if (preferences[manualDateKey] == dayKey) {
                result = ManualCommuteDeductionResult(
                    period = type,
                    date = dayKey,
                    amount = preferences[manualAmountKey] ?: 0,
                    updatedBalance = currentBalance,
                    outcome = ManualCommuteDeductionOutcome.ALREADY_MANUALLY_DEDUCTED
                )
                return@edit
            }

            if (preferences[legacyDateKey] == dayKey) {
                result = ManualCommuteDeductionResult(
                    period = type,
                    date = dayKey,
                    amount = preferences[legacyAmountKey] ?: 0,
                    updatedBalance = currentBalance,
                    outcome = ManualCommuteDeductionOutcome.LEGACY_AUTOMATIC_ALREADY_DEDUCTED
                )
                return@edit
            }

            val rawFareSettings = preferences[FARE_SETTINGS_JSON_KEY]
            val normalizedFareSettings = FareSettingsJson.deserialize(rawFareSettings).normalized()
            val normalizedFareSettingsJson = FareSettingsJson.serialize(normalizedFareSettings)
            if (rawFareSettings != normalizedFareSettingsJson) {
                preferences[FARE_SETTINGS_JSON_KEY] = normalizedFareSettingsJson
            }

            val deductionAmount = normalizedFareSettings.totalFor(type)
            if (deductionAmount <= 0) {
                result = ManualCommuteDeductionResult(
                    period = type,
                    date = dayKey,
                    amount = 0,
                    updatedBalance = currentBalance,
                    outcome = ManualCommuteDeductionOutcome.NO_CONFIGURED_FARE
                )
                return@edit
            }

            val updatedBalance = currentBalance - deductionAmount
            val historyEntry = ManualTripRecord(
                id = UUID.randomUUID().toString(),
                type = null,
                amount = deductionAmount,
                timestampMillis = System.currentTimeMillis(),
                source = ManualTripHistorySource.fromTripPeriod(type),
                serviceDateKey = dayKey,
                balanceAfter = updatedBalance
            ).normalized()
            preferences[BALANCE_KEY] = updatedBalance
            preferences[manualDateKey] = dayKey
            preferences[manualAmountKey] = deductionAmount
            preferences[manualHistoryIdKey] = historyEntry.id
            preferences.remove(revertedDeductionDateKey(type))

            val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
            preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(
                listOf(historyEntry) + existingTrips
            )

            result = ManualCommuteDeductionResult(
                period = type,
                date = dayKey,
                amount = deductionAmount,
                updatedBalance = updatedBalance,
                outcome = ManualCommuteDeductionOutcome.DEDUCTED
            )
        }

        return result
    }

    suspend fun reverseManualCommuteDeductionForToday(type: TripPeriod): ManualCommuteReversalResult {
        val dayKey = DeductionDayKey.today()
        var result = ManualCommuteReversalResult(
            period = type,
            date = dayKey,
            amount = 0,
            updatedBalance = DEFAULT_BALANCE,
            outcome = ManualCommuteReversalOutcome.NOT_DEDUCTED_TODAY
        )

        context.dataStore.edit { preferences ->
            preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] = true
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            preferences.remove(SKIP_DEDUCTION_DATE_KEY)

            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            val manualDateKey = manualDeductionDateKey(type)
            val manualAmountKey = manualDeductionAmountKey(type)
            val manualHistoryIdKey = manualDeductionHistoryIdKey(type)

            if (preferences[manualDateKey] != dayKey) {
                result = ManualCommuteReversalResult(
                    period = type,
                    date = dayKey,
                    amount = 0,
                    updatedBalance = currentBalance,
                    outcome = ManualCommuteReversalOutcome.NOT_DEDUCTED_TODAY
                )
                return@edit
            }

            val historyEntryId = preferences[manualHistoryIdKey]
            if (historyEntryId != null) {
                val historyReversal = reverseManualHistoryEntryInPreferences(
                    preferences = preferences,
                    entryId = historyEntryId
                ) { entry ->
                    entry.source.tripPeriod == type && entry.serviceDateKey == dayKey
                }
                if (historyReversal.didReverse) {
                    result = ManualCommuteReversalResult(
                        period = type,
                        date = dayKey,
                        amount = historyReversal.amount,
                        updatedBalance = historyReversal.updatedBalance,
                        outcome = ManualCommuteReversalOutcome.REVERSED
                    )
                    return@edit
                }
            }

            val amountToRefund = preferences[manualAmountKey]?.takeIf { amount -> amount > 0 } ?: 0
            val updatedBalance = currentBalance + amountToRefund
            preferences[BALANCE_KEY] = updatedBalance
            preferences.remove(manualDateKey)
            preferences.remove(manualAmountKey)
            preferences.remove(manualHistoryIdKey)

            result = ManualCommuteReversalResult(
                period = type,
                date = dayKey,
                amount = amountToRefund,
                updatedBalance = updatedBalance,
                outcome = ManualCommuteReversalOutcome.REVERSED
            )
        }

        return result
    }

    suspend fun revertRecurringDeductionsForToday(periods: Collection<TripPeriod>): DeductionRevertResult {
        val requestedPeriods = periods.distinct()
        require(requestedPeriods.isNotEmpty()) {
            "At least one deduction period is required."
        }

        val dayKey = DeductionDayKey.today()
        var result = DeductionRevertResult(
            requestedPeriods = requestedPeriods,
            refundedDeductions = emptyList(),
            blockedPeriods = emptyList(),
            updatedBalance = DEFAULT_BALANCE
        )

        context.dataStore.edit { preferences ->
            val rawFareSettings = preferences[FARE_SETTINGS_JSON_KEY]
            val normalizedFareSettings = FareSettingsJson.deserialize(rawFareSettings).normalized()
            val normalizedFareSettingsJson = FareSettingsJson.serialize(normalizedFareSettings)
            if (rawFareSettings != normalizedFareSettingsJson) {
                preferences[FARE_SETTINGS_JSON_KEY] = normalizedFareSettingsJson
            }

            val refundedDeductions = mutableListOf<RevertedRecurringDeduction>()
            val blockedPeriods = mutableListOf<TripPeriod>()
            var refundAmount = 0

            requestedPeriods.forEach { period ->
                val lastDateKey = lastDeductionDateKey(period)
                val lastAmountKey = lastDeductionAmountKey(period)
                val revertedDateKey = revertedDeductionDateKey(period)
                val wasDeductedToday = preferences[lastDateKey] == dayKey

                if (wasDeductedToday) {
                    val recordedAmount = preferences[lastAmountKey]
                    val amountToRefund = recordedAmount
                        ?.takeIf { amount -> amount > 0 }
                        ?: normalizedFareSettings.totalFor(period)

                    if (amountToRefund > 0) {
                        refundAmount += amountToRefund
                        refundedDeductions += RevertedRecurringDeduction(
                            period = period,
                            amount = amountToRefund
                        )
                    }

                    preferences.remove(lastDateKey)
                    preferences.remove(lastAmountKey)
                }

                preferences[revertedDateKey] = dayKey
                blockedPeriods += period
            }

            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            val updatedBalance = currentBalance + refundAmount
            preferences[BALANCE_KEY] = updatedBalance

            result = DeductionRevertResult(
                requestedPeriods = requestedPeriods,
                refundedDeductions = refundedDeductions,
                blockedPeriods = blockedPeriods,
                updatedBalance = updatedBalance
            )
        }

        return result
    }

    suspend fun applyRecurringDeductionIfEligible(type: TripPeriod, date: LocalDate): Boolean {
        val dayKey = DeductionDayKey.from(date)
        var didDeduct = false

        // Each exit path removes LEGACY_SKIP_TODAY_KEY. migrateLegacySkipTodayIfNeeded() handles
        // this at app open, but WorkManager can fire this worker without the app having been opened
        // (e.g. after a device reboot), so the cleanup is repeated here as a defensive measure.
        context.dataStore.edit { preferences ->
            if (preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] == true) {
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            if (preferences[manualDeductionDateKey(type)] == dayKey) {
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            if (effectiveSkipDeductionDate(preferences, dayKey) == dayKey) {
                // Persist legacy boolean skip as a dated key if migration hasn't run yet.
                if (preferences[SKIP_DEDUCTION_DATE_KEY] == null && preferences[LEGACY_SKIP_TODAY_KEY] == true) {
                    preferences[SKIP_DEDUCTION_DATE_KEY] = dayKey
                }
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            val lastDeductionKey = lastDeductionDateKey(type)
            val revertedDeductionKey = revertedDeductionDateKey(type)
            if (preferences[revertedDeductionKey] == dayKey) {
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            if (preferences[lastDeductionKey] == dayKey) {
                // Already deducted this period today — idempotent guard.
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            val rawFareSettings = preferences[FARE_SETTINGS_JSON_KEY]
            val normalizedFareSettings = FareSettingsJson.deserialize(rawFareSettings).normalized()
            val normalizedFareSettingsJson = FareSettingsJson.serialize(normalizedFareSettings)
            if (rawFareSettings != normalizedFareSettingsJson) {
                preferences[FARE_SETTINGS_JSON_KEY] = normalizedFareSettingsJson
            }

            val deductionAmount = normalizedFareSettings.totalFor(type)
            if (deductionAmount <= 0) {
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            preferences[BALANCE_KEY] = currentBalance - deductionAmount
            preferences[lastDeductionKey] = dayKey
            preferences[lastDeductionAmountKey(type)] = deductionAmount
            preferences.remove(revertedDeductionKey)
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            didDeduct = true
        }

        return didDeduct
    }

    private fun lastDeductionDateKey(type: TripPeriod): Preferences.Key<String> = when (type) {
        TripPeriod.MORNING -> LAST_MORNING_DEDUCTION_DATE_KEY
        TripPeriod.EVENING -> LAST_EVENING_DEDUCTION_DATE_KEY
    }

    private fun lastDeductionAmountKey(type: TripPeriod): Preferences.Key<Int> = when (type) {
        TripPeriod.MORNING -> LAST_MORNING_DEDUCTION_AMOUNT_KEY
        TripPeriod.EVENING -> LAST_EVENING_DEDUCTION_AMOUNT_KEY
    }

    private fun revertedDeductionDateKey(type: TripPeriod): Preferences.Key<String> = when (type) {
        TripPeriod.MORNING -> REVERTED_MORNING_DEDUCTION_DATE_KEY
        TripPeriod.EVENING -> REVERTED_EVENING_DEDUCTION_DATE_KEY
    }

    private fun manualDeductionDateKey(type: TripPeriod): Preferences.Key<String> = when (type) {
        TripPeriod.MORNING -> MANUAL_MORNING_DEDUCTION_DATE_KEY
        TripPeriod.EVENING -> MANUAL_EVENING_DEDUCTION_DATE_KEY
    }

    private fun manualDeductionAmountKey(type: TripPeriod): Preferences.Key<Int> = when (type) {
        TripPeriod.MORNING -> MANUAL_MORNING_DEDUCTION_AMOUNT_KEY
        TripPeriod.EVENING -> MANUAL_EVENING_DEDUCTION_AMOUNT_KEY
    }

    private fun manualDeductionHistoryIdKey(type: TripPeriod): Preferences.Key<String> = when (type) {
        TripPeriod.MORNING -> MANUAL_MORNING_DEDUCTION_HISTORY_ID_KEY
        TripPeriod.EVENING -> MANUAL_EVENING_DEDUCTION_HISTORY_ID_KEY
    }

    private fun clearManualCommuteStateForHistoryEntry(
        preferences: MutablePreferences,
        entry: ManualTripRecord
    ) {
        val period = entry.source.tripPeriod ?: return
        val historyIdKey = manualDeductionHistoryIdKey(period)
        val storedHistoryId = preferences[historyIdKey]
        val storedDate = preferences[manualDeductionDateKey(period)]

        if (storedHistoryId == entry.id || (storedHistoryId == null && storedDate == entry.serviceDateKey)) {
            preferences.remove(manualDeductionDateKey(period))
            preferences.remove(manualDeductionAmountKey(period))
            preferences.remove(historyIdKey)
        }
    }

    private fun effectiveSkipDeductionDate(
        preferences: Preferences,
        todayKey: String = DeductionDayKey.today()
    ): String? {
        return preferences[SKIP_DEDUCTION_DATE_KEY]
            ?: preferences[LEGACY_SKIP_TODAY_KEY]
                ?.takeIf { legacySkipToday -> legacySkipToday }
                ?.let { todayKey }
    }
}

enum class ManualHistoryReversalOutcome {
    REVERSED,
    NOT_FOUND
}

data class ManualHistoryReversalResult(
    val entryId: String,
    val amount: Int,
    val updatedBalance: Int,
    val outcome: ManualHistoryReversalOutcome
) {
    val didReverse: Boolean
        get() = outcome == ManualHistoryReversalOutcome.REVERSED
}

enum class ManualCommuteDeductionOutcome {
    DEDUCTED,
    ALREADY_MANUALLY_DEDUCTED,
    LEGACY_AUTOMATIC_ALREADY_DEDUCTED,
    NO_CONFIGURED_FARE
}

data class ManualCommuteDeductionResult(
    val period: TripPeriod,
    val date: String,
    val amount: Int,
    val updatedBalance: Int,
    val outcome: ManualCommuteDeductionOutcome
) {
    val didDeduct: Boolean
        get() = outcome == ManualCommuteDeductionOutcome.DEDUCTED
}

enum class ManualCommuteReversalOutcome {
    REVERSED,
    NOT_DEDUCTED_TODAY
}

data class ManualCommuteReversalResult(
    val period: TripPeriod,
    val date: String,
    val amount: Int,
    val updatedBalance: Int,
    val outcome: ManualCommuteReversalOutcome
) {
    val didReverse: Boolean
        get() = outcome == ManualCommuteReversalOutcome.REVERSED
}

data class RevertedRecurringDeduction(
    val period: TripPeriod,
    val amount: Int
)

data class DeductionRevertResult(
    val requestedPeriods: List<TripPeriod>,
    val refundedDeductions: List<RevertedRecurringDeduction>,
    val blockedPeriods: List<TripPeriod>,
    val updatedBalance: Int
) {
    val refundAmount: Int
        get() = refundedDeductions.sumOf { deduction -> deduction.amount }
}
