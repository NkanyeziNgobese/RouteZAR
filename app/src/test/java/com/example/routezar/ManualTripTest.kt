package com.example.routezar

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
    fun deserialize_blankValue_returnsEmptyList() {
        assertTrue(ManualTripJson.deserialize(null).isEmpty())
        assertTrue(ManualTripJson.deserialize("").isEmpty())
    }
}
