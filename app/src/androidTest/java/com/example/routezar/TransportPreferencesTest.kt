package com.example.routezar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TransportPreferencesTest {

    private lateinit var context: Context
    private lateinit var transportPrefs: TransportPreferences

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        transportPrefs = TransportPreferences(context)
        
        // Reset state for tests
        runBlocking {
            // Need to clear DataStore or at least reset values. 
            // For simplicity, let's just reverse all existing trips and reset balance.
            val currentTrips = transportPrefs.manualTripsFlow.first()
            currentTrips.forEach { trip ->
                transportPrefs.reverseManualTrip(trip.id)
            }
            transportPrefs.saveBalance(1500)
        }
    }

    @Test
    fun reverseManualTrip_restoresBalanceAndRemovesTrip() = runBlocking {
        // Initial state
        val initialBalance = transportPrefs.balanceFlow.first()
        val initialTrips = transportPrefs.manualTripsFlow.first()
        assertTrue(initialTrips.isEmpty())
        
        // 1. Record a trip
        val tripId = UUID.randomUUID().toString()
        val trip = ManualTripRecord(
            id = tripId,
            type = ManualTripType.UBER,
            amount = 150,
            note = "Test trip",
            timestampMillis = System.currentTimeMillis()
        )
        val balanceAfterTrip = transportPrefs.recordManualTrip(trip)
        
        assertEquals(initialBalance - 150, balanceAfterTrip)
        val tripsAfterAdd = transportPrefs.manualTripsFlow.first()
        assertEquals(1, tripsAfterAdd.size)
        assertEquals(tripId, tripsAfterAdd[0].id)
        
        // 2. Reverse the trip
        val balanceAfterReverse = transportPrefs.reverseManualTrip(tripId)
        
        // 3. Verify balance restored and trip removed
        assertEquals(initialBalance, balanceAfterReverse)
        
        val tripsAfterReverse = transportPrefs.manualTripsFlow.first()
        assertTrue(tripsAfterReverse.isEmpty())
    }
}
