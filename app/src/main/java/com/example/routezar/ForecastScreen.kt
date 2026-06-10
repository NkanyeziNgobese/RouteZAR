package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ForecastMonthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }

    val balance by transportPrefs.balanceFlow.collectAsState(initial = 0)
    val fareSettings by transportPrefs.fareSettingsFlow.collectAsState(initial = FareSettings())

    val forecast = PaydayForecasting.calculateForecast(
        balance = balance,
        fareSettings = fareSettings
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Payday Forecast",
                        fontWeight = FontWeight.Bold,
                        color = RouteZarBlack
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = RouteZarBlack
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RouteZarWhite
                )
            )
        },
        containerColor = RouteZarWhite
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            ForecastCard(
                forecast = forecast,
                balance = balance,
                fareSettings = fareSettings
            )
            Spacer(modifier = Modifier.height(24.dp))
            val observedPaydayLocal = forecast.observedPayday
                .toInstant()
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            ForecastCalendarSection(
                workdayDates = forecast.workdayDates.toHashSet(),
                observedPayday = observedPaydayLocal
            )
        }
    }
}

@Composable
fun ForecastCard(
    forecast: ForecastResult,
    balance: Int,
    fareSettings: FareSettings
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            ForecastDetailRow(
                label = "Next payday",
                value = PaydayForecasting.formatForecastDate(forecast.observedPayday),
                valueColor = Color.Gray,
                labelColor = Color.Gray,
                labelFontWeight = FontWeight.Medium,
                valueFontWeight = FontWeight.Medium,
                labelFontSize = 12.sp,
                valueFontSize = 12.sp
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${forecast.remainingWorkdays} days",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Text(
                    text = "\u00D7 ${formatBalance(fareSettings.normalized().totalDailyDeduction)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Text(
                    text = formatBalance(forecast.projectedCommuteCost),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = RouteZarBlack
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (forecast.isBalanceSufficient) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "You're covered",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = RouteZarGreen
                    )
                    Text(
                        text = "+ ${formatBalance(balance - forecast.projectedCommuteCost)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = RouteZarGreen
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Shortfall",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = formatBalance(forecast.shortfallAmount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                forecast.runOutDate?.let { runOutDate ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Runs out ${PaydayForecasting.formatForecastDate(runOutDate)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ForecastCalendarSection(
    workdayDates: Set<LocalDate>,
    observedPayday: LocalDate
) {
    val today = LocalDate.now()
    val months = forecastMonthsBetween(
        start = YearMonth.from(today),
        end = YearMonth.from(observedPayday)
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Counted workdays",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = RouteZarBlack
        )

        Spacer(modifier = Modifier.height(16.dp))

        months.forEachIndexed { index, yearMonth ->
            Text(
                text = yearMonth.format(ForecastMonthFormatter),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            ForecastCalendarGrid(
                yearMonth = yearMonth,
                workdayDates = workdayDates,
                observedPayday = observedPayday,
                today = today
            )

            if (index != months.lastIndex) {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ForecastCalendarGrid(
    yearMonth: YearMonth,
    workdayDates: Set<LocalDate>,
    observedPayday: LocalDate,
    today: LocalDate
) {
    val daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val firstDayOfMonth = yearMonth.atDay(1)
    val lastDayOfMonth = yearMonth.atEndOfMonth()
    val firstDayOfWeekIndex = firstDayOfMonth.dayOfWeek.value - 1
    val daysInMonth = lastDayOfMonth.dayOfMonth

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            daysOfWeek.forEach { day ->
                Text(
                    text = day,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.Gray
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        var currentDay = 1
        var weekRow = 0

        while (currentDay <= daysInMonth) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                for (dayIndex in 0..6) {
                    if (weekRow == 0 && dayIndex < firstDayOfWeekIndex) {
                        Box(modifier = Modifier.weight(1f))
                    } else if (currentDay <= daysInMonth) {
                        val date = yearMonth.atDay(currentDay)
                        ForecastCalendarDayCell(
                            date = date,
                            workdayDates = workdayDates,
                            observedPayday = observedPayday,
                            today = today,
                            modifier = Modifier.weight(1f)
                        )
                        currentDay++
                    } else {
                        Box(modifier = Modifier.weight(1f))
                    }
                }
            }
            weekRow++
        }
    }
}

@Composable
private fun ForecastCalendarDayCell(
    date: LocalDate,
    workdayDates: Set<LocalDate>,
    observedPayday: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier
) {
    val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    val colorsAndWeight = when {
        date == observedPayday -> ForecastCellStyle(
            backgroundColor = RouteZarGreen,
            textColor = Color.White,
            fontWeight = FontWeight.Bold
        )
        date in workdayDates -> ForecastCellStyle(
            backgroundColor = Color(0xFFE0F2F1),
            textColor = RouteZarGreen,
            fontWeight = FontWeight.SemiBold
        )
        date in LocalHolidays -> ForecastCellStyle(
            backgroundColor = Color(0xFFFFEBEE),
            textColor = Color(0xFFC62828),
            fontWeight = FontWeight.Normal
        )
        isWeekend -> ForecastCellStyle(
            backgroundColor = Color(0xFFF3F4F6),
            textColor = Color.Gray,
            fontWeight = FontWeight.Normal
        )
        else -> ForecastCellStyle(
            backgroundColor = Color(0xFFF3F4F6),
            textColor = Color.LightGray,
            fontWeight = FontWeight.Normal
        )
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .background(colorsAndWeight.backgroundColor, RoundedCornerShape(8.dp))
            .then(
                if (date == today) {
                    Modifier.border(2.dp, RouteZarOrange, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
            .padding(6.dp)
    ) {
        Text(
            text = date.dayOfMonth.toString(),
            modifier = Modifier.align(Alignment.Center),
            color = colorsAndWeight.textColor,
            fontWeight = colorsAndWeight.fontWeight,
            fontSize = 14.sp
        )
    }
}

private data class ForecastCellStyle(
    val backgroundColor: Color,
    val textColor: Color,
    val fontWeight: FontWeight
)

private fun forecastMonthsBetween(start: YearMonth, end: YearMonth): List<YearMonth> {
    val months = mutableListOf<YearMonth>()
    var cursor = start
    while (!cursor.isAfter(end)) {
        months.add(cursor)
        cursor = cursor.plusMonths(1)
    }
    return months
}
