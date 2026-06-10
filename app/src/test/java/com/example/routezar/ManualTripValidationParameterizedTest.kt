package com.example.routezar

import java.util.stream.Stream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

class ManualTripValidationParameterizedTest {

    // ── Amount validation extended edge cases ─────────────────────────────────
    //
    // ManualTripTest already covers: "", "abc", "0", "-25", "45".
    // These cases extend coverage to decimals, whitespace-only, and boundaries.
    // ManualTripDraft trims amountInput before evaluating, so whitespace → blank.

    data class ValidationCase(
        val input: String,
        val expectedError: String?
    ) {
        override fun toString() = "\"$input\" → ${expectedError ?: "valid"}"
    }

    data class TripTypeCase(
        val type: ManualTripType,
        val amount: String
    ) {
        override fun toString() = "${type.name} amount=$amount"
    }

    companion object {
        @JvmStatic
        fun validationCases(): Stream<ValidationCase> = Stream.of(
            // Decimal inputs fail the Int parse
            ValidationCase("1.5", "Use a whole number."),
            ValidationCase("100.0", "Use a whole number."),
            ValidationCase("22.50", "Use a whole number."),
            ValidationCase("-1.5", "Use a whole number."),
            // Whitespace-only trims to blank
            ValidationCase("   ", "Enter an amount."),
            ValidationCase("\t", "Enter an amount."),
            // Large and boundary valid amounts
            ValidationCase("1", null),
            ValidationCase("999", null),
            ValidationCase("1000000", null)
        )

        @JvmStatic
        fun tripTypeCases(): Stream<TripTypeCase> = Stream.of(
            TripTypeCase(ManualTripType.UBER, "120"),
            TripTypeCase(ManualTripType.TAXI, "35"),
            TripTypeCase(ManualTripType.CUSTOM, "200")
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validationCases")
    fun draftValidation_extendedAmountEdgeCases(case: ValidationCase) {
        assertEquals(
            case.expectedError,
            ManualTripDraft(amountInput = case.input).validationError
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tripTypeCases")
    fun toRecordOrNull_producesRecordForEachTripType(case: TripTypeCase) {
        val record = ManualTripDraft(type = case.type, amountInput = case.amount)
            .toRecordOrNull(timestampMillis = 1000L, id = "t-${case.type.name.lowercase()}")
        assertNotNull(record, "expected non-null record for ${case.type}")
        assertEquals(case.type, record!!.type)
        assertEquals(case.amount.trim().toInt(), record.amount)
        assertNull(record.serviceDateKey)
        assertEquals(ManualTripHistorySource.ONCE_OFF, record.source)
    }
}
