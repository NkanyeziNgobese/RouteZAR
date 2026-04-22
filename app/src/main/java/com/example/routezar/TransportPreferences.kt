package com.example.routezar

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// extension property to create and hold the DataStore instance
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "transport_prefs")

class TransportPreferences(private val context: Context) {

    companion object {
        private const val DEFAULT_BALANCE = 205
        val BALANCE_KEY = intPreferencesKey("balance")
        private val LEGACY_SKIP_TODAY_KEY = booleanPreferencesKey("skip_today")
        val SKIP_DEDUCTION_DATE_KEY = stringPreferencesKey("skip_deduction_date")
        val LAST_MORNING_DEDUCTION_DATE_KEY = stringPreferencesKey("last_morning_date")
        val LAST_EVENING_DEDUCTION_DATE_KEY = stringPreferencesKey("last_evening_date")
        val FARE_SETTINGS_JSON_KEY = stringPreferencesKey("fare_settings_json")
        val MANUAL_TRIPS_JSON_KEY = stringPreferencesKey("manual_trips_json")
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

    suspend fun saveBalance(balance: Int) {
        context.dataStore.edit { preferences ->
            preferences[BALANCE_KEY] = balance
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

    suspend fun migrateLegacySkipTodayIfNeeded() {
        val todayKey = DeductionDayKey.today()
        context.dataStore.edit { preferences ->
            if (preferences[SKIP_DEDUCTION_DATE_KEY] == null && preferences[LEGACY_SKIP_TODAY_KEY] == true) {
                preferences[SKIP_DEDUCTION_DATE_KEY] = todayKey
            }
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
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

    suspend fun recordManualTrip(trip: ManualTripRecord): Int {
        val normalizedTrip = trip.normalized()
        require(normalizedTrip.amount > 0) {
            "Manual trip amount must be greater than zero."
        }

        var updatedBalance = 0

        context.dataStore.edit { preferences ->
            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            updatedBalance = currentBalance - normalizedTrip.amount
            preferences[BALANCE_KEY] = updatedBalance

            val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
            preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(
                listOf(normalizedTrip) + existingTrips
            )
        }

        return updatedBalance
    }

    suspend fun reverseManualTrip(tripId: String): Int {
        var updatedBalance = 0

        context.dataStore.edit { preferences ->
            val existingTrips = ManualTripJson.deserialize(preferences[MANUAL_TRIPS_JSON_KEY])
            val tripToReverse = existingTrips.find { it.id == tripId }
            
            val currentBalance = preferences[BALANCE_KEY] ?: DEFAULT_BALANCE
            if (tripToReverse != null) {
                updatedBalance = currentBalance + tripToReverse.amount
                preferences[BALANCE_KEY] = updatedBalance
                
                val updatedTrips = existingTrips.filter { it.id != tripId }
                preferences[MANUAL_TRIPS_JSON_KEY] = ManualTripJson.serialize(updatedTrips)
            } else {
                updatedBalance = currentBalance
            }
        }

        return updatedBalance
    }

    fun lastDeductionDateFlow(type: TripPeriod): Flow<String> = preferencesFlow.map { preferences ->
        val key = lastDeductionDateKey(type)
        preferences[key] ?: ""
    }

    suspend fun saveLastDeductionDate(type: TripPeriod, dateStr: String) {
        context.dataStore.edit { preferences ->
            val key = lastDeductionDateKey(type)
            preferences[key] = dateStr
        }
    }

    suspend fun applyRecurringDeductionIfEligible(type: TripPeriod, date: LocalDate): Boolean {
        val dayKey = DeductionDayKey.from(date)
        var didDeduct = false

        context.dataStore.edit { preferences ->
            if (effectiveSkipDeductionDate(preferences, dayKey) == dayKey) {
                if (preferences[SKIP_DEDUCTION_DATE_KEY] == null && preferences[LEGACY_SKIP_TODAY_KEY] == true) {
                    preferences[SKIP_DEDUCTION_DATE_KEY] = dayKey
                }
                preferences.remove(LEGACY_SKIP_TODAY_KEY)
                return@edit
            }

            val lastDeductionKey = lastDeductionDateKey(type)
            if (preferences[lastDeductionKey] == dayKey) {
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
            preferences.remove(LEGACY_SKIP_TODAY_KEY)
            didDeduct = true
        }

        return didDeduct
    }

    private fun lastDeductionDateKey(type: TripPeriod): Preferences.Key<String> = when (type) {
        TripPeriod.MORNING -> LAST_MORNING_DEDUCTION_DATE_KEY
        TripPeriod.EVENING -> LAST_EVENING_DEDUCTION_DATE_KEY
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
