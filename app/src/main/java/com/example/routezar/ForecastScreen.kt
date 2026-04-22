package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
                title = { Text("Payday Forecast", fontWeight = FontWeight.Bold, color = RouteZarBlack) },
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
            ForecastCard(forecast = forecast)
            
            Spacer(modifier = Modifier.height(24.dp))
            
            // Helpful context or explanation
            Text(
                text = "About Payday Forecast",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "RouteZAR estimates your commute costs based on your fare settings and the number of workdays remaining until your next payday. This helps you plan your top-ups and ensure you're never stranded.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray
            )
        }
    }
}

@Composable
fun ForecastCard(forecast: ForecastResult) {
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
            Text(
                text = "Planning Summary",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            Spacer(modifier = Modifier.height(16.dp))

            ForecastDetailRow(
                label = "Next Payday",
                value = PaydayForecasting.formatForecastDate(forecast.observedPayday)
            )

            ForecastDetailRow(
                label = "Remaining Workdays",
                value = "${forecast.remainingWorkdays}"
            )

            ForecastDetailRow(
                label = "Projected Cost",
                value = formatBalance(forecast.projectedCommuteCost)
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (forecast.isBalanceSufficient) {
                Text(
                    text = "You're all set! Your balance covers your commute until payday.",
                    color = RouteZarGreen,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text(
                    text = "Shortfall: ${formatBalance(forecast.shortfallAmount)}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                forecast.runOutDate?.let { date ->
                    Text(
                        text = "Funds will run out on ${PaydayForecasting.formatForecastDate(date)}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun ForecastDetailRow(
    label: String,
    value: String,
    valueColor: Color = RouteZarBlack
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = RouteZarBlack,
            fontSize = 14.sp
        )

        Spacer(modifier = Modifier.width(16.dp))

        Text(
            text = value,
            color = valueColor,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp
        )
    }
}
