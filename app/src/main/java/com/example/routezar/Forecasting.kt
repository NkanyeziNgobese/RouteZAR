package com.example.routezar

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private const val DEFAULT_PAYDAY_DAY_OF_MONTH = 25

data class PaydayPolicy(
    val dayOfMonth: Int = DEFAULT_PAYDAY_DAY_OF_MONTH,
    val observedPaydayRule: ObservedPaydayRule = ObservedPaydayRule.PREVIOUS_FRIDAY
)

enum class ObservedPaydayRule {
    PREVIOUS_FRIDAY
}

data class ForecastResult(
    val observedPayday: Calendar,
    val remainingWorkdays: Int,
    val projectedCommuteCost: Int,
    val isBalanceSufficient: Boolean,
    val shortfallAmount: Int,
    val runOutDate: Calendar?
) {
    val requiredTopUpAmount: Int
        get() = if (isBalanceSufficient) 0 else shortfallAmount
}

object PaydayForecasting {
    fun calculateForecast(
        balance: Int,
        fareSettings: FareSettings,
        today: Calendar = Calendar.getInstance(),
        paydayPolicy: PaydayPolicy = PaydayPolicy()
    ): ForecastResult {
        val normalizedToday = today.atStartOfDay()
        val observedPayday = findNextPayday(
            today = normalizedToday,
            paydayPolicy = paydayPolicy
        )
        val dailyCommuteCost = fareSettings.normalized().totalDailyDeduction
        val remainingWorkdays = countRemainingWorkdays(normalizedToday, observedPayday)
        val projectedCommuteCost = dailyCommuteCost * remainingWorkdays
        val shortfallAmount = (projectedCommuteCost - balance).coerceAtLeast(0)

        return ForecastResult(
            observedPayday = observedPayday,
            remainingWorkdays = remainingWorkdays,
            projectedCommuteCost = projectedCommuteCost,
            isBalanceSufficient = shortfallAmount == 0,
            shortfallAmount = shortfallAmount,
            runOutDate = estimateRunOutDate(
                balance = balance,
                dailyCommuteCost = dailyCommuteCost,
                today = normalizedToday,
                payday = observedPayday
            )
        )
    }

    fun findNextPayday(
        today: Calendar,
        paydayPolicy: PaydayPolicy = PaydayPolicy()
    ): Calendar {
        require(paydayPolicy.dayOfMonth in 1..31) {
            "Payday day of month must be between 1 and 31."
        }

        val normalizedToday = today.atStartOfDay()
        val thisMonthObservedPayday = observedPaydayForMonth(
            referenceDate = normalizedToday,
            paydayPolicy = paydayPolicy
        )

        if (!normalizedToday.after(thisMonthObservedPayday)) {
            return thisMonthObservedPayday
        }

        val nextMonthReference = normalizedToday.atStartOfDay().apply {
            add(Calendar.MONTH, 1)
        }

        return observedPaydayForMonth(
            referenceDate = nextMonthReference,
            paydayPolicy = paydayPolicy
        )
    }

    fun countRemainingWorkdays(today: Calendar, payday: Calendar): Int {
        val currentDate = today.atStartOfDay()
        val targetPayday = payday.atStartOfDay()
        var workdayCount = 0

        while (currentDate.before(targetPayday)) {
            if (currentDate.isWeekday()) {
                workdayCount++
            }
            currentDate.add(Calendar.DAY_OF_MONTH, 1)
        }

        return workdayCount
    }

    fun estimateRunOutDate(
        balance: Int,
        dailyCommuteCost: Int,
        today: Calendar,
        payday: Calendar
    ): Calendar? {
        if (dailyCommuteCost <= 0) {
            return null
        }

        val currentDate = today.atStartOfDay()
        val targetPayday = payday.atStartOfDay()
        var remainingBalance = balance

        while (currentDate.before(targetPayday)) {
            if (currentDate.isWeekday()) {
                if (remainingBalance < dailyCommuteCost) {
                    return currentDate.atStartOfDay()
                }

                remainingBalance -= dailyCommuteCost
            }

            currentDate.add(Calendar.DAY_OF_MONTH, 1)
        }

        return null
    }

    fun formatForecastDate(date: Calendar, locale: Locale = Locale.getDefault()): String =
        SimpleDateFormat("EEEE, d MMM", locale).format(date.time)

    private fun observedPaydayForMonth(
        referenceDate: Calendar,
        paydayPolicy: PaydayPolicy
    ): Calendar {
        val nominalPayday = referenceDate.atStartOfDay().apply {
            set(Calendar.DAY_OF_MONTH, paydayPolicy.dayOfMonth)
        }

        return applyObservedPaydayRule(
            nominalPayday = nominalPayday,
            observedPaydayRule = paydayPolicy.observedPaydayRule
        )
    }

    private fun applyObservedPaydayRule(
        nominalPayday: Calendar,
        observedPaydayRule: ObservedPaydayRule
    ): Calendar = when (observedPaydayRule) {
        ObservedPaydayRule.PREVIOUS_FRIDAY -> nominalPayday.atStartOfDay().apply {
            when (get(Calendar.DAY_OF_WEEK)) {
                Calendar.SATURDAY -> add(Calendar.DAY_OF_MONTH, -1)
                Calendar.SUNDAY -> add(Calendar.DAY_OF_MONTH, -2)
            }
        }
    }
}

private fun Calendar.atStartOfDay(): Calendar = (clone() as Calendar).apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}

private fun Calendar.isWeekday(): Boolean {
    val dayOfWeek = get(Calendar.DAY_OF_WEEK)
    return dayOfWeek != Calendar.SATURDAY && dayOfWeek != Calendar.SUNDAY
}
