package com.example.routezar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.text.DecimalFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch


class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            RouteZarLogger.log(this, "PERM", "POST_NOTIFICATIONS granted")
        } else {
            RouteZarLogger.log(this, "PERM", "POST_NOTIFICATIONS denied")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = TransportPreferences(this)
        lifecycleScope.launch {
            // INVARIANT: startup code must never write to balance.
            // Any unconditional balance write here will silently reset the user's real balance.
            // Use TransportPreferences.forceSetBalance only in tests or one-time migrations,
            // and always guard it behind an explicit condition, never at startup unconditionally.
            RouteZarLogger.log(
                this@MainActivity, "STARTUP",
                "App started. today=${DeductionDayKey.today()}"
            )
            prefs.migrateManualFirstDeductionsIfNeeded()

            // Check if reminders are enabled and we need permission
            val remindersEnabled = prefs.remindersEnabledFlow.first()
            if (remindersEnabled) {
                checkAndRequestNotificationPermission()
                WorkScheduler.scheduleCommuteReminders(this@MainActivity)
            }
        }

        // Manual-first mode: cancel any unique periodic deduction work left by older installs.
        WorkScheduler.cancelDeductions(this)

        enableEdgeToEdge()

        setContent {
            RouteZARTheme {
                var currentScreen by remember { mutableStateOf("home") }

                when (currentScreen) {
                    "home" -> RouteZARHomeScreen(
                        onNavigateToSettings = { currentScreen = "settings" },
                        onNavigateToRecentTrips = { currentScreen = "recent_trips" },
                        onNavigateToForecast = { currentScreen = "forecast" },
                        onNavigateToCalendar = { currentScreen = "calendar" },
                        onNavigateToAddTrip = { currentScreen = "calendar_add_trip" }
                    )
                    "settings" -> SettingsScreen(
                        onNavigateBack = { currentScreen = "home" },
                        onNavigateToDiagnostics = { currentScreen = "diagnostics" },
                        onRequestNotificationPermission = { checkAndRequestNotificationPermission() }
                    )
                    "recent_trips" -> RecentTripsScreen(onNavigateBack = { currentScreen = "home" })
                    "forecast" -> ForecastScreen(onNavigateBack = { currentScreen = "home" })
                    "diagnostics" -> DiagnosticsScreen(onNavigateBack = { currentScreen = "settings" })
                    "calendar" -> CalendarScreen(onNavigateBack = { currentScreen = "home" })
                    "calendar_add_trip" -> CalendarScreen(
                        onNavigateBack = { currentScreen = "home" },
                        isAddTripMode = true,
                        onTripSaved = { currentScreen = "home" }
                    )
                }
            }
        }
    }

    private fun checkAndRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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

private val AddTripDialogDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")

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
    onNavigateToForecast: () -> Unit,
    onNavigateToCalendar: () -> Unit,
    onNavigateToAddTrip: () -> Unit
) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }
    val scope = rememberCoroutineScope()

    val balance by transportPrefs.balanceFlow.collectAsState(initial = 0)
    val fareSettings by transportPrefs.fareSettingsFlow.collectAsState(initial = FareSettings())
    val legProgress by transportPrefs.manualCommuteLegProgressForTodayFlow.collectAsState(initial = emptyList())
    val legacyLockedPeriods by transportPrefs.legacyLockedCommutePeriodsForTodayFlow.collectAsState(initial = emptySet())

    var showTopUpDialog by remember { mutableStateOf(false) }
    var commuteActionMessage by remember { mutableStateOf<String?>(null) }

    val forecast = PaydayForecasting.calculateForecast(
        balance = balance,
        fareSettings = fareSettings
    )
    val nextLeg = ManualCommuteDayPlanner.nextLeg(
        fareSettings = fareSettings,
        deductedLegs = legProgress,
        legacyLockedPeriods = legacyLockedPeriods
    )
    val hasEnabledLegs = ManualCommuteDayPlanner.enabledLegSequence(fareSettings).isNotEmpty()
    val hasAnyDeductionToday = legProgress.isNotEmpty() || legacyLockedPeriods.isNotEmpty()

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
                text = buildAnnotatedString {
                    append("Route")
                    withStyle(style = SpanStyle(color = RouteZarOrange)) {
                        append("ZAR")
                    }
                },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            Row {
                IconButton(onClick = onNavigateToCalendar) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.calendar),
                        contentDescription = "Calendar",
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(onClick = onNavigateToSettings) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = RouteZarBlack
                    )
                }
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
                    onClick = onNavigateToAddTrip,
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

        ManualCommuteControlsCard(
            nextLeg = nextLeg,
            hasEnabledLegs = hasEnabledLegs,
            hasAnyDeductionToday = hasAnyDeductionToday,
            lastActionMessage = commuteActionMessage,
            onDeduct = {
                scope.launch {
                    val result = transportPrefs.recordNextManualCommuteLegDeduction()
                    commuteActionMessage = result.toHomeMessage()
                }
            },
            onUndo = {
                scope.launch {
                    val result = transportPrefs.reverseLatestManualCommuteLegDeductionForToday()
                    commuteActionMessage = result.toHomeMessage()
                }
            }
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Forecasting logic
        ForecastSummaryView(
            forecast = forecast,
            onViewMore = onNavigateToForecast
        )

        Spacer(modifier = Modifier.height(24.dp))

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
private fun ManualCommuteControlsCard(
    nextLeg: EnabledLegRef?,
    hasEnabledLegs: Boolean,
    hasAnyDeductionToday: Boolean,
    lastActionMessage: String?,
    onDeduct: () -> Unit,
    onUndo: () -> Unit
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
            Text(
                text = "Today's Commute",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            Spacer(modifier = Modifier.height(12.dp))

            when {
                nextLeg != null -> NextCommuteLegRow(
                    nextLeg = nextLeg,
                    onDeduct = onDeduct
                )
                !hasEnabledLegs -> Text(
                    text = "No enabled commute legs are configured. Add a leg in Settings to start deducting.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                else -> CommuteDayCompleteRow(
                    canUndo = hasAnyDeductionToday,
                    onUndo = onUndo
                )
            }

            lastActionMessage?.let { message ->
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = RouteZarGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun NextCommuteLegRow(
    nextLeg: EnabledLegRef,
    onDeduct: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = nextLeg.displayName(),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = RouteZarBlack
            )
            Text(
                text = "${formatBalance(nextLeg.fare)} - Next leg",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Button(
            onClick = onDeduct,
            colors = ButtonDefaults.buttonColors(containerColor = RouteZarOrange),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Deduct")
        }
    }
}

@Composable
private fun CommuteDayCompleteRow(
    canUndo: Boolean,
    onUndo: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "All commute legs deducted for today",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = RouteZarBlack
            )
            Text(
                text = "Nothing more to deduct until tomorrow.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }

        if (canUndo) {
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = onUndo,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Undo")
            }
        }
    }
}

private fun ManualCommuteLegDeductionResult.toHomeMessage(): String = when (outcome) {
    ManualCommuteLegDeductionOutcome.DEDUCTED -> {
        val label = legRef?.displayName() ?: "Commute leg"
        "$label deducted: ${formatBalance(amount)}."
    }
    ManualCommuteLegDeductionOutcome.ALREADY_COMPLETE_TODAY ->
        "All commute legs are already deducted for today."
    ManualCommuteLegDeductionOutcome.LEGACY_AUTOMATIC_ALREADY_DEDUCTED ->
        "Today's commute already has a deduction recorded."
    ManualCommuteLegDeductionOutcome.NO_ENABLED_LEGS ->
        "No enabled commute legs configured."
    ManualCommuteLegDeductionOutcome.REQUESTED_PERIOD_NOT_NEXT -> "That commute period is not ready to deduct yet."
}

private fun ManualCommuteLegReversalResult.toHomeMessage(): String = when (outcome) {
    ManualCommuteLegReversalOutcome.REVERSED -> {
        val label = legRef?.let { ref ->
            if (ref.legIndex >= 0) {
                when (ref.period) {
                    TripPeriod.MORNING -> "Morning leg ${ref.legIndex + 1}"
                    TripPeriod.EVENING -> "Evening leg ${ref.legIndex + 1}"
                }
            } else {
                when (ref.period) {
                    TripPeriod.MORNING -> "Morning commute"
                    TripPeriod.EVENING -> "Evening commute"
                }
            }
        } ?: "Last commute leg"
        "$label restored: ${formatBalance(amount)}."
    }
    ManualCommuteLegReversalOutcome.NOT_DEDUCTED_TODAY ->
        "Nothing to undo for today's commute."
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
    valueColor: Color = RouteZarBlack,
    labelColor: Color = RouteZarBlack,
    labelFontWeight: FontWeight = FontWeight.Normal,
    valueFontWeight: FontWeight = FontWeight.Medium,
    labelFontSize: TextUnit = 14.sp,
    valueFontSize: TextUnit = 14.sp
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = labelColor,
            fontWeight = labelFontWeight,
            fontSize = labelFontSize
        )

        Spacer(modifier = Modifier.width(16.dp))

        Text(
            text = value,
            color = valueColor,
            fontWeight = valueFontWeight,
            fontSize = valueFontSize
        )
    }
}

@Composable
fun AddTripDialog(
    currentBalance: Int,
    onDismiss: () -> Unit,
    onConfirm: (ManualTripRecord) -> Unit,
    plannedDate: LocalDate? = null,
    nonWorkdayDescription: String? = null
) {
    var draft by remember { mutableStateOf(ManualTripDraft()) }
    val tripAmount = draft.amountOrNull
    val projectedBalance = tripAmount?.let { amount -> currentBalance - amount }
    val plannedDateLabel = plannedDate?.format(AddTripDialogDateFormatter)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Trip") },
        text = {
            Column {
                Text(
                    text = if (plannedDateLabel == null) {
                        "Record a once-off transport trip and deduct it from your balance now."
                    } else {
                        "Plan a once-off trip for $plannedDateLabel. The amount is deducted now and the trip date is shown in Recent Trips."
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Manual trip only — no Morning or Evening workday commute deduction is added for this day.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.DarkGray
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (plannedDateLabel != null) {
                    Text(
                        text = "Trip date: $plannedDateLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = RouteZarBlack
                    )
                    nonWorkdayDescription?.let { description ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "This date is a $description, so it is not a scheduled workday.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RouteZarOrange,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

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
                    val manualTrip = draft.toRecordOrNull(plannedDate = plannedDate) ?: return@Button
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
