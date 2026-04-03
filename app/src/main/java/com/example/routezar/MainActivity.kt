package com.example.routezar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DecimalFormat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Schedule best-effort background deduction jobs securely using KEEP policy
        WorkScheduler.scheduleDeductions(this)
        
        enableEdgeToEdge()

        setContent {
            RouteZARTheme {
                RouteZARHomeScreen()
            }
        }
    }
}

/**
 * App color palette for the current RouteZAR design direction.
 * We keep the theme minimal and high-contrast for visibility.
 */
private val RouteZarOrange = Color(0xFFFFA500)
private val RouteZarWhite = Color(0xFFF5F5F5)
private val RouteZarBlack = Color(0xFF000000)
private val RouteZarCardBorder = Color(0xFFD9D9D9)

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
fun RouteZARHomeScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { TransportPreferences(context) }
    val coroutineScope = rememberCoroutineScope()

    val balance by prefs.balanceFlow.collectAsState(initial = 1500)
    val skipToday by prefs.skipTodayFlow.collectAsState(initial = false)
    var showTopUpDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RouteZarWhite)
            .padding(horizontal = 24.dp, vertical = 32.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(120.dp))

            Text(
                text = formatBalance(balance),
                fontSize = 64.sp,
                fontWeight = FontWeight.ExtraBold,
                color = RouteZarBlack
            )

            Spacer(modifier = Modifier.height(56.dp))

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

            Spacer(modifier = Modifier.height(80.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = RouteZarWhite),
                border = androidx.compose.foundation.BorderStroke(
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
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Skip Deductions Today",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = RouteZarBlack
                        )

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
    }
}

@Composable
fun TopUpDialog(
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "Top Up / Payday", fontWeight = FontWeight.Bold)
        },
        text = {
            Column {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input ->
                        amountText = input
                        errorMessage = null // clear error when user types
                    },
                    label = { Text("Amount (R)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = errorMessage != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (amountText.isBlank()) {
                        errorMessage = "Please enter an amount."
                        return@TextButton
                    }
                    val amount = amountText.toIntOrNull()
                    if (amount == null) {
                        errorMessage = "Invalid numeric input."
                    } else if (amount <= 0) {
                        errorMessage = "Amount must be greater than 0."
                    } else {
                        onConfirm(amount)
                    }
                }
            ) {
                Text("Confirm", color = RouteZarOrange, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = RouteZarBlack)
            }
        },
        containerColor = RouteZarWhite
    )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun RouteZARHomeScreenPreview() {
    RouteZARTheme {
        RouteZARHomeScreen()
    }
}