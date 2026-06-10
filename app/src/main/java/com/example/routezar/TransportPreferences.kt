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
 *   - [adjustBalance]                              — relative delta (top-up, positive or negative)
 *   - [recordManualTrip]                           — subtracts trip amount, appends trip log entry
 *   - [reverseManualTrip]                          — refunds a previously logged trip
 *   - [reverseManualHistoryEntry]                  — refunds one visible manual history entry
 *   - [recordNextManualCommuteLegDeduction]        — subtracts the next enabled same-day commute leg
 *   - [reverseLatestManualCommuteLegDeductionForToday] — refunds the most recent same-day commute leg
 *   - [applyRecurringDeductionIfEligible]          — legacy compatibility path
 *   - [revertRecurringDeductionsForToday]          — legacy compatibility path
 *   - [forceSetBalance]                            — ABSOLUTE OVERWRITE — tests and migrations only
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
        val MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY = stringPreferencesKey("manual_commute_leg_progress_date")
        val MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY = stringPreferencesKey("manual_commute_leg_progress_json")
        val FARE_SETTINGS_JSON_KEY = stringPreferencesKey("fare_settings_json")
        val MANUAL_TRIPS_JSON_KEY = stringPreferencesKey("manual_trips_json")
        val CALENDAR_UNAVAILABLE_DATES_KEY = stringSetPreferencesKey("calendar_unavailable_dates")
        val REMINDERS_ENABLED_KEY = booleanPreferencesKey("reminders_enabled")
        val MORNING_REMINDER_TIME_KEY = stringPreferencesKey("morning_reminder_time")
        val EVENING_REMINDER_TIME_KEY = stringPreferencesKey("evening_reminder_time")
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

    val remindersEnabledFlow: Flow<Boolean> = preferencesFlow.map { preferences ->
        preferences[REMINDERS_ENABLED_KEY] ?: false
    }

    val morningReminderTimeFlow: Flow<String> = preferencesFlow.map { preferences ->
        preferences[MORNING_REMINDER_TIME_KEY] ?: "08:00"
    }

    val eveningReminderTimeFlow: Flow<String> = preferencesFlow.map { preferences ->
        preferences[EVENING_REMINDER_TIME_KEY] ?: "17:30"
    }

    /**
     * Absolute balance overwrite. Replaces whatever is stored with [balance] unconditionally.
     *
     * **Use only in tests or one-time data migrations.** For normal balance changes use
     * [adjustBalance], [recordManualTrip], or [recordNextManualCommuteLegDeduction].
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

    /**
     * Seeds legacy period-level morning commute state for a given day. Simulates an
     * install that recorded a same-day morning deduction via the pre-per-leg API so
     * the per-leg upgrade migration path can be tested. Tests only.
     */
    internal suspend fun seedLegacyMorningCommuteForTesting(
        dayKey: String,
        amount: Int,
        historyId: String
    ) {
        context.dataStore.edit { preferences ->
            preferences[MANUAL_MORNING_DEDUCTION_DATE_KEY] = dayKey
            preferences[MANUAL_MORNING_DEDUCTION_AMOUNT_KEY] = amount
            preferences[MANUAL_MORNING_DEDUCTION_HISTORY_ID_KEY] = historyId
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
     * Enables the manual-first commute model, clears legacy skip state, and removes any
     * today-matching automatic deduction date keys left by a stale WorkManager job.
     *
     * A stale job from an older build can write [LAST_MORNING_DEDUCTION_DATE_KEY] /
     * [LAST_EVENING_DEDUCTION_DATE_KEY] with today's key BEFORE this startup migration
     * runs, which causes [legacyLockedCommutePeriodsForTodayFlow] to treat today's
     * commute as already done and hides the manual Deduct button. Clearing those keys
     * here (plus the [legacyLockedPeriodsForToday] fix that ignores them in manual-first
     * mode) ensures the controls are always visible after the user opens the app.
     *
     * This migration does not touch balance.
     */
    suspend fun migrateManualFirstDeductionsIfNeeded() {
        val todayKey = DeductionDayKey.today()
        val clearedPeriods = mutableListOf<String>()
        context.dataStore.edit { preferences ->
            preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] = true
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            preferences.remove(SKIP_DEDUCTION_DATE_KEY)
            for (period in TripPeriod.entries) {
                if (preferences[lastDeductionDateKey(period)] == todayKey) {
                    preferences.remove(lastDeductionDateKey(period))
                    preferences.remove(lastDeductionAmountKey(period))
                    clearedPeriods += period.storageValue
                }
            }
        }
        val clearedMsg = if (clearedPeriods.isEmpty()) "none" else clearedPeriods.joinToString()
        RouteZarLogger.log(
            context, "MIGRATION",
            "manual-first=true today=$todayKey auto-locks-cleared=$clearedMsg"
        )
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

    /**
     * Per-leg commute progress scoped to today. Empty when no leg has been deducted
     * today (or when the stored progress date is from a previous day). Used by Home
     * to render exactly one next-leg row, and to power same-day Undo.
     */
    val manualCommuteLegProgressForTodayFlow: Flow<List<DeductedLegRef>> = preferencesFlow.map { preferences ->
        val todayKey = DeductionDayKey.today()
        if (preferences[MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY] == todayKey) {
            ManualCommuteLegProgressJson.deserialize(preferences[MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY])
        } else {
            emptyList()
        }
    }

    /**
     * Periods locked for today by pre-per-leg state. If a previous app version wrote
     * `manual_<period>_date == today` (period-total deduction) or if a stale legacy
     * automatic guard fired today, the whole period is treated as already deducted
     * so new per-leg deductions cannot double-charge for the same period today.
     */
    val legacyLockedCommutePeriodsForTodayFlow: Flow<Set<TripPeriod>> = preferencesFlow.map { preferences ->
        legacyLockedPeriodsForToday(preferences, DeductionDayKey.today())
    }

    suspend fun saveLastDeductionDate(type: TripPeriod, dateStr: String) {
        context.dataStore.edit { preferences ->
            val key = lastDeductionDateKey(type)
            preferences[key] = dateStr
        }
    }

    /**
     * Deduct the next enabled commute leg for [date]. Legs are visited in the order
     * "all enabled morning legs in configured order, then all enabled evening legs".
     * Disabled and zero-fare legs are skipped completely.
     *
     * Same-day duplicate protection:
     *   - A leg already present in the per-day progress JSON is never re-deducted.
     *   - A whole period is treated as already deducted today when either:
     *       * legacy `manual_<period>_date == today` (pre-per-leg install upgraded today), or
     *       * legacy `last_<period>_date == today` (stale automatic guard fired today).
     */
    suspend fun recordNextManualCommuteLegDeduction(
        date: LocalDate = LocalDate.now(),
        requiredPeriod: TripPeriod? = null
    ): ManualCommuteLegDeductionResult {
        val dayKey = DeductionDayKey.from(date)
        var result = ManualCommuteLegDeductionResult(
            legRef = null,
            date = dayKey,
            amount = 0,
            updatedBalance = DEFAULT_BALANCE,
            outcome = ManualCommuteLegDeductionOutcome.NO_ENABLED_LEGS
        )

        context.dataStore.edit { preferences ->
            preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] = true
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            preferences.remove(SKIP_DEDUCTION_DATE_KEY)

            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE

            val rawFareSettings = preferences[FARE_SETTINGS_JSON_KEY]
            val normalizedFareSettings = FareSettingsJson.deserialize(rawFareSettings).normalized()
            val normalizedFareSettingsJson = FareSettingsJson.serialize(normalizedFareSettings)
            if (rawFareSettings != normalizedFareSettingsJson) {
                preferences[FARE_SETTINGS_JSON_KEY] = normalizedFareSettingsJson
            }

            val sequence = ManualCommuteDayPlanner.enabledLegSequence(normalizedFareSettings)
            if (sequence.isEmpty()) {
                result = result.copy(
                    updatedBalance = currentBalance,
                    outcome = ManualCommuteLegDeductionOutcome.NO_ENABLED_LEGS
                )
                return@edit
            }

            val progress = progressForDay(preferences, dayKey)
            val legacyLockedPeriods = legacyLockedPeriodsForToday(preferences, dayKey)

            val nextLeg = ManualCommuteDayPlanner.nextLeg(
                fareSettings = normalizedFareSettings,
                deductedLegs = progress,
                legacyLockedPeriods = legacyLockedPeriods
            )

            if (nextLeg == null) {
                val outcome = if (legacyLockedPeriods.any { period ->
                        preferences[lastDeductionDateKey(period)] == dayKey &&
                            preferences[manualDeductionDateKey(period)] != dayKey
                    }) {
                    ManualCommuteLegDeductionOutcome.LEGACY_AUTOMATIC_ALREADY_DEDUCTED
                } else {
                    ManualCommuteLegDeductionOutcome.ALREADY_COMPLETE_TODAY
                }
                result = result.copy(
                    updatedBalance = currentBalance,
                    outcome = outcome
                )
                return@edit
            }

            if (requiredPeriod != null && nextLeg.period != requiredPeriod) {
                result = result.copy(
                    updatedBalance = currentBalance,
                    outcome = ManualCommuteLegDeductionOutcome.REQUESTED_PERIOD_NOT_NEXT
                )
                return@edit
            }

            val updatedBalance = currentBalance - nextLeg.fare
            val historyId = UUID.randomUUID().toString()
            val timestamp = System.currentTimeMillis()

            val historyEntry = ManualTripRecord(
                id = historyId,
                type = null,
                amount = nextLeg.fare,
                timestampMillis = timestamp,
                source = ManualTripHistorySource.fromTripPeriod(nextLeg.period),
                serviceDateKey = dayKey,
                balanceAfter = updatedBalance,
                legIndex = nextLeg.legIndex
            ).normalized()

            val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
            preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(
                listOf(historyEntry) + existingTrips
            )

            val updatedProgress = progress + DeductedLegRef(
                period = nextLeg.period,
                legIndex = nextLeg.legIndex,
                amount = nextLeg.fare,
                historyId = historyId,
                timestampMillis = timestamp
            )
            preferences[MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY] = dayKey
            preferences[MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY] =
                ManualCommuteLegProgressJson.serialize(updatedProgress)
            preferences[BALANCE_KEY] = updatedBalance
            preferences.remove(revertedDeductionDateKey(nextLeg.period))

            result = ManualCommuteLegDeductionResult(
                legRef = nextLeg,
                date = dayKey,
                amount = nextLeg.fare,
                updatedBalance = updatedBalance,
                outcome = ManualCommuteLegDeductionOutcome.DEDUCTED
            )
        }

        RouteZarLogger.log(
            context, "DEDUCT",
            "outcome=${result.outcome} leg=${result.legRef?.displayName() ?: "n/a"}" +
                " amount=${result.amount} balance-after=${result.updatedBalance} date=${result.date}"
        )
        return result
    }

    /**
     * Undo the most recently deducted commute leg for today. If today has any
     * per-leg progress, only that one leg's amount is refunded and its visible
     * history entry is removed. If only legacy period-level state from a previous
     * version exists for today, that period's recorded amount is refunded instead.
     */
    suspend fun reverseLatestManualCommuteLegDeductionForToday(
        date: LocalDate = LocalDate.now()
    ): ManualCommuteLegReversalResult {
        val dayKey = DeductionDayKey.from(date)
        var result = ManualCommuteLegReversalResult(
            legRef = null,
            date = dayKey,
            amount = 0,
            updatedBalance = DEFAULT_BALANCE,
            outcome = ManualCommuteLegReversalOutcome.NOT_DEDUCTED_TODAY
        )

        context.dataStore.edit { preferences ->
            preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] = true
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            preferences.remove(SKIP_DEDUCTION_DATE_KEY)

            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            val progress = progressForDay(preferences, dayKey)

            if (progress.isNotEmpty()) {
                val lastLeg = progress.last()
                val updatedBalance = currentBalance + lastLeg.amount
                preferences[BALANCE_KEY] = updatedBalance

                lastLeg.historyId?.let { historyId ->
                    val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
                    val updatedTrips = existingTrips.filter { trip -> trip.id != historyId }
                    preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(updatedTrips)
                }

                val updatedProgress = progress.dropLast(1)
                if (updatedProgress.isEmpty()) {
                    preferences.remove(MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY)
                    preferences.remove(MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY)
                } else {
                    preferences[MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY] =
                        ManualCommuteLegProgressJson.serialize(updatedProgress)
                }

                result = ManualCommuteLegReversalResult(
                    legRef = lastLeg,
                    date = dayKey,
                    amount = lastLeg.amount,
                    updatedBalance = updatedBalance,
                    outcome = ManualCommuteLegReversalOutcome.REVERSED
                )
                return@edit
            }

            // No per-leg progress today. Fall back to legacy period-level state from a
            // pre-per-leg install so the user can still undo today's commute charge.
            val legacyPeriod = listOf(TripPeriod.EVENING, TripPeriod.MORNING).firstOrNull { period ->
                preferences[manualDeductionDateKey(period)] == dayKey
            }

            if (legacyPeriod != null) {
                val amount = preferences[manualDeductionAmountKey(legacyPeriod)]
                    ?.takeIf { it > 0 } ?: 0
                val historyId = preferences[manualDeductionHistoryIdKey(legacyPeriod)]
                val updatedBalance = currentBalance + amount
                preferences[BALANCE_KEY] = updatedBalance

                historyId?.let {
                    val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
                    val updatedTrips = existingTrips.filter { trip -> trip.id != historyId }
                    preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(updatedTrips)
                }

                preferences.remove(manualDeductionDateKey(legacyPeriod))
                preferences.remove(manualDeductionAmountKey(legacyPeriod))
                preferences.remove(manualDeductionHistoryIdKey(legacyPeriod))

                result = ManualCommuteLegReversalResult(
                    legRef = DeductedLegRef(
                        period = legacyPeriod,
                        legIndex = -1,
                        amount = amount,
                        historyId = historyId,
                        timestampMillis = 0L
                    ),
                    date = dayKey,
                    amount = amount,
                    updatedBalance = updatedBalance,
                    outcome = ManualCommuteLegReversalOutcome.REVERSED
                )
                return@edit
            }

            result = result.copy(updatedBalance = currentBalance)
        }

        RouteZarLogger.log(
            context, "UNDO",
            "outcome=${result.outcome} amount=${result.amount}" +
                " balance-after=${result.updatedBalance} date=${result.date}"
        )
        return result
    }

    private fun progressForDay(
        preferences: Preferences,
        dayKey: String
    ): List<DeductedLegRef> {
        if (preferences[MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY] != dayKey) {
            return emptyList()
        }
        return ManualCommuteLegProgressJson.deserialize(
            preferences[MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY]
        )
    }

    private fun legacyLockedPeriodsForToday(
        preferences: Preferences,
        dayKey: String
    ): Set<TripPeriod> {
        // In manual-first mode, automatic deduction date keys (last_*_date) must NOT lock
        // manual commute controls. A stale WorkManager job from an older build can write
        // these keys even when automatic deductions are disabled, which would falsely hide
        // the Deduct button on the home screen.
        val manualFirstEnabled = preferences[MANUAL_FIRST_DEDUCTIONS_ENABLED_KEY] == true
        return TripPeriod.entries.filterTo(mutableSetOf()) { period ->
            preferences[manualDeductionDateKey(period)] == dayKey ||
                (!manualFirstEnabled && preferences[lastDeductionDateKey(period)] == dayKey)
        }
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

        RouteZarLogger.log(
            context, "AUTO",
            "applyRecurringDeductionIfEligible type=${type.storageValue}" +
                " date=${DeductionDayKey.from(date)} deducted=$didDeduct"
        )
        return didDeduct
    }

    suspend fun saveRemindersEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[REMINDERS_ENABLED_KEY] = enabled
        }
    }

    suspend fun saveMorningReminderTime(time: String) {
        context.dataStore.edit { preferences ->
            preferences[MORNING_REMINDER_TIME_KEY] = time
        }
    }

    suspend fun saveEveningReminderTime(time: String) {
        context.dataStore.edit { preferences ->
            preferences[EVENING_REMINDER_TIME_KEY] = time
        }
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

        // Legacy period-level state — only matches whole-period history entries.
        if (entry.legIndex == null) {
            val historyIdKey = manualDeductionHistoryIdKey(period)
            val storedHistoryId = preferences[historyIdKey]
            val storedDate = preferences[manualDeductionDateKey(period)]

            if (storedHistoryId == entry.id ||
                (storedHistoryId == null && storedDate == entry.serviceDateKey)
            ) {
                preferences.remove(manualDeductionDateKey(period))
                preferences.remove(manualDeductionAmountKey(period))
                preferences.remove(historyIdKey)
            }
        }

        // Per-leg progress entry — remove the matching leg from today's progress list
        // so the next-leg pointer recovers that slot.
        val progressDate = preferences[MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY]
        if (progressDate != null && progressDate == entry.serviceDateKey) {
            val progress = ManualCommuteLegProgressJson.deserialize(
                preferences[MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY]
            )
            val updatedProgress = progress.filterNot { leg -> leg.historyId == entry.id }
            if (updatedProgress.size != progress.size) {
                if (updatedProgress.isEmpty()) {
                    preferences.remove(MANUAL_COMMUTE_LEG_PROGRESS_DATE_KEY)
                    preferences.remove(MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY)
                } else {
                    preferences[MANUAL_COMMUTE_LEG_PROGRESS_JSON_KEY] =
                        ManualCommuteLegProgressJson.serialize(updatedProgress)
                }
            }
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

enum class ManualCommuteLegDeductionOutcome {
    DEDUCTED,
    ALREADY_COMPLETE_TODAY,
    LEGACY_AUTOMATIC_ALREADY_DEDUCTED,
    NO_ENABLED_LEGS,
    REQUESTED_PERIOD_NOT_NEXT
}

data class ManualCommuteLegDeductionResult(
    val legRef: EnabledLegRef?,
    val date: String,
    val amount: Int,
    val updatedBalance: Int,
    val outcome: ManualCommuteLegDeductionOutcome
) {
    val didDeduct: Boolean
        get() = outcome == ManualCommuteLegDeductionOutcome.DEDUCTED
}

enum class ManualCommuteLegReversalOutcome {
    REVERSED,
    NOT_DEDUCTED_TODAY
}

data class ManualCommuteLegReversalResult(
    val legRef: DeductedLegRef?,
    val date: String,
    val amount: Int,
    val updatedBalance: Int,
    val outcome: ManualCommuteLegReversalOutcome
) {
    val didReverse: Boolean
        get() = outcome == ManualCommuteLegReversalOutcome.REVERSED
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
