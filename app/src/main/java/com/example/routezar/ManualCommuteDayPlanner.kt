package com.example.routezar

import org.json.JSONArray
import org.json.JSONObject

/**
 * One enabled fare leg in the per-day deduction sequence.
 *
 * The sequence is: all enabled morning legs in configured order, then all enabled
 * evening legs in configured order. Disabled legs and zero-fare legs are filtered
 * out at the planner level so the home UI never proposes a no-op deduction.
 */
data class EnabledLegRef(
    val period: TripPeriod,
    val legIndex: Int,
    val fare: Int
) {
    fun displayName(): String = when (period) {
        TripPeriod.MORNING -> "Morning leg ${legIndex + 1}"
        TripPeriod.EVENING -> "Evening leg ${legIndex + 1}"
    }
}

/**
 * One leg that has already been deducted today. Stored in the per-day progress JSON
 * so Home can recover the exact next leg after a restart and Undo can refund the
 * most recent leg without touching earlier ones.
 */
data class DeductedLegRef(
    val period: TripPeriod,
    val legIndex: Int,
    val amount: Int,
    val historyId: String?,
    val timestampMillis: Long
)

object ManualCommuteDayPlanner {

    fun enabledLegSequence(fareSettings: FareSettings): List<EnabledLegRef> = buildList {
        fareSettings.morningTripLegs.forEachIndexed { index, leg ->
            if (leg.isEnabled && leg.fare > 0) {
                add(EnabledLegRef(TripPeriod.MORNING, index, leg.fare))
            }
        }
        fareSettings.eveningTripLegs.forEachIndexed { index, leg ->
            if (leg.isEnabled && leg.fare > 0) {
                add(EnabledLegRef(TripPeriod.EVENING, index, leg.fare))
            }
        }
    }

    /**
     * Find the next enabled leg that has not yet been deducted today. Periods listed
     * in [legacyLockedPeriods] are treated as fully deducted (they came from a
     * pre-per-leg install or a stale automatic guard).
     */
    fun nextLeg(
        fareSettings: FareSettings,
        deductedLegs: List<DeductedLegRef>,
        legacyLockedPeriods: Set<TripPeriod>
    ): EnabledLegRef? {
        val deductedKeys = deductedLegs.map { it.period to it.legIndex }.toSet()
        return enabledLegSequence(fareSettings).firstOrNull { ref ->
            ref.period !in legacyLockedPeriods &&
                (ref.period to ref.legIndex) !in deductedKeys
        }
    }

    fun isCompleteForToday(
        fareSettings: FareSettings,
        deductedLegs: List<DeductedLegRef>,
        legacyLockedPeriods: Set<TripPeriod>
    ): Boolean = nextLeg(fareSettings, deductedLegs, legacyLockedPeriods) == null
}

object ManualCommuteLegProgressJson {
    private const val PERIOD_KEY = "period"
    private const val LEG_INDEX_KEY = "legIndex"
    private const val AMOUNT_KEY = "amount"
    private const val HISTORY_ID_KEY = "historyId"
    private const val TIMESTAMP_KEY = "timestampMillis"

    fun serialize(entries: List<DeductedLegRef>): String =
        JSONArray().apply {
            entries.forEach { entry ->
                val obj = JSONObject()
                    .put(PERIOD_KEY, entry.period.storageValue)
                    .put(LEG_INDEX_KEY, entry.legIndex)
                    .put(AMOUNT_KEY, entry.amount)
                    .put(TIMESTAMP_KEY, entry.timestampMillis)
                entry.historyId?.let { obj.put(HISTORY_ID_KEY, it) }
                put(obj)
            }
        }.toString()

    fun deserialize(rawValue: String?): List<DeductedLegRef> {
        if (rawValue.isNullOrBlank()) {
            return emptyList()
        }

        return runCatching {
            val array = JSONArray(rawValue)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val period = TripPeriod.fromStorageValue(obj.optString(PERIOD_KEY)) ?: continue
                    val legIndex = obj.optInt(LEG_INDEX_KEY, -1)
                    if (legIndex < 0) continue
                    val amount = obj.optInt(AMOUNT_KEY, 0)
                    if (amount <= 0) continue
                    val historyId = obj.optString(HISTORY_ID_KEY)
                        .trim()
                        .takeIf { value -> value.isNotBlank() }
                    val timestamp = obj.optLong(TIMESTAMP_KEY, 0L)
                    add(
                        DeductedLegRef(
                            period = period,
                            legIndex = legIndex,
                            amount = amount,
                            historyId = historyId,
                            timestampMillis = timestamp
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
