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
import androidx.compose.material.icons.filled.Notifications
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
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
import java.util.Locale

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
    onNavigateToDiagnostics: () -> Unit,
    onRequestNotificationPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember(context) { TransportPreferences(context) }
    val coroutineScope = rememberCoroutineScope()

    val storedSettings by prefs.fareSettingsFlow.collectAsState(initial = FareSettings.default())
    val remindersEnabled by prefs.remindersEnabledFlow.collectAsState(initial = false)
    val morningReminderTime by prefs.morningReminderTimeFlow.collectAsState(initial = "08:00")
    val eveningReminderTime by prefs.eveningReminderTimeFlow.collectAsState(initial = "17:30")

    var draft by remember(storedSettings) {
        mutableStateOf(FareSettingsDraft.from(storedSettings))
    }

    val validatedSettings = draft.toFareSettingsOrNull()
    val previewSettings = draft.previewSettings
    val canSave = validatedSettings != null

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
                NotificationSettingsSection(
                    enabled = remindersEnabled,
                    morningTime = morningReminderTime,
                    eveningTime = eveningReminderTime,
                    onEnabledChange = { enabled ->
                        coroutineScope.launch {
                            prefs.saveRemindersEnabled(enabled)
                            WorkScheduler.scheduleCommuteReminders(context, morningReminderTime, eveningReminderTime, enabled)
                            if (enabled) {
                                onRequestNotificationPermission()
                            }
                        }
                    },
                    onMorningTimeChange = { time ->
                        coroutineScope.launch {
                            prefs.saveMorningReminderTime(time)
                            WorkScheduler.scheduleCommuteReminders(context, time, eveningReminderTime, remindersEnabled)
                        }
                    },
                    onEveningTimeChange = { time ->
                        coroutineScope.launch {
                            prefs.saveEveningReminderTime(time)
                            WorkScheduler.scheduleCommuteReminders(context, morningReminderTime, time, remindersEnabled)
                        }
                    }
                )
            }

            item {
                Text(
                    text = "Commute Controls",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = RouteZarBlack,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                ManualCommuteSettingsCard()

                Spacer(modifier = Modifier.height(12.dp))

                DiagnosticsEntry(onClick = onNavigateToDiagnostics)
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationSettingsSection(
    enabled: Boolean,
    morningTime: String,
    eveningTime: String,
    onEnabledChange: (Boolean) -> Unit,
    onMorningTimeChange: (String) -> Unit,
    onEveningTimeChange: (String) -> Unit
) {
    var showMorningPicker by remember { mutableStateOf(false) }
    var showEveningPicker by remember { mutableStateOf(false) }

    Column {
        Text(
            text = "Notifications",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = RouteZarBlack,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, RouteZarCardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Notifications, contentDescription = null, tint = RouteZarOrange)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Commute Reminders", fontWeight = FontWeight.Bold)
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = onEnabledChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = RouteZarOrange
                        )
                    )
                }

                if (enabled) {
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    TimeRow(
                        label = "Morning Reminder",
                        time = morningTime,
                        onClick = { showMorningPicker = true }
                    )
                    
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    TimeRow(
                        label = "Afternoon Reminder",
                        time = eveningTime,
                        onClick = { showEveningPicker = true }
                    )
                }
            }
        }
    }

    if (showMorningPicker) {
        TimePickerDialog(
            initialTime = morningTime,
            onDismiss = { showMorningPicker = false },
            onTimeSelected = { 
                onMorningTimeChange(it)
                showMorningPicker = false
            }
        )
    }

    if (showEveningPicker) {
        TimePickerDialog(
            initialTime = eveningTime,
            onDismiss = { showEveningPicker = false },
            onTimeSelected = { 
                onEveningTimeChange(it)
                showEveningPicker = false
            }
        )
    }
}

@Composable
private fun TimeRow(
    label: String,
    time: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onClick) {
            Text(time, fontWeight = FontWeight.Bold, color = RouteZarOrange)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    initialTime: String,
    onDismiss: () -> Unit,
    onTimeSelected: (String) -> Unit
) {
    val initialTimeParts = initialTime.split(":")
    val state = rememberTimePickerState(
        initialHour = initialTimeParts.getOrNull(0)?.toIntOrNull() ?: 8,
        initialMinute = initialTimeParts.getOrNull(1)?.toIntOrNull() ?: 0,
        is24Hour = true
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val formattedTime = String.format(Locale.US, "%02d:%02d", state.hour, state.minute)
                onTimeSelected(formattedTime)
            }) {
                Text("OK", color = RouteZarOrange)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.Gray)
            }
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state = state)
            }
        }
    )
}

@Composable
private fun ManualCommuteSettingsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, RouteZarCardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Manual commute deductions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = RouteZarBlack
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Morning and Evening deductions now happen from Home only after you tap Deduct.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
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
                        text = "Commute Status",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = RouteZarBlack
                    )
                    Text(
                        text = "Manual state and legacy guards",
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
