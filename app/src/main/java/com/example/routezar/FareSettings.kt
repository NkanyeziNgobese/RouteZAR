package com.example.routezar

import org.json.JSONArray
import org.json.JSONObject

internal const val DEFAULT_TAXI_LEG_FARE = 22

enum class TripPeriod(val storageValue: String) {
    MORNING("morning"),
    EVENING("evening");

    companion object {
        fun fromStorageValue(value: String): TripPeriod? =
            entries.firstOrNull { it.storageValue == value }
    }
}

data class TripLeg(
    val fare: Int,
    val isEnabled: Boolean = true
)

data class FareSettings(
    val morningTripLegs: List<TripLeg> = defaultMorningTripLegs(),
    val eveningTripLegs: List<TripLeg> = defaultEveningTripLegs()
) {
    val totalMorningDeduction: Int
        get() = morningTripLegs.totalEnabledFare()

    val totalEveningDeduction: Int
        get() = eveningTripLegs.totalEnabledFare()

    val totalDailyDeduction: Int
        get() = totalMorningDeduction + totalEveningDeduction

    fun tripLegsFor(period: TripPeriod): List<TripLeg> = when (period) {
        TripPeriod.MORNING -> morningTripLegs
        TripPeriod.EVENING -> eveningTripLegs
    }

    fun totalFor(period: TripPeriod): Int = when (period) {
        TripPeriod.MORNING -> totalMorningDeduction
        TripPeriod.EVENING -> totalEveningDeduction
    }

    fun normalized(): FareSettings = copy(
        morningTripLegs = morningTripLegs.normalizedTripLegs(),
        eveningTripLegs = eveningTripLegs.normalizedTripLegs()
    )

    companion object {
        fun default(): FareSettings = FareSettings()

        fun defaultMorningTripLegs(): List<TripLeg> =
            listOf(
                TripLeg(fare = DEFAULT_TAXI_LEG_FARE),
                TripLeg(fare = DEFAULT_TAXI_LEG_FARE)
            )

        fun defaultEveningTripLegs(): List<TripLeg> =
            listOf(
                TripLeg(fare = DEFAULT_TAXI_LEG_FARE),
                TripLeg(fare = DEFAULT_TAXI_LEG_FARE)
            )
    }
}

private fun TripLeg.normalized(): TripLeg = copy(fare = fare.coerceAtLeast(0))

private fun List<TripLeg>.normalizedTripLegs(): List<TripLeg> = map(TripLeg::normalized)

private fun List<TripLeg>.totalEnabledFare(): Int =
    sumOf { leg -> if (leg.isEnabled) leg.fare.coerceAtLeast(0) else 0 }

object FareSettingsJson {
    private const val MORNING_TRIP_LEGS_KEY = "morningTripLegs"
    private const val EVENING_TRIP_LEGS_KEY = "eveningTripLegs"
    private const val FARE_KEY = "fare"
    private const val ENABLED_KEY = "isEnabled"

    fun serialize(settings: FareSettings): String {
        val normalizedSettings = settings.normalized()
        return JSONObject()
            .put(MORNING_TRIP_LEGS_KEY, normalizedSettings.morningTripLegs.toJsonArray())
            .put(EVENING_TRIP_LEGS_KEY, normalizedSettings.eveningTripLegs.toJsonArray())
            .toString()
    }

    fun deserialize(rawValue: String?): FareSettings {
        if (rawValue.isNullOrBlank()) {
            return FareSettings.default()
        }

        return runCatching {
            val jsonObject = JSONObject(rawValue)
            FareSettings(
                morningTripLegs = jsonObject.optTripLegs(MORNING_TRIP_LEGS_KEY),
                eveningTripLegs = jsonObject.optTripLegs(EVENING_TRIP_LEGS_KEY)
            ).normalized()
        }.getOrElse {
            FareSettings.default()
        }
    }

    private fun List<TripLeg>.toJsonArray(): JSONArray =
        JSONArray().apply {
            forEach { tripLeg ->
                put(
                    JSONObject()
                        .put(FARE_KEY, tripLeg.fare.coerceAtLeast(0))
                        .put(ENABLED_KEY, tripLeg.isEnabled)
                )
            }
        }

    private fun JSONObject.optTripLegs(key: String): List<TripLeg> {
        // Missing or malformed trip arrays resolve to an empty trip so we never
        // recreate deductions the user did not explicitly configure.
        if (!has(key)) {
            return emptyList()
        }

        return optJSONArray(key).toTripLegs()
    }

    private fun JSONArray?.toTripLegs(): List<TripLeg> {
        if (this == null) {
            return emptyList()
        }

        val legs = mutableListOf<TripLeg>()
        for (index in 0 until length()) {
            val legJson = optJSONObject(index) ?: continue
            legs += TripLeg(
                fare = legJson.optInt(FARE_KEY, 0).coerceAtLeast(0),
                isEnabled = legJson.optBoolean(ENABLED_KEY, true)
            )
        }
        return legs
    }
}
