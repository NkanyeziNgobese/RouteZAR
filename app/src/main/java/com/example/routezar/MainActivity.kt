package com.example.routezar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DecimalFormat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Schedule best-effort background deduction jobs securely using KEEP policy
        WorkScheduler.scheduleDeductions(this)

        enableEdgeToEdge()

        setContent {
            RouteZARTheme {
                var currentScreen by remember { mutableStateOf("home") }

                if (currentScreen == "home") {
                    RouteZARHomeScreen(onNavigateToSettings = { currentScreen = "settings" })
                } else if (currentScreen == "settings") {
                    SettingsScreen(onNavigateBack = { currentScreen = "home" })
                }
            }
        }
    }
}

/**
 * App color palette for the current RouteZAR design direction.
 * We keep the theme minimal and high-contrast for visibility.
 */
internal val RouteZarOrange = Color(0xFFFFA500)
internal val RouteZarGreen = Color(0xFF2E7D32)
internal val RouteZarWhite = Color(0xFFF5F5F5)
internal val RouteZarBlack = Color(0xFF000000)
internal val RouteZarCardBorder = Color(0xFFD9D9D9)

@Composable
fun RouteZARTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = RouteZarOrange,
            background = RouteZarWhite,
            surface = Color.White,
            onPrimary = Color.White,
            onBackground = RouteZarBlack,
            onSurface = RouteZarBlack
        ),
        content = content
    )
}

/**
 * Helper to format amount as currency.
 * E.g., 1500 -> R 1,500
 */
fun formatBalance(amount: Int): String {
    val formatter = DecimalFormat("#,##0")
    return "R ${formatter.format(amount)}"
}

/**
 * The home screen for RouteZAR.
 * Connects directly to TransportPreferences to read/write state locally.
 *
 * In later steps we will connect this to WorkManager.
 */
@Composable
fun RouteZARHomeScreen(onNavigateToSettings: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(context) { TransportPreferences(context) }
    val coroutineScope = rememberCoroutineScope()

    val balance by prefs.balanceFlow.collectAsState(initial = 1500)
    val fareSettings by prefs.fareSettingsFlow.collectAsState(initial = FareSettings.default())
    val skipToday by prefs.skipTodayFlow.collectAsState(initial = false)
    var showTopUpDialog by remember { mutableStateOf(false) }

    val forecast = PaydayForecasting.calculateForecast(
        balance = balance,
        fareSettings = fareSettings
    )
    val balanceColor = if (forecast.isBalanceSufficient) {
        RouteZarGreen
    } else {
        MaterialTheme.colorScheme.error
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RouteZarWhite)
            .padding(horizontal = 24.dp, vertical = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(88.dp))

            Text(
                text = formatBalance(balance),
                fontSize = 64.sp,
                fontWeight = FontWeight.ExtraBold,
                color = balanceColor
            )

            Spacer(modifier = Modifier.height(20.dp))

            ForecastCard(forecast = forecast)

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    showTopUpDialog = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RouteZarOrange,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = "Top Up / Payday",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = RouteZarWhite),
                border = BorderStroke(
                    width = 1.5.dp,
                    color = RouteZarCardBorder
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Skip Deductions Today",
                            modifier = Modifier.weight(1f),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = RouteZarBlack
                        )

                        Spacer(modifier = Modifier.width(16.dp))

                        Switch(
                            checked = skipToday,
                            onCheckedChange = { isChecked ->
                                coroutineScope.launch { prefs.saveSkipToday(isChecked) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = RouteZarOrange,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = Color.LightGray,
                                checkedBorderColor = RouteZarOrange,
                                uncheckedBorderColor = Color.LightGray
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        if (showTopUpDialog) {
            TopUpDialog(
                onDismiss = { showTopUpDialog = false },
                onConfirm = { newAmount ->
                    coroutineScope.launch { prefs.saveBalance(newAmount) }
                    showTopUpDialog = false
                }
            )
        }

        IconButton(
            onClick = onNavigateToSettings,
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "Settings",
                tint = RouteZarBlack
            )
        }
    }
}

@Composable
private fun ForecastCard(forecast: ForecastResult) {
    val warningColor = MaterialTheme.colorScheme.error

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = RouteZarWhite),
        border = BorderStroke(
            width = 1.dp,
            color = RouteZarCardBorder
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            Text(
                text = "Forecast",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.Gray
            )

            Spacer(modifier = Modifier.height(12.dp))

            ForecastDetailRow(
                label = "Payday",
                value = PaydayForecasting.formatForecastDate(forecast.observedPayday)
            )
            Spacer(modifier = Modifier.height(8.dp))

            ForecastDetailRow(
                label = "Needed until payday",
                value = formatBalance(forecast.projectedCommuteCost)
            )

            if (!forecast.isBalanceSufficient) {
                Spacer(modifier = Modifier.height(8.dp))
                ForecastDetailRow(
                    label = "Shortfall",
                    value = formatBalance(forecast.shortfallAmount),
                    valueColor = warningColor
                )

                forecast.runOutDate?.let { runOutDate ->
                    Spacer(modifier = Modifier.height(8.dp))
                    ForecastDetailRow(
                        label = "Run out",
                        value = PaydayForecasting.formatForecastDate(runOutDate),
                        valueColor = warningColor
                    )
                }
            }
        }
    }
}

@Composable
private fun ForecastDetailRow(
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
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun TopUpDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Top Up Balance") },
        text = {
            Column {
                Text("Enter the amount you'd like to add to your balance.")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = text.toIntOrNull() ?: 0
                    onConfirm(amount)
                }
            ) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
