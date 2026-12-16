package za.route

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

internal val Lime = Color(0xFFCEFA7A)
internal val Ink = Color(0xFF101814)
internal val Panel = Color(0xFF1C2722)
internal val Muted = Color(0xFFA9BCB2)
internal val Accent = Color(0xFFFFB77A)

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        access = store.permissions()
    }
    private var access by mutableStateOf(false)
    private var sessionVisible by mutableStateOf(false)
    private val sync = MorningSync()
    private var tick = 0L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store.get(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Lime, onPrimary = Ink,
                background = Ink, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Ink) {
                    App()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        store.refresh()
        access = store.permissions()
        sessionVisible = true
    }

    override fun onStop() {
        sessionVisible = false
        val j = store.data
        j.active?.let { store.save(j.copy(active = it.pause()), false) }
        super.onStop()
    }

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

    @Composable
    private fun App() {
        val j = store.data
        val s = j.active
        val prompt = j.prompt
        var page by rememberSaveable { mutableStateOf("Today") }
        var variant by rememberSaveable { mutableStateOf(Variant.Standard) }
        var confirm by remember { mutableStateOf(false) }
        var time by remember { mutableLongStateOf(System.currentTimeMillis()) }
        val running = s != null && !s.review && !s.paused
        val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 75) }.getOrNull() }
        DisposableEffect(Unit) { onDispose { tone?.release() } }
        DisposableEffect(running) {
            if (running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        LaunchedEffect(sessionVisible, running) {
            if (!sessionVisible) return@LaunchedEffect
            tick = SystemClock.elapsedRealtime()
            while (sessionVisible) {
                delay(if (running) 200 else 1000)
                time = System.currentTimeMillis()
                if (localDate(time) != store.data.day) {
                    store.refresh()
                    page = "Today"
                    continue
                }
                val old = store.data.active ?: continue
                if (old.paused || old.review || !running) continue
                val stamp = SystemClock.elapsedRealtime()
                val next = old.advance(stamp - tick)
                tick = stamp
                if (next.index != old.index || next.resting != old.resting)
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
                val before = store.data
                val remind = before.prompt
                val changed = next.review && next.slot == Slot.Afternoon && remind != null
                val updated = if (changed) remind?.copy(at = time + 60000) else remind
                store.save(before.copy(active = next, prompt = updated), changed)
            }
        }
        LaunchedEffect(sessionVisible, j.day, j.receipt?.end) {
            if (sessionVisible) sync.connect(this@MainActivity, store)
        }
        LaunchedEffect(prompt?.signal) {
            if (prompt != null && s == null) {
                page = "Afternoon"
                if (prompt.signal == Signal.Due) variant = Variant.Standard
            }
        }
        LaunchedEffect(j.day) { confirm = false }
        val alarm = prompt != null && s == null
        BackHandler(enabled = page != "Today" || s != null || alarm) {
            if (s != null || alarm) confirm = true else page = "Today"
        }
        if (confirm) {
            val afternoon = s?.slot == Slot.Afternoon || alarm
            AlertDialog(onDismissRequest = { confirm = false },
                title = { Text(if (afternoon) "Skip this afternoon?" else "Discard session?") },
                text = { Text(if (afternoon) "Route records an override and stops today's reminders. This won't count as completion."
                    else "You'll lose this attempt. Your morning routine will still be due.") },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Go back") } },
                confirmButton = { TextButton(onClick = {
                    if (afternoon) store.overrideToday() else store.save(store.data.copy(active = null))
                    confirm = false
                    page = "Today"
                }) { Text(if (afternoon) "Skip today" else "Discard", color = Accent) } })
        }
        key(page, s?.review, s != null, alarm) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Route", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Lime)
                    Spacer(Modifier.weight(1f))
                    if (s == null && !alarm && page != "Today")
                        TextButton(onClick = { page = "Today" }) { Text("Back to today") }
                    else Note(localDate(time, "EEE, d MMM"))
                }
                when {
                    s != null && s.review -> Review(s, { effort ->
                        val latest = store.data
                        if (latest.active?.start == s.start) {
                            val result = latest.submit(System.currentTimeMillis(), effort)
                            if (result.active == null) {
                                store.quiet()
                                store.save(result)
                                page = "Saved"
                            }
                        }
                    }, { confirm = true })
                    s != null -> Timer(s, { event ->
                        val current = store.data
                        val a = current.active
                        if (a != null && !a.review) {
                            val next = when (event) {
                                "rest" -> a.skipRest()
                                "more" -> a.extend()
                                else -> if (a.paused) a.copy(paused = false) else a.pause()
                            }
                            val left = next.moves.drop(next.index).sumOf { it.seconds } +
                                (next.moves.size - next.index - 1).coerceAtLeast(0) * next.restSeconds +
                                (if (next.resting) next.restSeconds else 0)
                            val due = System.currentTimeMillis() + left * 1000L - next.elapsed + 60000L
                            val updated = if (a.slot == Slot.Afternoon && !next.paused)
                                current.prompt?.copy(at = due) else current.prompt
                            if (a.paused && a.slot == Slot.Afternoon) store.quiet()
                            store.save(current.copy(active = next, prompt = updated))
                        }
                    }, { confirm = true })
                    alarm && prompt?.signal == Signal.Due -> {
                        Title("Time to move")
                        Note("Afternoon routine  /  ${j.plan.buffer} minutes to prepare after you acknowledge.")
                        Primary("Acknowledge") { store.acknowledge() }
                        TextButton(onClick = { confirm = true }) { Text("Skip today") }
                    }
                    alarm || page == "Morning" || page == "Afternoon" -> {
                        val slot = if (alarm || page == "Afternoon") Slot.Afternoon else Slot.Morning
                        if (prompt?.signal == Signal.Prepare)
                            Text("Get ready   " + clock(((prompt.at - time + 999) / 1000).toInt().coerceAtLeast(0)),
                                color = Accent, fontSize = 24.sp)
                        if (prompt?.signal == Signal.Start) Text("Preparation time is up", color = Accent)
                        PlanView(j.plan, slot, variant, { variant = it }) {
                            val latest = store.data
                            val started = latest.begin(slot, variant, System.currentTimeMillis())
                            if (started.active != null) {
                                store.quiet()
                                store.save(started)
                                page = "Today"
                            }
                        }
                        if (alarm) TextButton(onClick = { confirm = true }) { Text("Skip today") }
                    }
                    page == "Edit" -> Editor(j.plan, access, ::requestAccess) { plan ->
                        store.save(store.data.copy(plan = plan))
                        page = "Today"
                    }
                    page == "History" -> History(j)
                    page == "Saved" -> {
                        Title("Routine saved")
                        j.entries.firstOrNull()?.let { Summary(it) }
                        Note(sync.status)
                        Primary("Done") { page = "Today" }
                    }
                    else -> {
                        Title("Today")
                        Note("${Slot.entries.count { j.done(it) }} of 2 sessions complete")
                        Slot.entries.forEach { slot ->
                            val done = j.done(slot)
                            val label = when {
                                done -> "Completed"
                                slot == Slot.Morning -> "Before DSA & SQL  /  No alarm"
                                j.handled -> "Skipped today  /  Start manually"
                                !j.plan.alarm -> "Start any time  /  Alarm off"
                                !access -> "Alarm needs permission"
                                else -> "Alarm at " + clock(j.plan.minute) + " SAST"
                            }
                            Tile(Modifier.clickable(enabled = !done) {
                                variant = Variant.Standard
                                page = slot.name
                            }) {
                                Text("${slot.name} routine", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                Note(label)
                                if (!done) Text("View plan   →", color = Lime)
                            }
                        }
                        Row {
                            TextButton(onClick = { page = "Edit" }) { Text("Edit routine & alarm") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { page = "History" }) { Text("History") }
                        }
                        Note(sync.status)
                        if (sync.enabled) TextButton(onClick = { sync.connect(this@MainActivity, store) }) {
                            Text("Check sync")
                        }
                    }
                }
            }
        }
    }
}
