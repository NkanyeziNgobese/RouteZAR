package com.example.routezar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.lifecycle.lifecycleScope
import java.text.DecimalFormat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            val prefs = TransportPreferences(this@MainActivity)
            prefs.migrateLegacySkipTodayIfNeeded()
            // Temporary sync: Set current balance to R205 as requested
            prefs.saveBalance(205)
        }

        // Schedule best-effort background deduction jobs and refresh their latest spec.
        WorkScheduler.scheduleDeductions(this)

        enableEdgeToEdge()

        setContent {
            RouteZARTheme {
                var currentScreen by remember { mutableStateOf("home") }

                when (currentScreen) {
                    "home" -> RouteZARHomeScreen(
                        onNavigateToSettings = { currentScreen = "settings" },
                        onNavigateToRecentTrips = { currentScreen = "recent_trips" },
                        onNavigateToForecast = { currentScreen = "forecast" }
                    )
                    "settings" -> SettingsScreen(
                        onNavigateBack = { currentScreen = "home" },
                        onNavigateToDiagnostics = { currentScreen = "diagnostics" }
                    )
                    "recent_trips" -> RecentTripsScreen(onNavigateBack = { currentScreen = "home" })
                    "forecast" -> ForecastScreen(onNavigateBack = { currentScreen = "home" })
                    "diagnostics" -> DiagnosticsScreen(onNavigateBack = { currentScreen = "settings" })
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
internal val RouteZarWhite = Color(0xFFFFFFFF)
internal val RouteZarBlack = Color(0xFF000000)
internal val RouteZarCardBorder = Color(0xFFE0E0E0)

@Composable
fun RouteZARTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = RouteZarOrange,
            onPrimary = Color.White,
            secondary = RouteZarGreen,
            onSecondary = Color.White,
            surface = Color.White,
            onSurface = RouteZarBlack
        ),
        typography = MaterialTheme.typography
    ) {
        content()
    }
}

fun formatBalance(amount: Int): String {
    val formatter = DecimalFormat("#,##0")
    return "R ${formatter.format(amount)}"
}

private data class TopUpAmountDraft(
    val amountInput: String = ""
) {
    val validationError: String?
        get() = when {
            amountInput.isBlank() -> "Amount cannot be empty"
            amountInput.toIntOrNull() == null -> "Invalid number"
            amountInput.toInt() <= 0 -> "Must be greater than 0"
            else -> null
        }
}

/**
 * The home screen for RouteZAR.
 * Connects directly to TransportPreferences to read/write state locally.
 */
@Composable
fun RouteZARHomeScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToRecentTrips: () -> Unit,
    onNavigateToForecast: () -> Unit
) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }
    val scope = rememberCoroutineScope()

    val balance by transportPrefs.balanceFlow.collectAsState(initial = 0)
    val fareSettings by transportPrefs.fareSettingsFlow.collectAsState(initial = FareSettings())
    val skipToday by transportPrefs.skipTodayFlow.collectAsState(initial = false)

    var showTopUpDialog by remember { mutableStateOf(false) }
    var showAddTripDialog by remember { mutableStateOf(false) }

    val forecast = PaydayForecasting.calculateForecast(
        balance = balance,
        fareSettings = fareSettings
    )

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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "RouteZAR",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            IconButton(onClick = onNavigateToSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = RouteZarBlack
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Balance Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = RouteZarBlack),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .fillMaxWidth()
            ) {
                Text(
                    text = "Current Balance",
                    color = Color.Gray,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = formatBalance(balance),
                    color = Color.White,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = { showTopUpDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = RouteZarOrange),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Top Up", fontWeight = FontWeight.Bold, color = Color.White)
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = { showAddTripDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f))
                ) {
                    Text("Add Trip", fontWeight = FontWeight.Medium, color = Color.White)
                }

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = onNavigateToRecentTrips,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Recent Trips", fontWeight = FontWeight.Medium, color = RouteZarOrange)
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Forecasting logic
        ForecastSummaryView(
            forecast = forecast,
            onViewMore = onNavigateToForecast
        )

        Spacer(modifier = Modifier.height(24.dp))

        SkipDeductionsTodayCard(
            skipToday = skipToday,
            onCheckedChange = { shouldSkip ->
                scope.launch {
                    transportPrefs.saveSkipToday(shouldSkip)
                }
            }
        )

        if (showTopUpDialog) {
            TopUpDialog(
                currentBalance = balance,
                forecast = forecast,
                onDismiss = { showTopUpDialog = false },
                onConfirm = { amount ->
                    scope.launch {
                        transportPrefs.adjustBalance(amount)
                        showTopUpDialog = false
                    }
                }
            )
        }

        if (showAddTripDialog) {
            AddTripDialog(
                currentBalance = balance,
                onDismiss = { showAddTripDialog = false },
                onConfirm = { trip ->
                    scope.launch {
                        transportPrefs.recordManualTrip(trip)
                        showAddTripDialog = false
                    }
                }
            )
        }
    }
}

@Composable
private fun ForecastSummaryView(
    forecast: ForecastResult,
    onViewMore: () -> Unit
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
                .padding(16.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Payday Forecast",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = RouteZarBlack
                )
                
                TextButton(onClick = onViewMore) {
                    Text("View More", color = RouteZarOrange)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (forecast.isBalanceSufficient) {
                Text(
                    text = "You're all set until payday (${PaydayForecasting.formatForecastDate(forecast.observedPayday)})",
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
private fun SkipDeductionsTodayCard(
    skipToday: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Skip Deductions Today",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = RouteZarBlack
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = if (skipToday) {
                        "Recurring commute deductions are skipped for today only."
                    } else {
                        "Turn this on if you do not want RouteZAR to deduct either trip today."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Switch(
                checked = skipToday,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = RouteZarOrange,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Color.LightGray
                )
            )
        }
    }
}

@Composable
fun TopUpDialog(
    currentBalance: Int,
    forecast: ForecastResult,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var amountInput by remember { mutableStateOf("") }
    val amountDraft = TopUpAmountDraft(amountInput = amountInput)
    val requiredTopUpAmount = forecast.requiredTopUpAmount
    val enteredTopUpAmount = amountDraft.amountInput.toIntOrNull()?.takeIf { it >= 0 }
    val projectedBalance = enteredTopUpAmount?.let { topUpAmount ->
        currentBalance + topUpAmount
    }
    val coverageMessage = when {
        amountInput.isBlank() || enteredTopUpAmount == null -> null
        enteredTopUpAmount >= requiredTopUpAmount -> {
            "This top up covers you until ${PaydayForecasting.formatForecastDate(forecast.observedPayday)}."
        }
        else -> {
            val remainingShortfall = requiredTopUpAmount - enteredTopUpAmount
            "You would still need ${formatBalance(remainingShortfall)} to stay covered until payday."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Top Up Balance") },
        text = {
            Column {
                Text("Add to your balance using the forecast below as a guide.")
                Spacer(modifier = Modifier.height(12.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = RouteZarWhite),
                    border = BorderStroke(1.dp, RouteZarCardBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = "Payday helper",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.Gray
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = "Next payday: ${PaydayForecasting.formatForecastDate(forecast.observedPayday)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        ForecastDetailRow(
                            label = "Current balance",
                            value = formatBalance(currentBalance)
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        ForecastDetailRow(
                            label = "Amount needed until payday",
                            value = formatBalance(requiredTopUpAmount),
                            valueColor = if (requiredTopUpAmount == 0) {
                                RouteZarGreen
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                }

                if (requiredTopUpAmount > 0) {
                    TextButton(
                        onClick = { amountInput = requiredTopUpAmount.toString() },
                        modifier = Modifier.align(Alignment.End),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = "Use recommended: ${formatBalance(requiredTopUpAmount)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = RouteZarOrange
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Amount") },
                    isError = amountDraft.validationError != null,
                    supportingText = {
                        amountDraft.validationError?.let { validationError ->
                            Text(validationError)
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                projectedBalance?.let { balanceAfterTopUp ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Projected balance after top up: ${formatBalance(balanceAfterTopUp)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RouteZarBlack
                    )
                }

                coverageMessage?.let { helperMessage ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = helperMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enteredTopUpAmount != null && enteredTopUpAmount >= requiredTopUpAmount) {
                            RouteZarGreen
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val topUpAmount = amountInput.toIntOrNull()?.takeIf { it >= 0 } ?: return@Button
                    onConfirm(topUpAmount)
                },
                enabled = amountDraft.validationError == null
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

@Composable
internal fun ForecastDetailRow(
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

@Composable
fun AddTripDialog(
    currentBalance: Int,
    onDismiss: () -> Unit,
    onConfirm: (ManualTripRecord) -> Unit
) {
    var draft by remember { mutableStateOf(ManualTripDraft()) }
    val tripAmount = draft.amountOrNull
    val projectedBalance = tripAmount?.let { amount -> currentBalance - amount }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Trip") },
        text = {
            Column {
                Text("Record a once-off transport trip and deduct it from your balance now.")
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Trip type",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = RouteZarBlack
                )

                Spacer(modifier = Modifier.height(8.dp))

                ManualTripType.values().forEach { tripType ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = draft.type == tripType,
                            onClick = { draft = draft.copy(type = tripType) }
                        )
                        Text(
                            text = tripType.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = RouteZarBlack
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = draft.amountInput,
                    onValueChange = { amountInput ->
                        draft = draft.copy(amountInput = amountInput)
                    },
                    label = { Text("Amount") },
                    isError = draft.validationError != null,
                    supportingText = {
                        draft.validationError?.let { validationError ->
                            Text(validationError)
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = draft.noteInput,
                    onValueChange = { noteInput ->
                        draft = draft.copy(noteInput = noteInput)
                    },
                    label = { Text("Note (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                projectedBalance?.let { balanceAfterTrip ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Balance after trip: ${formatBalance(balanceAfterTrip)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RouteZarBlack
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val manualTrip = draft.toRecordOrNull() ?: return@Button
                    onConfirm(manualTrip)
                },
                enabled = draft.validationError == null
            ) {
                Text("Save Trip")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
