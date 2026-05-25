package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

// V1 Local Holiday Model
private val LocalHolidays = mapOf(
    LocalDate.of(2026, 1, 1) to "New Year's Day",
    LocalDate.of(2026, 3, 21) to "Human Rights Day",
    LocalDate.of(2026, 4, 3) to "Good Friday",
    LocalDate.of(2026, 4, 6) to "Family Day",
    LocalDate.of(2026, 4, 27) to "Freedom Day",
    LocalDate.of(2026, 5, 1) to "Workers' Day",
    LocalDate.of(2026, 6, 16) to "Youth Day",
    LocalDate.of(2026, 8, 9) to "National Women's Day",
    LocalDate.of(2026, 9, 24) to "Heritage Day",
    LocalDate.of(2026, 12, 16) to "Day of Reconciliation",
    LocalDate.of(2026, 12, 25) to "Christmas Day",
    LocalDate.of(2026, 12, 26) to "Day of Goodwill"
)

private val CalendarHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
private val CalendarActionDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")

@Composable
fun CalendarScreen(
    onNavigateBack: () -> Unit,
    isAddTripMode: Boolean = false,
    onTripSaved: () -> Unit = {}
) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }
    val scope = rememberCoroutineScope()
    val unavailableDateKeys by transportPrefs.unavailableCalendarDatesFlow.collectAsState(initial = emptySet())
    val balance by transportPrefs.balanceFlow.collectAsState(initial = 0)

    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    var actionMessage by remember { mutableStateOf<String?>(null) }
    var selectedTripDate by remember { mutableStateOf<LocalDate?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RouteZarWhite)
            .systemBarsPadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = RouteZarBlack
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isAddTripMode) "Pick Trip Date" else "Calendar",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, RouteZarCardBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth()
            ) {
                Text(
                    text = "Schedule Legend",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = RouteZarBlack
                )
                Spacer(modifier = Modifier.height(8.dp))
                LegendItem(color = Color(0xFFF3F4F6), label = "Non-workday (Weekend)")
                Spacer(modifier = Modifier.height(4.dp))
                LegendItem(color = Color(0xFFE0F2F1), label = "Scheduled Workday")
                Spacer(modifier = Modifier.height(4.dp))
                LegendItem(color = Color(0xFFFFF3E0), label = "Unavailable Workday")
                Spacer(modifier = Modifier.height(4.dp))
                LegendItem(color = Color(0xFFFFEBEE), label = "Holiday (Non-workday)")
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .border(1.5.dp, RouteZarOrange, RoundedCornerShape(4.dp))
                            .padding(4.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Current Day (Today)",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.DarkGray
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (isAddTripMode) {
                        "Tap today or a future date to plan a once-off trip. Weekends, holidays, and unavailable days are allowed and only deduct the trip amount — no workday Morning or Evening commute is added. Past dates cannot be selected."
                    } else {
                        "Tap a current or future scheduled workday to mark it unavailable. Past workdays stay read-only, and weekends plus holidays remain non-workdays."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.DarkGray
                )

                actionMessage?.let { message ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = RouteZarBlack,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Previous Month",
                    tint = RouteZarBlack
                )
            }
            Text(
                text = currentMonth.format(CalendarHeaderFormatter),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
            IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Next Month",
                    tint = RouteZarBlack
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        CalendarGrid(
            yearMonth = currentMonth,
            unavailableDateKeys = unavailableDateKeys,
            onDayClick = { date ->
                val dayState = CalendarDayState.from(date, unavailableDateKeys)
                if (isAddTripMode) {
                    if (dayState.isPast) {
                        actionMessage =
                            "${date.format(CalendarActionDateFormatter)} is in the past and cannot be picked."
                    } else {
                        actionMessage = dayState.nonWorkdayDescription()?.let { description ->
                            "${date.format(CalendarActionDateFormatter)} is a $description — planning a manual trip will not add a workday commute deduction."
                        }
                        selectedTripDate = date
                    }
                } else when {
                    !dayState.isScheduledWorkday -> {
                        actionMessage = if (dayState.isHoliday) {
                            "${date.format(CalendarActionDateFormatter)} is already a holiday non-workday."
                        } else {
                            "${date.format(CalendarActionDateFormatter)} is already a weekend non-workday."
                        }
                    }

                    dayState.isPast -> {
                        actionMessage =
                            "${date.format(CalendarActionDateFormatter)} is in the past and stays read-only."
                    }

                    else -> {
                        val shouldMarkUnavailable = !dayState.isUnavailable
                        scope.launch {
                            transportPrefs.setCalendarDayUnavailable(date, shouldMarkUnavailable)
                            actionMessage = if (shouldMarkUnavailable) {
                                "${date.format(CalendarActionDateFormatter)} marked unavailable."
                            } else {
                                "${date.format(CalendarActionDateFormatter)} restored as a scheduled workday."
                            }
                        }
                    }
                }
            }
        )

        Spacer(modifier = Modifier.height(24.dp))

        val holidaysInMonth = LocalHolidays.filterKeys { holidayDate -> YearMonth.from(holidayDate) == currentMonth }
        if (holidaysInMonth.isNotEmpty()) {
            Text(
                text = "Holidays this month",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
            Spacer(modifier = Modifier.height(8.dp))
            holidaysInMonth.forEach { (date, name) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = date.format(DateTimeFormatter.ofPattern("MMM d")),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.Gray
                    )
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = RouteZarBlack
                    )
                }
            }
        }
    }

    if (isAddTripMode) {
        selectedTripDate?.let { plannedDate ->
            val plannedDayState = CalendarDayState.from(plannedDate, unavailableDateKeys)
            AddTripDialog(
                currentBalance = balance,
                plannedDate = plannedDate,
                nonWorkdayDescription = plannedDayState.nonWorkdayDescription(),
                onDismiss = { selectedTripDate = null },
                onConfirm = { trip ->
                    scope.launch {
                        transportPrefs.recordManualTrip(trip)
                        selectedTripDate = null
                        onTripSaved()
                    }
                }
            )
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .background(color, shape = RoundedCornerShape(4.dp))
                .padding(4.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color.DarkGray
        )
    }
}

@Composable
private fun CalendarGrid(
    yearMonth: YearMonth,
    unavailableDateKeys: Set<String>,
    onDayClick: (LocalDate) -> Unit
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
                        CalendarDayCell(
                            date = date,
                            unavailableDateKeys = unavailableDateKeys,
                            onClick = onDayClick,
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
private fun CalendarDayCell(
    date: LocalDate,
    unavailableDateKeys: Set<String>,
    onClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val dayState = remember(date, unavailableDateKeys) {
        CalendarDayState.from(date, unavailableDateKeys)
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .background(dayState.backgroundColor, RoundedCornerShape(8.dp))
            .clickable { onClick(date) }
            .then(
                if (dayState.isToday) {
                    Modifier.border(2.dp, RouteZarOrange, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
            .padding(6.dp)
    ) {
        if (dayState.isUnavailable) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(8.dp)
                    .background(RouteZarOrange, CircleShape)
            )
        }

        Text(
            text = date.dayOfMonth.toString(),
            modifier = Modifier.align(Alignment.Center),
            color = if (dayState.isToday) RouteZarOrange else dayState.textColor,
            fontWeight = if (dayState.isToday || dayState.isUnavailable) FontWeight.Bold else FontWeight.Normal,
            fontSize = 14.sp
        )
    }
}

private data class CalendarDayState(
    val isHoliday: Boolean,
    val isWeekend: Boolean,
    val isUnavailable: Boolean,
    val isToday: Boolean,
    val isPast: Boolean,
    val holidayName: String? = null
) {
    val isScheduledWorkday: Boolean
        get() = !isWeekend && !isHoliday

    fun nonWorkdayDescription(): String? = when {
        isHoliday -> holidayName?.let { name -> "holiday ($name)" } ?: "holiday"
        isWeekend -> "weekend"
        isUnavailable -> "day you marked unavailable"
        else -> null
    }

    val backgroundColor: Color
        get() = when {
            isHoliday -> Color(0xFFFFEBEE)
            isUnavailable -> Color(0xFFFFF3E0)
            isScheduledWorkday -> Color(0xFFE0F2F1)
            else -> Color(0xFFF3F4F6)
        }

    val textColor: Color
        get() = when {
            isHoliday -> Color(0xFFC62828)
            isUnavailable -> Color(0xFFEF6C00)
            isScheduledWorkday -> RouteZarGreen
            else -> Color.Gray
        }

    companion object {
        fun from(date: LocalDate, unavailableDateKeys: Set<String>): CalendarDayState {
            val holidayName = LocalHolidays[date]
            val isHoliday = holidayName != null
            val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
            val dayKey = DeductionDayKey.from(date)
            val today = LocalDate.now()

            return CalendarDayState(
                isHoliday = isHoliday,
                isWeekend = isWeekend,
                isUnavailable = dayKey in unavailableDateKeys && !isHoliday && !isWeekend,
                isToday = date == today,
                isPast = date < today,
                holidayName = holidayName
            )
        }
    }
}
