package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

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

@Composable
fun CalendarScreen(onNavigateBack: () -> Unit) {
    var currentMonth by remember { mutableStateOf(YearMonth.now()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RouteZarWhite)
            .systemBarsPadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "Back",
                    tint = RouteZarBlack
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Calendar",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Legend Card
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
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Calendar Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowLeft,
                    contentDescription = "Previous Month",
                    tint = RouteZarBlack
                )
            }
            Text(
                text = currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
            IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = "Next Month",
                    tint = RouteZarBlack
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Calendar Grid
        CalendarGrid(yearMonth = currentMonth)
        
        Spacer(modifier = Modifier.height(24.dp))
        
        // Holidays in Month
        val holidaysInMonth = LocalHolidays.filterKeys { YearMonth.from(it) == currentMonth }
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
}

@Composable
fun LegendItem(color: Color, label: String) {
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
fun CalendarGrid(yearMonth: YearMonth) {
    val daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    
    val firstDayOfMonth = yearMonth.atDay(1)
    val lastDayOfMonth = yearMonth.atEndOfMonth()
    
    val firstDayOfWeekIndex = firstDayOfMonth.dayOfWeek.value - 1 // 0 for Monday, 6 for Sunday
    val daysInMonth = lastDayOfMonth.dayOfMonth
    
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        // Day of week headers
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
        
        // Days
        var currentDay = 1
        var weekRow = 0
        
        while (currentDay <= daysInMonth) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                for (i in 0..6) {
                    if (weekRow == 0 && i < firstDayOfWeekIndex) {
                        // Empty cells before start of month
                        Box(modifier = Modifier.weight(1f))
                    } else if (currentDay <= daysInMonth) {
                        val date = yearMonth.atDay(currentDay)
                        CalendarDayCell(date = date, modifier = Modifier.weight(1f))
                        currentDay++
                    } else {
                        // Empty cells after end of month
                        Box(modifier = Modifier.weight(1f))
                    }
                }
            }
            weekRow++
        }
    }
}

@Composable
fun CalendarDayCell(date: LocalDate, modifier: Modifier = Modifier) {
    val isHoliday = LocalHolidays.containsKey(date)
    val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    val isToday = date == LocalDate.now()
    
    // Logic for workday visibility (v1 rule)
    // Weekdays are workdays, unless it's a holiday.
    val isWorkday = !isWeekend && !isHoliday
    
    val backgroundColor = when {
        isHoliday -> Color(0xFFFFEBEE) // Light Red
        isWorkday -> Color(0xFFE0F2F1) // Light Teal/Green
        else -> Color(0xFFF3F4F6) // Light Gray for weekends
    }
    
    val textColor = when {
        isHoliday -> Color(0xFFC62828)
        isWorkday -> RouteZarGreen
        else -> Color.Gray
    }
    
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .background(backgroundColor, RoundedCornerShape(8.dp))
            .then(
                if (isToday) {
                    Modifier.border(2.dp, RouteZarOrange, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = date.dayOfMonth.toString(),
            color = if (isToday) RouteZarOrange else textColor,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            fontSize = 14.sp
        )
    }
}
