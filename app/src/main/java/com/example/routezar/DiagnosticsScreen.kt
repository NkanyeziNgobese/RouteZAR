package com.example.routezar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DiagnosticsScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val transportPrefs = remember { TransportPreferences(context) }
    val scope = rememberCoroutineScope()

    val todayKey = DeductionDayKey.today()

    var logEntries by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            logEntries = RouteZarLogger.readRecentEntries(context, maxLines = 150)
        }
    }
    val balance by transportPrefs.balanceFlow.collectAsState(initial = 0)
    val manualFirstEnabled by transportPrefs.manualFirstDeductionsEnabledFlow.collectAsState(initial = false)
    val manualMorningDate by transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.MORNING).collectAsState(initial = "")
    val manualEveningDate by transportPrefs.manualCommuteDeductionDateFlow(TripPeriod.EVENING).collectAsState(initial = "")
    val manualMorningAmount by transportPrefs.manualCommuteDeductionAmountFlow(TripPeriod.MORNING).collectAsState(initial = 0)
    val manualEveningAmount by transportPrefs.manualCommuteDeductionAmountFlow(TripPeriod.EVENING).collectAsState(initial = 0)
    val lastMorningDate by transportPrefs.lastDeductionDateFlow(TripPeriod.MORNING).collectAsState(initial = "")
    val lastEveningDate by transportPrefs.lastDeductionDateFlow(TripPeriod.EVENING).collectAsState(initial = "")
    val revertedMorningDate by transportPrefs.revertedDeductionDateFlow(TripPeriod.MORNING).collectAsState(initial = "")
    val revertedEveningDate by transportPrefs.revertedDeductionDateFlow(TripPeriod.EVENING).collectAsState(initial = "")
    val fareSettings by transportPrefs.fareSettingsFlow.collectAsState(initial = FareSettings())
    val legProgress by transportPrefs.manualCommuteLegProgressForTodayFlow.collectAsState(initial = emptyList())
    val legacyLockedPeriods by transportPrefs.legacyLockedCommutePeriodsForTodayFlow.collectAsState(initial = emptySet())
    val nextLeg = ManualCommuteDayPlanner.nextLeg(
        fareSettings = fareSettings,
        deductedLegs = legProgress,
        legacyLockedPeriods = legacyLockedPeriods
    )
    val totalEnabledLegs = ManualCommuteDayPlanner.enabledLegSequence(fareSettings).size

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
            Text(
                text = "Commute Status",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        DiagnosticSection(title = "Today") {
            DiagnosticRow(label = "Day Key", value = todayKey)
            DiagnosticRow(label = "Current Balance", value = formatBalance(balance))
            DiagnosticRow(
                label = "Background Charges",
                value = if (manualFirstEnabled) "Disabled" else "Legacy mode",
                isHighlight = manualFirstEnabled
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        DiagnosticSection(title = "Per-leg Commute Progress (Today)") {
            DiagnosticRow(
                label = "Enabled legs configured",
                value = totalEnabledLegs.toString()
            )
            DiagnosticRow(
                label = "Legs deducted today",
                value = legProgress.size.toString(),
                isHighlight = legProgress.isNotEmpty()
            )
            DiagnosticRow(
                label = "Next leg",
                value = nextLeg?.let { leg ->
                    "${leg.displayName()} (${formatBalance(leg.fare)})"
                } ?: if (totalEnabledLegs == 0) "None configured" else "All deducted",
                isHighlight = nextLeg == null && totalEnabledLegs > 0
            )
            if (legacyLockedPeriods.isNotEmpty()) {
                DiagnosticRow(
                    label = "Legacy-locked periods",
                    value = legacyLockedPeriods.joinToString { period ->
                        when (period) {
                            TripPeriod.MORNING -> "Morning"
                            TripPeriod.EVENING -> "Evening"
                        }
                    },
                    isHighlight = true
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        DiagnosticSection(title = "Manual Commute (Legacy)") {
            DiagnosticRow(
                label = "Morning Manual Date",
                value = manualMorningDate.ifEmpty { "Never" },
                isHighlight = manualMorningDate == todayKey
            )
            DiagnosticRow(
                label = "Morning Manual Amount",
                value = formatBalance(manualMorningAmount)
            )
            DiagnosticRow(
                label = "Evening Manual Date",
                value = manualEveningDate.ifEmpty { "Never" },
                isHighlight = manualEveningDate == todayKey
            )
            DiagnosticRow(
                label = "Evening Manual Amount",
                value = formatBalance(manualEveningAmount)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        DiagnosticSection(title = "Legacy Automatic Guards") {
            DiagnosticRow(
                label = "Morning Legacy Date",
                value = lastMorningDate.ifEmpty { "Never" },
                isHighlight = lastMorningDate == todayKey
            )
            DiagnosticRow(
                label = "Evening Legacy Date",
                value = lastEveningDate.ifEmpty { "Never" },
                isHighlight = lastEveningDate == todayKey
            )
            DiagnosticRow(
                label = "Morning Revert Block",
                value = revertedMorningDate.ifEmpty { "None" },
                isHighlight = revertedMorningDate == todayKey
            )
            DiagnosticRow(
                label = "Evening Revert Block",
                value = revertedEveningDate.ifEmpty { "None" },
                isHighlight = revertedEveningDate == todayKey
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        DiagnosticSection(title = "Fare Totals") {
            DiagnosticRow(
                label = "Morning Total",
                value = formatBalance(fareSettings.totalFor(TripPeriod.MORNING))
            )
            DiagnosticRow(
                label = "Evening Total",
                value = formatBalance(fareSettings.totalFor(TripPeriod.EVENING))
            )
            DiagnosticRow(
                label = "Daily Total",
                value = formatBalance(fareSettings.totalDailyDeduction)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Event Log",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = RouteZarBlack
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        RouteZarLogger.clearLog(context)
                                    }
                                    logEntries = emptyList()
                                }
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Clear", fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                val text = logEntries.joinToString("\n")
                                val clipboard = context.getSystemService(
                                    Context.CLIPBOARD_SERVICE
                                ) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("RouteZAR Log", text)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = RouteZarOrange),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Copy", fontSize = 12.sp, color = Color.White)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (logEntries.isEmpty()) {
                    Text(
                        text = "No events logged yet. Events appear here after the next app action.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                } else {
                    logEntries.asReversed().forEach { entry ->
                        Text(
                            text = entry,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (entry.contains("[AUTO]") && entry.contains("deducted=true")) {
                                MaterialTheme.colorScheme.error
                            } else if (entry.contains("[MIGRATION]") && entry.contains("morning") ||
                                entry.contains("evening")
                            ) {
                                RouteZarOrange
                            } else {
                                RouteZarBlack
                            },
                            modifier = Modifier.padding(vertical = 1.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun DiagnosticSection(title: String, content: @Composable () -> Unit) {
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
fun DiagnosticRow(label: String, value: String, isHighlight: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color.Gray,
            fontSize = 14.sp
        )
        Text(
            text = value,
            color = if (isHighlight) RouteZarOrange else RouteZarBlack,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp
        )
    }
}
