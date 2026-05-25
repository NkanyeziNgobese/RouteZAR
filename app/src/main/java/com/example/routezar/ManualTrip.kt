package com.example.routezar

import java.time.LocalDate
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

enum class ManualTripHistorySource(
    val storageValue: String,
    val displayName: String
) {
    ONCE_OFF("once_off", "Once-off trip"),
    MORNING_COMMUTE("morning_commute", "Morning commute"),
    EVENING_COMMUTE("evening_commute", "Evening commute");

    val tripPeriod: TripPeriod?
        get() = when (this) {
            ONCE_OFF -> null
            MORNING_COMMUTE -> TripPeriod.MORNING
            EVENING_COMMUTE -> TripPeriod.EVENING
        }

    companion object {
        fun fromStorageValue(value: String): ManualTripHistorySource? =
            entries.firstOrNull { it.storageValue == value }

        fun fromTripPeriod(period: TripPeriod): ManualTripHistorySource = when (period) {
            TripPeriod.MORNING -> MORNING_COMMUTE
            TripPeriod.EVENING -> EVENING_COMMUTE
        }
    }
}

data class ManualTripRecord(
    val id: String,
    val type: ManualTripType?,
    val amount: Int,
    val note: String = "",
    val timestampMillis: Long,
    val source: ManualTripHistorySource = ManualTripHistorySource.ONCE_OFF,
    val serviceDateKey: String? = null,
    val balanceAfter: Int? = null,
    val legIndex: Int? = null
) {
    fun normalized(): ManualTripRecord = copy(
        type = if (source == ManualTripHistorySource.ONCE_OFF) type else null,
        amount = amount.coerceAtLeast(0),
        note = note.trim(),
        serviceDateKey = serviceDateKey?.trim()?.takeIf { dateKey -> dateKey.isNotBlank() },
        legIndex = if (source == ManualTripHistorySource.ONCE_OFF) null else legIndex?.takeIf { index -> index >= 0 }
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
        id: String = UUID.randomUUID().toString(),
        plannedDate: LocalDate? = null
    ): ManualTripRecord? {
        val parsedAmount = amountOrNull ?: return null
        return ManualTripRecord(
            id = id,
            type = type,
            amount = parsedAmount,
            note = noteInput.trim(),
            timestampMillis = timestampMillis,
            serviceDateKey = plannedDate?.let(DeductionDayKey::from)
        )
    }
}

object ManualTripJson {
    private const val ID_KEY = "id"
    private const val SOURCE_KEY = "source"
    private const val TYPE_KEY = "type"
    private const val AMOUNT_KEY = "amount"
    private const val NOTE_KEY = "note"
    private const val TIMESTAMP_MILLIS_KEY = "timestampMillis"
    private const val SERVICE_DATE_KEY = "serviceDateKey"
    private const val BALANCE_AFTER_KEY = "balanceAfter"
    private const val LEG_INDEX_KEY = "legIndex"

    fun serialize(trips: List<ManualTripRecord>): String =
        JSONArray().apply {
            trips.forEach { trip ->
                val normalizedTrip = trip.normalized()
                val tripJson = JSONObject()
                    .put(ID_KEY, normalizedTrip.id)
                    .put(SOURCE_KEY, normalizedTrip.source.storageValue)
                    .put(AMOUNT_KEY, normalizedTrip.amount)
                    .put(NOTE_KEY, normalizedTrip.note)
                    .put(TIMESTAMP_MILLIS_KEY, normalizedTrip.timestampMillis)

                normalizedTrip.type?.let { type ->
                    tripJson.put(TYPE_KEY, type.storageValue)
                }
                normalizedTrip.serviceDateKey?.let { serviceDateKey ->
                    tripJson.put(SERVICE_DATE_KEY, serviceDateKey)
                }
                normalizedTrip.balanceAfter?.let { balanceAfter ->
                    tripJson.put(BALANCE_AFTER_KEY, balanceAfter)
                }
                normalizedTrip.legIndex?.let { legIndex ->
                    tripJson.put(LEG_INDEX_KEY, legIndex)
                }

                put(tripJson)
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
                    val source = if (tripJson.has(SOURCE_KEY)) {
                        ManualTripHistorySource.fromStorageValue(tripJson.optString(SOURCE_KEY))
                            ?: continue
                    } else {
                        ManualTripHistorySource.ONCE_OFF
                    }
                    val type = when (source) {
                        ManualTripHistorySource.ONCE_OFF ->
                            ManualTripType.fromStorageValue(tripJson.optString(TYPE_KEY))
                                ?: continue
                        ManualTripHistorySource.MORNING_COMMUTE,
                        ManualTripHistorySource.EVENING_COMMUTE -> null
                    }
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
                            timestampMillis = tripJson.optLong(TIMESTAMP_MILLIS_KEY, 0L),
                            source = source,
                            serviceDateKey = tripJson.optString(SERVICE_DATE_KEY)
                                .trim()
                                .takeIf { serviceDateKey -> serviceDateKey.isNotBlank() },
                            balanceAfter = if (
                                tripJson.has(BALANCE_AFTER_KEY) &&
                                !tripJson.isNull(BALANCE_AFTER_KEY)
                            ) {
                                tripJson.optInt(BALANCE_AFTER_KEY)
                            } else {
                                null
                            },
                            legIndex = if (
                                tripJson.has(LEG_INDEX_KEY) &&
                                !tripJson.isNull(LEG_INDEX_KEY)
                            ) {
                                tripJson.optInt(LEG_INDEX_KEY).takeIf { index -> index >= 0 }
                            } else {
                                null
                            }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
