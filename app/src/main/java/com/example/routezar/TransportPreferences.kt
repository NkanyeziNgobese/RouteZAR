package com.example.routezar

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// extension property to create and hold the DataStore instance
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "transport_prefs")

class TransportPreferences(private val context: Context) {

    companion object {
        val BALANCE_KEY = intPreferencesKey("balance")
        val SKIP_TODAY_KEY = booleanPreferencesKey("skip_today")
        val LAST_MORNING_DEDUCTION_DATE_KEY = stringPreferencesKey("last_morning_date")
        val LAST_EVENING_DEDUCTION_DATE_KEY = stringPreferencesKey("last_evening_date")
    }

    val balanceFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[BALANCE_KEY] ?: 1500
    }

    val skipTodayFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[SKIP_TODAY_KEY] ?: false
    }

    suspend fun saveBalance(balance: Int) {
        context.dataStore.edit { preferences ->
            preferences[BALANCE_KEY] = balance
        }
    }

    suspend fun saveSkipToday(skipToday: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SKIP_TODAY_KEY] = skipToday
        }
    }

    fun lastDeductionDateFlow(type: String): Flow<String> = context.dataStore.data.map { preferences ->
        val key = if (type == "morning") LAST_MORNING_DEDUCTION_DATE_KEY else LAST_EVENING_DEDUCTION_DATE_KEY
        preferences[key] ?: ""
    }

    suspend fun saveLastDeductionDate(type: String, dateStr: String) {
        context.dataStore.edit { preferences ->
            val key = if (type == "morning") LAST_MORNING_DEDUCTION_DATE_KEY else LAST_EVENING_DEDUCTION_DATE_KEY
            preferences[key] = dateStr
        }
    }
}
