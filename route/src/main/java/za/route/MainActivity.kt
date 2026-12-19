package za.route

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import za.route.session.OwnershipState
import za.route.session.RouteProcessOwner
import za.route.ui.RouteApp

internal val Lime = Color(0xFFCEFA7A)
internal val Ink = Color(0xFF101814)
internal val Panel = Color(0xFF1C2722)
internal val Muted = Color(0xFFA9BCB2)
internal val Accent = Color(0xFFFFB77A)

/**
 * Hosts the Compose surface and forwards lifecycle events synchronously. It owns no Route state and writes
 * nothing: the process owner decides when commands exist, and Room is the only authority.
 */
class MainActivity : ComponentActivity() {
    private val owner by lazy { RouteProcessOwner.get(this) }
    private var access by mutableStateOf(false)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { access = hasAccess() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        owner.start()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Lime, onPrimary = Ink,
                background = Ink, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Ink) { Host() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        access = hasAccess()
        owner.setForeground(true)
    }

    override fun onStop() {
        // Synchronous at the event source: the departure is captured before any later tick.
        owner.setForeground(false)
        super.onStop()
    }

    private fun hasAccess() = NotificationManagerCompat.from(this).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 31 || (getSystemService(ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms())

    private fun requestAccess() {
        when {
            Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            Build.VERSION.SDK_INT >= 31 && !(getSystemService(ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms() ->
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            Build.VERSION.SDK_INT >= 26 -> startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            else -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Composable
    private fun Host() {
        val ownership by owner.state.collectAsState()
        when (val current = ownership) {
            OwnershipState.Preparing -> Column(Modifier.safeDrawingPadding().padding(22.dp)) {
                Text("Route", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Lime)
                Note("Preparing your saved routine…")
            }
            is OwnershipState.Failed -> Column(Modifier.safeDrawingPadding().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Route", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Lime)
                Title("Route can't start yet")
                Note(current.detail)
                Note("Your earlier data is untouched. Nothing was changed.")
                Primary("Retry") { owner.retry() }
            }
            is OwnershipState.Ready -> RouteApp(current.session.controller, access, ::requestAccess, ::keepScreenOn)
        }
    }
}
