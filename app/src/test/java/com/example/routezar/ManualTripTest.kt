package com.example.routezar

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualTripTest {
    @Test
    fun draftValidation_rejectsBlankInvalidAndNonPositiveAmounts() {
        assertEquals("Enter an amount.", ManualTripDraft(amountInput = "").validationError)
        assertEquals("Use a whole number.", ManualTripDraft(amountInput = "abc").validationError)
        assertEquals(
            "Amount must be greater than zero.",
            ManualTripDraft(amountInput = "0").validationError
        )
        assertEquals(
            "Amount must be greater than zero.",
            ManualTripDraft(amountInput = "-25").validationError
        )
        assertNull(ManualTripDraft(amountInput = "45").validationError)
    }

    @Test
    fun toRecordOrNull_trimsNoteAndUsesPositiveAmount() {
        val trip = ManualTripDraft(
            type = ManualTripType.CUSTOM,
            amountInput = " 95 ",
            noteInput = "  Airport run  "
        ).toRecordOrNull(
            timestampMillis = 123456789L,
            id = "trip-1"
        )

        requireNotNull(trip)
        assertEquals(
            ManualTripRecord(
                id = "trip-1",
                type = ManualTripType.CUSTOM,
                amount = 95,
                note = "Airport run",
                timestampMillis = 123456789L
            ),
            trip
        )
    }

    @Test
    fun serializeAndDeserialize_preserveValidTrips() {
        val originalTrips = listOf(
            ManualTripRecord(
                id = "trip-1",
                type = ManualTripType.UBER,
                amount = 120,
                note = "Late shift",
                timestampMillis = 1000L
            ),
            ManualTripRecord(
                id = "trip-2",
                type = ManualTripType.TAXI,
                amount = 35,
                note = "",
                timestampMillis = 2000L
            )
        )

        val restoredTrips = ManualTripJson.deserialize(
            ManualTripJson.serialize(originalTrips)
        )

        assertEquals(originalTrips, restoredTrips)
    }

    @Test
    fun serializeAndDeserialize_preserveCommuteDeductionsAndBalanceSnapshots() {
        val originalTrips = listOf(
            ManualTripRecord(
                id = "morning-1",
                type = null,
                amount = 44,
                timestampMillis = 3000L,
                source = ManualTripHistorySource.MORNING_COMMUTE,
                serviceDateKey = "2026-04-27",
                balanceAfter = 456
            )
        )

        val restoredTrips = ManualTripJson.deserialize(
            ManualTripJson.serialize(originalTrips)
        )

        assertEquals(originalTrips, restoredTrips)
    }

    @Test
    fun deserialize_legacyTripsWithoutSource_readAsOnceOffTrips() {
        val restoredTrips = ManualTripJson.deserialize(
            """
                [
                  {
                    "id": "trip-1",
                    "type": "taxi",
                    "amount": 35,
                    "note": "Legacy",
                    "timestampMillis": 2000
                  }
                ]
            """.trimIndent()
        )

        val restoredTrip = restoredTrips.single()
        assertEquals("trip-1", restoredTrip.id)
        assertEquals(ManualTripHistorySource.ONCE_OFF, restoredTrip.source)
        assertEquals(ManualTripType.TAXI, restoredTrip.type)
        assertEquals(35, restoredTrip.amount)
        assertEquals("Legacy", restoredTrip.note)
        assertEquals(2000L, restoredTrip.timestampMillis)
        assertNull(restoredTrip.balanceAfter)
    }

    @Test
    fun deserialize_skipsInvalidTripEntries() {
        val restoredTrips = ManualTripJson.deserialize(
            """
                [
                  {
                    "id": "trip-1",
                    "type": "uber",
                    "amount": 80,
                    "note": "Valid",
                    "timestampMillis": 5000
                  },
                  {
                    "id": "trip-2",
                    "type": "spaceship",
                    "amount": 50,
                    "note": "Unknown type",
                    "timestampMillis": 6000
                  },
                  {
                    "id": "trip-3",
                    "type": "taxi",
                    "amount": 0,
                    "note": "Zero",
                    "timestampMillis": 7000
                  }
                ]
            """.trimIndent()
        )

        assertEquals(1, restoredTrips.size)
        assertEquals("trip-1", restoredTrips.single().id)
        assertEquals(ManualTripType.UBER, restoredTrips.single().type)
        assertEquals(80, restoredTrips.single().amount)
        assertEquals("Valid", restoredTrips.single().note)
        assertEquals(5000L, restoredTrips.single().timestampMillis)
    }

    @Test
    fun toRecordOrNull_setsServiceDateKeyFromPlannedDate() {
        val plannedDate = LocalDate.of(2026, 6, 1)
        val trip = ManualTripDraft(
            type = ManualTripType.UBER,
            amountInput = "120",
            noteInput = "Concert"
        ).toRecordOrNull(
            timestampMillis = 555L,
            id = "trip-planned",
            plannedDate = plannedDate
        )

        requireNotNull(trip)
        assertEquals("2026-06-01", trip.serviceDateKey)
        assertEquals(ManualTripHistorySource.ONCE_OFF, trip.source)
        assertEquals(ManualTripType.UBER, trip.type)
        assertEquals(120, trip.amount)
    }

    @Test
    fun toRecordOrNull_withoutPlannedDate_leavesServiceDateKeyNull() {
        val trip = ManualTripDraft(
            type = ManualTripType.TAXI,
            amountInput = "40"
        ).toRecordOrNull(id = "trip-no-date")

        requireNotNull(trip)
        assertNull(trip.serviceDateKey)
    }

    @Test
    fun serializeAndDeserialize_preserveOnceOffPlannedDate() {
        val originalTrips = listOf(
            ManualTripRecord(
                id = "planned-1",
                type = ManualTripType.CUSTOM,
                amount = 60,
                note = "Future ride",
                timestampMillis = 8000L,
                serviceDateKey = "2026-07-15"
            )
        )

        val restoredTrips = ManualTripJson.deserialize(
            ManualTripJson.serialize(originalTrips)
        )

        assertEquals(originalTrips, restoredTrips)
    }

    @Test
    fun deserialize_blankValue_returnsEmptyList() {
        assertTrue(ManualTripJson.deserialize(null).isEmpty())
        assertTrue(ManualTripJson.deserialize("").isEmpty())
    }
}
