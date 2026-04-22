package com.example.routezar

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class ManualTripType(
    val storageValue: String,
    val displayName: String
) {
    UBER("uber", "Uber"),
    TAXI("taxi", "Taxi"),
    CUSTOM("custom", "Custom");

    companion object {
        fun fromStorageValue(value: String): ManualTripType? =
            entries.firstOrNull { it.storageValue == value }
    }
}

data class ManualTripRecord(
    val id: String,
    val type: ManualTripType,
    val amount: Int,
    val note: String = "",
    val timestampMillis: Long
) {
    fun normalized(): ManualTripRecord = copy(
        amount = amount.coerceAtLeast(0),
        note = note.trim()
    )
}

data class ManualTripDraft(
    val type: ManualTripType = ManualTripType.UBER,
    val amountInput: String = "",
    val noteInput: String = ""
) {
    private val normalizedAmountInput: String
        get() = amountInput.trim()

    val validationError: String?
        get() {
            val parsedAmount = normalizedAmountInput.toIntOrNull()
            return when {
                normalizedAmountInput.isBlank() -> "Enter an amount."
                parsedAmount == null -> "Use a whole number."
                parsedAmount <= 0 -> "Amount must be greater than zero."
                else -> null
            }
        }

    val amountOrNull: Int?
        get() = normalizedAmountInput.toIntOrNull()?.takeIf { amount -> amount > 0 }

    fun toRecordOrNull(
        timestampMillis: Long = System.currentTimeMillis(),
        id: String = UUID.randomUUID().toString()
    ): ManualTripRecord? {
        val parsedAmount = amountOrNull ?: return null
        return ManualTripRecord(
            id = id,
            type = type,
            amount = parsedAmount,
            note = noteInput.trim(),
            timestampMillis = timestampMillis
        )
    }
}

object ManualTripJson {
    private const val ID_KEY = "id"
    private const val TYPE_KEY = "type"
    private const val AMOUNT_KEY = "amount"
    private const val NOTE_KEY = "note"
    private const val TIMESTAMP_MILLIS_KEY = "timestampMillis"

    fun serialize(trips: List<ManualTripRecord>): String =
        JSONArray().apply {
            trips.forEach { trip ->
                val normalizedTrip = trip.normalized()
                put(
                    JSONObject()
                        .put(ID_KEY, normalizedTrip.id)
                        .put(TYPE_KEY, normalizedTrip.type.storageValue)
                        .put(AMOUNT_KEY, normalizedTrip.amount)
                        .put(NOTE_KEY, normalizedTrip.note)
                        .put(TIMESTAMP_MILLIS_KEY, normalizedTrip.timestampMillis)
                )
            }
        }.toString()

    fun deserialize(rawValue: String?): List<ManualTripRecord> {
        if (rawValue.isNullOrBlank()) {
            return emptyList()
        }

        return runCatching {
            val jsonArray = JSONArray(rawValue)
            buildList {
                for (index in 0 until jsonArray.length()) {
                    val tripJson = jsonArray.optJSONObject(index) ?: continue
                    val type = ManualTripType.fromStorageValue(
                        tripJson.optString(TYPE_KEY)
                    ) ?: continue
                    val amount = tripJson.optInt(AMOUNT_KEY, 0)
                    if (amount <= 0) {
                        continue
                    }

                    add(
                        ManualTripRecord(
                            id = tripJson.optString(ID_KEY),
                            type = type,
                            amount = amount,
                            note = tripJson.optString(NOTE_KEY).trim(),
                            timestampMillis = tripJson.optLong(TIMESTAMP_MILLIS_KEY, 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
