package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentTripsScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }
    val scope = rememberCoroutineScope()
    
    val manualTrips by transportPrefs.manualTripsFlow.collectAsState(initial = emptyList())
    var tripToReverse by remember { mutableStateOf<ManualTripRecord?>(null) }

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
            if (manualTrips.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No recent manual trips",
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
                    items(manualTrips) { trip ->
                        TripCard(
                            trip = trip,
                            onReverseClick = { tripToReverse = trip }
                        )
                    }
                }
            }
        }
    }

    tripToReverse?.let { trip ->
        AlertDialog(
            onDismissRequest = { tripToReverse = null },
            title = { Text("Reverse Trip") },
            text = {
                Text(
                    "Are you sure you want to reverse this ${trip.type.displayName} trip? " +
                    "${formatBalance(trip.amount)} will be added back to your balance."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            transportPrefs.reverseManualTrip(trip.id)
                            tripToReverse = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Reverse")
                }
            },
            dismissButton = {
                TextButton(onClick = { tripToReverse = null }) {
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
    val dateFormat = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault())
    val formattedDate = dateFormat.format(Date(trip.timestampMillis))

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
                    text = trip.type.displayName,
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
                text = formattedDate,
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
            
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
