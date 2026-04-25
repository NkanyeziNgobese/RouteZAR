package com.example.routezar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private data class TripLegDraft(
    val fareInput: String,
    val isEnabled: Boolean = true
) {
    val validationError: String?
        get() {
            val parsedFare = fareInput.toIntOrNull()
            return when {
                fareInput.isBlank() -> "Enter a fare."
                parsedFare == null -> "Use a whole number."
                parsedFare < 0 -> "Fare cannot be negative."
                else -> null
            }
        }

    val previewFare: Int
        get() = fareInput.toIntOrNull()?.coerceAtLeast(0) ?: 0

    fun toTripLegOrNull(): TripLeg? {
        val parsedFare = fareInput.toIntOrNull() ?: return null
        if (parsedFare < 0) {
            return null
        }

        return TripLeg(
            fare = parsedFare,
            isEnabled = isEnabled
        )
    }

    companion object {
        fun from(leg: TripLeg): TripLegDraft = TripLegDraft(
            fareInput = leg.fare.coerceAtLeast(0).toString(),
            isEnabled = leg.isEnabled
        )
    }
}

private data class FareSettingsDraft(
    val morningTripLegs: List<TripLegDraft>,
    val eveningTripLegs: List<TripLegDraft>
) {
    val hasValidationErrors: Boolean
        get() = allLegs.any { it.validationError != null }

    val previewSettings: FareSettings
        get() = FareSettings(
            morningTripLegs = morningTripLegs.toPreviewTripLegs(),
            eveningTripLegs = eveningTripLegs.toPreviewTripLegs()
        ).normalized()

    fun toFareSettingsOrNull(): FareSettings? {
        val morningLegs = morningTripLegs.toTripLegsOrNull() ?: return null
        val eveningLegs = eveningTripLegs.toTripLegsOrNull() ?: return null

        return FareSettings(
            morningTripLegs = morningLegs,
            eveningTripLegs = eveningLegs
        ).normalized()
    }

    private val allLegs: List<TripLegDraft>
        get() = morningTripLegs + eveningTripLegs

    companion object {
        fun from(settings: FareSettings): FareSettingsDraft {
            val normalizedSettings = settings.normalized()
            return FareSettingsDraft(
                morningTripLegs = normalizedSettings.morningTripLegs.map(TripLegDraft::from),
                eveningTripLegs = normalizedSettings.eveningTripLegs.map(TripLegDraft::from)
            )
        }
    }
}

private enum class RevertDeductionChoice(
    val title: String,
    val description: String,
    val periods: List<TripPeriod>
) {
    WHOLE_DAY(
        title = "Whole day",
        description = "Undo today's automatic commute deduction for both periods.",
        periods = listOf(TripPeriod.MORNING, TripPeriod.EVENING)
    ),
    MORNING(
        title = "Morning deduction",
        description = "Undo only today's morning automatic deduction.",
        periods = listOf(TripPeriod.MORNING)
    ),
    EVENING(
        title = "Evening deduction",
        description = "Undo only today's evening automatic deduction.",
        periods = listOf(TripPeriod.EVENING)
    )
}

private data class RevertDeductionPeriodStatus(
    val period: TripPeriod,
    val lastDeductionDate: String,
    val revertedDate: String,
    val recordedAmount: Int,
    val configuredAmount: Int,
    val todayKey: String
) {
    val isDeductedToday: Boolean
        get() = lastDeductionDate == todayKey

    val isBlockedToday: Boolean
        get() = revertedDate == todayKey

    val refundAmount: Int
        get() = if (isDeductedToday) {
            recordedAmount.takeIf { amount -> amount > 0 } ?: configuredAmount
        } else {
            0
        }
}

private fun List<TripLegDraft>.toPreviewTripLegs(): List<TripLeg> =
    map { draft ->
        TripLeg(
            fare = draft.previewFare,
            isEnabled = draft.isEnabled
        )
    }

private fun List<TripLegDraft>.toTripLegsOrNull(): List<TripLeg>? {
    val tripLegs = mutableListOf<TripLeg>()

    for (draft in this) {
        val tripLeg = draft.toTripLegOrNull() ?: return null
        tripLegs += tripLeg
    }

    return tripLegs
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToDiagnostics: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { TransportPreferences(context) }
    val coroutineScope = rememberCoroutineScope()

    val storedSettings by prefs.fareSettingsFlow.collectAsState(initial = FareSettings.default())
    val skipToday by prefs.skipTodayFlow.collectAsState(initial = false)
    val lastMorningDate by prefs.lastDeductionDateFlow(TripPeriod.MORNING).collectAsState(initial = "")
    val lastEveningDate by prefs.lastDeductionDateFlow(TripPeriod.EVENING).collectAsState(initial = "")
    val lastMorningAmount by prefs.lastDeductionAmountFlow(TripPeriod.MORNING).collectAsState(initial = 0)
    val lastEveningAmount by prefs.lastDeductionAmountFlow(TripPeriod.EVENING).collectAsState(initial = 0)
    val revertedMorningDate by prefs.revertedDeductionDateFlow(TripPeriod.MORNING).collectAsState(initial = "")
    val revertedEveningDate by prefs.revertedDeductionDateFlow(TripPeriod.EVENING).collectAsState(initial = "")

    var draft by remember(storedSettings) {
        mutableStateOf(FareSettingsDraft.from(storedSettings))
    }
    var selectedRevertChoice by remember { mutableStateOf(RevertDeductionChoice.WHOLE_DAY) }
    var pendingRevertChoice by remember { mutableStateOf<RevertDeductionChoice?>(null) }
    var lastRevertMessage by remember { mutableStateOf<String?>(null) }

    val validatedSettings = draft.toFareSettingsOrNull()
    val previewSettings = draft.previewSettings
    val canSave = validatedSettings != null
    val todayKey = DeductionDayKey.today()
    val revertStatuses = listOf(
        RevertDeductionPeriodStatus(
            period = TripPeriod.MORNING,
            lastDeductionDate = lastMorningDate,
            revertedDate = revertedMorningDate,
            recordedAmount = lastMorningAmount,
            configuredAmount = storedSettings.totalFor(TripPeriod.MORNING),
            todayKey = todayKey
        ),
        RevertDeductionPeriodStatus(
            period = TripPeriod.EVENING,
            lastDeductionDate = lastEveningDate,
            revertedDate = revertedEveningDate,
            recordedAmount = lastEveningAmount,
            configuredAmount = storedSettings.totalFor(TripPeriod.EVENING),
            todayKey = todayKey
        )
    )

    fun statusesFor(choice: RevertDeductionChoice): List<RevertDeductionPeriodStatus> =
        choice.periods.mapNotNull { period -> revertStatuses.firstOrNull { status -> status.period == period } }

    fun canRevert(choice: RevertDeductionChoice): Boolean =
        statusesFor(choice).any { status -> status.isDeductedToday }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RouteZarWhite,
                    titleContentColor = RouteZarBlack
                )
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RouteZarWhite)
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                if (draft.hasValidationErrors) {
                    Text(
                        text = "Fix invalid fare values before saving.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Morning Total:", fontWeight = FontWeight.Bold)
                    Text(formatBalance(previewSettings.totalMorningDeduction))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Evening Total:", fontWeight = FontWeight.Bold)
                    Text(formatBalance(previewSettings.totalEveningDeduction))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Daily Total:", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        formatBalance(previewSettings.totalDailyDeduction),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(
                        onClick = {
                            draft = FareSettingsDraft.from(FareSettings.default())
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Gray,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Reset")
                    }
                    Button(
                        onClick = {
                            val settingsToSave = validatedSettings ?: return@Button
                            coroutineScope.launch {
                                prefs.saveFareSettings(settingsToSave)
                                onNavigateBack()
                            }
                        },
                        enabled = canSave,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RouteZarOrange,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(RouteZarWhite)
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(8.dp))
                TripSection(
                    title = "Morning Trip",
                    legs = draft.morningTripLegs,
                    total = previewSettings.totalMorningDeduction,
                    onLegsChanged = { newLegs ->
                        draft = draft.copy(morningTripLegs = newLegs)
                    }
                )
            }
            item {
                TripSection(
                    title = "Evening Trip",
                    legs = draft.eveningTripLegs,
                    total = previewSettings.totalEveningDeduction,
                    onLegsChanged = { newLegs ->
                        draft = draft.copy(eveningTripLegs = newLegs)
                    }
                )
            }
            item {
                Text(
                    text = "Automation",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = RouteZarBlack,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                
                SkipDeductionsTodayCard(
                    skipToday = skipToday,
                    onCheckedChange = { shouldSkip ->
                        coroutineScope.launch {
                            prefs.saveSkipToday(shouldSkip)
                        }
                    }
                )
                
                Spacer(modifier = Modifier.height(12.dp))

                RevertDeductionRecoveryCard(
                    selectedChoice = selectedRevertChoice,
                    statuses = revertStatuses,
                    lastResultMessage = lastRevertMessage,
                    onChoiceChanged = { choice ->
                        selectedRevertChoice = choice
                        lastRevertMessage = null
                    },
                    onReviewRevert = { pendingRevertChoice = selectedRevertChoice },
                    canRevertSelected = canRevert(selectedRevertChoice)
                )

                Spacer(modifier = Modifier.height(12.dp))
                
                DiagnosticsEntry(onClick = onNavigateToDiagnostics)
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    pendingRevertChoice?.let { choice ->
        RevertDeductionConfirmationDialog(
            choice = choice,
            statuses = statusesFor(choice),
            onDismiss = { pendingRevertChoice = null },
            onConfirm = {
                coroutineScope.launch {
                    val result = prefs.revertRecurringDeductionsForToday(choice.periods)
                    lastRevertMessage = result.toSettingsMessage()
                    pendingRevertChoice = null
                }
            }
        )
    }
}

@Composable
private fun RevertDeductionRecoveryCard(
    selectedChoice: RevertDeductionChoice,
    statuses: List<RevertDeductionPeriodStatus>,
    lastResultMessage: String?,
    onChoiceChanged: (RevertDeductionChoice) -> Unit,
    onReviewRevert: () -> Unit,
    canRevertSelected: Boolean
) {
    val selectedStatuses = statusesForChoice(selectedChoice, statuses)
    val selectedRefundAmount = selectedStatuses.sumOf { status -> status.refundAmount }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Revert Automatic Deduction",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Use this only to correct an automatic deduction that already happened, such as getting a lift or forgetting to enable skip deductions.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )

            Spacer(modifier = Modifier.height(12.dp))

            statuses.forEach { status ->
                RevertDeductionStatusRow(status = status)
                Spacer(modifier = Modifier.height(8.dp))
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Correction scope",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            Spacer(modifier = Modifier.height(4.dp))

            RevertDeductionChoice.values().forEach { choice ->
                RevertDeductionChoiceRow(
                    choice = choice,
                    selected = choice == selectedChoice,
                    onSelected = { onChoiceChanged(choice) }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Current automatic deductions are tracked as morning and evening periods. This version does not pretend to reverse individual leg history.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )

            lastResultMessage?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = RouteZarGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onReviewRevert,
                enabled = canRevertSelected,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = if (canRevertSelected) {
                        "Review Revert (${formatBalance(selectedRefundAmount)})"
                    } else {
                        "Nothing to revert for selection"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun RevertDeductionChoiceRow(
    choice: RevertDeductionChoice,
    selected: Boolean,
    onSelected: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(
            selected = selected,
            onClick = onSelected
        )

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = choice.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = RouteZarBlack
            )
            Text(
                text = choice.description,
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
    }
}

@Composable
private fun RevertDeductionStatusRow(status: RevertDeductionPeriodStatus) {
    val statusText = when {
        status.isDeductedToday -> "Automatic deduction recorded today"
        status.isBlockedToday -> "Already reverted and blocked for today"
        else -> "No automatic deduction recorded today"
    }
    val valueText = when {
        status.isDeductedToday -> "Restore ${formatBalance(status.refundAmount)}"
        status.isBlockedToday -> "Blocked"
        else -> formatBalance(status.configuredAmount)
    }
    val valueColor = when {
        status.isDeductedToday -> MaterialTheme.colorScheme.error
        status.isBlockedToday -> RouteZarGreen
        else -> Color.Gray
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = status.period.revertDisplayName(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = RouteZarBlack
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = valueText,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
private fun RevertDeductionConfirmationDialog(
    choice: RevertDeductionChoice,
    statuses: List<RevertDeductionPeriodStatus>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val refundAmount = statuses.sumOf { status -> status.refundAmount }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Confirm Deduction Revert") },
        text = {
            Column {
                Text(
                    text = "This correction will add ${formatBalance(refundAmount)} back to your balance for ${choice.title.lowercase()}."
                )

                Spacer(modifier = Modifier.height(12.dp))

                statuses.forEach { status ->
                    val action = when {
                        status.isDeductedToday -> "Restore ${formatBalance(status.refundAmount)}"
                        status.isBlockedToday -> "Keep blocked for today"
                        else -> "Block for today without changing balance"
                    }
                    Text(
                        text = "${status.period.revertDisplayName()}: $action",
                        style = MaterialTheme.typography.bodySmall,
                        color = RouteZarBlack
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "The selected period is also blocked from running again today, so the automatic job cannot immediately re-deduct it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Revert")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = RouteZarBlack)
            }
        }
    )
}

private fun statusesForChoice(
    choice: RevertDeductionChoice,
    statuses: List<RevertDeductionPeriodStatus>
): List<RevertDeductionPeriodStatus> =
    choice.periods.mapNotNull { period -> statuses.firstOrNull { status -> status.period == period } }

private fun TripPeriod.revertDisplayName(): String = when (this) {
    TripPeriod.MORNING -> "Morning deduction"
    TripPeriod.EVENING -> "Evening deduction"
}

private fun DeductionRevertResult.toSettingsMessage(): String {
    val refunded = if (refundAmount > 0) {
        "Restored ${formatBalance(refundAmount)}."
    } else {
        "No balance change."
    }
    val blocked = blockedPeriods.joinToString { period -> period.revertDisplayName() }
    return "$refunded Blocked $blocked for today."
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
private fun DiagnosticsEntry(onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = Color.Gray
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Automation Status",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = RouteZarBlack
                    )
                    Text(
                        text = "Diagnostics and background tasks",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                }
            }
            Text(
                text = "View",
                color = RouteZarOrange,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun TripSection(
    title: String,
    legs: List<TripLegDraft>,
    total: Int,
    onLegsChanged: (List<TripLegDraft>) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = RouteZarBlack)
            Spacer(modifier = Modifier.height(16.dp))

            when {
                legs.isEmpty() -> {
                    Text(
                        text = "No legs configured. This trip will be skipped.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                total <= 0 -> {
                    Text(
                        text = "This trip currently resolves to R 0 and will be skipped.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            legs.forEachIndexed { index, leg ->
                LegItem(
                    index = index,
                    leg = leg,
                    onLegChanged = { newLeg ->
                        val newLegs = legs.toMutableList()
                        newLegs[index] = newLeg
                        onLegsChanged(newLegs)
                    },
                    onRemove = {
                        val newLegs = legs.toMutableList()
                        newLegs.removeAt(index)
                        onLegsChanged(newLegs)
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            TextButton(
                onClick = {
                    val newLegs = legs.toMutableList()
                    newLegs.add(
                        TripLegDraft(
                            fareInput = DEFAULT_TAXI_LEG_FARE.toString(),
                            isEnabled = true
                        )
                    )
                    onLegsChanged(newLegs)
                },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("Add Leg", color = RouteZarOrange, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LegItem(
    index: Int,
    leg: TripLegDraft,
    onLegChanged: (TripLegDraft) -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "Leg ${index + 1}",
            modifier = Modifier
                .weight(1f)
                .padding(top = 16.dp),
            color = RouteZarBlack
        )

        OutlinedTextField(
            value = leg.fareInput,
            onValueChange = { text ->
                onLegChanged(leg.copy(fareInput = text))
            },
            label = { Text("Fare") },
            isError = leg.validationError != null,
            supportingText = {
                leg.validationError?.let { validationError ->
                    Text(validationError)
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(120.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.width(8.dp))

        Switch(
            checked = leg.isEnabled,
            onCheckedChange = { isChecked ->
                onLegChanged(leg.copy(isEnabled = isChecked))
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = RouteZarOrange,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.LightGray
            ),
            modifier = Modifier.padding(top = 12.dp)
        )

        IconButton(
            onClick = onRemove,
            modifier = Modifier.padding(top = 4.dp)
        ) {
            Icon(Icons.Default.Delete, contentDescription = "Remove Leg", tint = Color.Red)
        }
    }
}
