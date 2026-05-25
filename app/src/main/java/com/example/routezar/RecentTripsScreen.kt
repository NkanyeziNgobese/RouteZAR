package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentTripsScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }
    val scope = rememberCoroutineScope()

    val manualHistory by transportPrefs.manualTripsFlow.collectAsState(initial = emptyList())
    var entryToReverse by remember { mutableStateOf<ManualTripRecord?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recent Trips", fontWeight = FontWeight.Bold, color = RouteZarBlack) },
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (manualHistory.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No recent trips or commute deductions",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.Gray
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(manualHistory, key = { entry -> entry.id }) { entry ->
                        TripCard(
                            trip = entry,
                            onReverseClick = { entryToReverse = entry }
                        )
                    }
                }
            }
        }
    }

    entryToReverse?.let { entry ->
        AlertDialog(
            onDismissRequest = { entryToReverse = null },
            title = { Text("Reverse Entry") },
            text = {
                Text(
                    "Are you sure you want to reverse this ${entry.historyTitle()}? " +
                        "${formatBalance(entry.amount)} will be added back to your balance."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            transportPrefs.reverseManualHistoryEntry(entry.id)
                            entryToReverse = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Reverse")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToReverse = null }) {
                    Text("Cancel", color = RouteZarBlack)
                }
            }
        )
    }
}

@Composable
private fun TripCard(
    trip: ManualTripRecord,
    onReverseClick: () -> Unit
) {
    val dateFormat = SimpleDateFormat("MMM d, yyyy - HH:mm", Locale.getDefault())
    val formattedDate = dateFormat.format(Date(trip.timestampMillis))
    val serviceDateText = trip.serviceDateKey?.let(::formatServiceDate)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = trip.historyTitle(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = RouteZarBlack
                )

                Text(
                    text = "-${formatBalance(trip.amount)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = trip.historySubtitle(),
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (serviceDateText == null) {
                    "Recorded $formattedDate"
                } else {
                    "Trip date: $serviceDateText - Recorded $formattedDate"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )

            trip.balanceAfter?.let { balanceAfter ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Recorded balance after: ${formatBalance(balanceAfter)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = RouteZarBlack
                )
            }

            if (trip.note.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = trip.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = RouteZarBlack
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onReverseClick,
                modifier = Modifier.align(Alignment.End),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Text(
                    text = "Reverse",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun ManualTripRecord.historyTitle(): String = when (source) {
    ManualTripHistorySource.ONCE_OFF -> type?.displayName ?: "Once-off trip"
    ManualTripHistorySource.MORNING_COMMUTE -> "Morning commute"
    ManualTripHistorySource.EVENING_COMMUTE -> "Evening commute"
}

private fun ManualTripRecord.historySubtitle(): String = when (source) {
    ManualTripHistorySource.ONCE_OFF -> if (serviceDateKey != null) {
        "Planned manual trip — separate from workday commute"
    } else {
        "Once-off manual trip — separate from workday commute"
    }
    ManualTripHistorySource.MORNING_COMMUTE -> "Scheduled Morning workday commute deduction"
    ManualTripHistorySource.EVENING_COMMUTE -> "Scheduled Evening workday commute deduction"
}

private fun formatServiceDate(serviceDateKey: String): String =
    runCatching {
        LocalDate.parse(serviceDateKey).format(
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())
        )
    }.getOrDefault(serviceDateKey)
