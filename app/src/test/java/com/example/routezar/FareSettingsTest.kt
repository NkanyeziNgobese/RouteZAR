package com.example.routezar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FareSettingsTest {
    @Test
    fun defaultFareSettings_matchCurrentDeductionBehavior() {
        val fareSettings = FareSettings.default()

        assertEquals(44, fareSettings.totalMorningDeduction)
        assertEquals(44, fareSettings.totalEveningDeduction)
        assertEquals(88, fareSettings.totalDailyDeduction)
    }

    @Test
    fun deductionTotals_onlyCountEnabledLegs() {
        val fareSettings = FareSettings(
            morningTripLegs = listOf(
                TripLeg(fare = 18),
                TripLeg(fare = 12, isEnabled = false),
                TripLeg(fare = 9)
            ),
            eveningTripLegs = listOf(
                TripLeg(fare = 20, isEnabled = false),
                TripLeg(fare = 16)
            )
        )

        assertEquals(27, fareSettings.totalMorningDeduction)
        assertEquals(16, fareSettings.totalEveningDeduction)
        assertEquals(43, fareSettings.totalDailyDeduction)
    }

    @Test
    fun normalizedSettings_clampNegativeFares_andPreserveIntentionalEmptyTrips() {
        val normalizedSettings = FareSettings(
            morningTripLegs = listOf(
                TripLeg(fare = -12),
                TripLeg(fare = 5, isEnabled = false)
            ),
            eveningTripLegs = emptyList()
        ).normalized()

        assertEquals(
            listOf(
                TripLeg(fare = 0),
                TripLeg(fare = 5, isEnabled = false)
            ),
            normalizedSettings.morningTripLegs
        )
        assertTrue(normalizedSettings.eveningTripLegs.isEmpty())
        assertEquals(0, normalizedSettings.totalMorningDeduction)
        assertEquals(0, normalizedSettings.totalEveningDeduction)
        assertEquals(0, normalizedSettings.totalDailyDeduction)
    }

    @Test
    fun serializeAndDeserialize_preserveZeroTotalTrips() {
        val originalSettings = FareSettings(
            morningTripLegs = emptyList(),
            eveningTripLegs = listOf(
                TripLeg(fare = 0),
                TripLeg(fare = 30, isEnabled = false)
            )
        )

        val restoredSettings = FareSettingsJson.deserialize(
            FareSettingsJson.serialize(originalSettings)
        )

        assertTrue(restoredSettings.morningTripLegs.isEmpty())
        assertEquals(
            listOf(
                TripLeg(fare = 0),
                TripLeg(fare = 30, isEnabled = false)
            ),
            restoredSettings.eveningTripLegs
        )
        assertEquals(0, restoredSettings.totalMorningDeduction)
        assertEquals(0, restoredSettings.totalEveningDeduction)
    }

    @Test
    fun deserialize_blankValue_returnsDefaultSettings() {
        val fareSettings = FareSettingsJson.deserialize(null)

        assertEquals(FareSettings.default(), fareSettings)
    }

    @Test
    fun deserialize_partialTripData_resolvesMissingTripsToZeroInsteadOfDefaults() {
        val fareSettings = FareSettingsJson.deserialize(
            """
                {
                  "morningTripLegs": [
                    { "fare": 18, "isEnabled": true },
                    { "fare": -5, "isEnabled": true }
                  ]
                }
            """.trimIndent()
        )

        assertEquals(
            listOf(
                TripLeg(fare = 18),
                TripLeg(fare = 0)
            ),
            fareSettings.morningTripLegs
        )
        assertTrue(fareSettings.eveningTripLegs.isEmpty())
        assertEquals(18, fareSettings.totalMorningDeduction)
        assertEquals(0, fareSettings.totalEveningDeduction)
    }

    @Test
    fun deserialize_malformedJson_returnsDefaultSettings() {
        val fareSettings = FareSettingsJson.deserialize("not-json")

        assertEquals(FareSettings.default(), fareSettings)
    }
}
