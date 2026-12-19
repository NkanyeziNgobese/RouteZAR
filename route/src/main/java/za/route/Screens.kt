package za.route

import android.app.TimePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import za.route.data.ConfigurationDraft
import za.route.data.DraftExercise
import za.route.data.HistoryEntry
import za.route.data.Provenance
import za.route.domain.AttemptState
import za.route.domain.OccurrenceOutcome
import za.route.domain.VariantDefinition
import za.route.domain.VariantId
import za.route.domain.timer.GuidedCheckpoint
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.SuspensionReason
import za.route.ui.ConfirmationUi

@Composable
fun Tile(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun Title(text: String) = Text(text, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)

@Composable
fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Muted, fontSize = 15.sp, lineHeight = 21.sp)

@Composable
fun Primary(text: String, enabled: Boolean = true, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun PairLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(value, color = Lime, fontWeight = FontWeight.SemiBold)
    }
}

internal fun millisClock(millis: Long) = clock((millis / 1000).toInt())

internal fun friendlyDate(serviceDate: String): String = runCatching {
    val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("Africa/Johannesburg") }.parse(serviceDate)!!
    SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH).apply { timeZone = TimeZone.getTimeZone("Africa/Johannesburg") }.format(parsed)
}.getOrDefault(serviceDate)

private fun VariantDefinition.totalSeconds() = targets.sumOf { it.seconds }

@Composable
internal fun PlanView(
    label: String, variants: List<VariantDefinition>, variant: VariantId, choose: (VariantId) -> Unit,
    stale: Boolean, start: () -> Unit,
) {
    val selected = variants.firstOrNull { it.id == variant } ?: variants.first()
    Title("$label routine")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        variants.forEach { v ->
            FilterChip(selected = selected.id == v.id, onClick = { choose(v.id) }, label = { Text(v.name) },
                modifier = Modifier.testTag("variant-${v.id.value}"))
        }
    }
    Note(when (selected.id.value) {
        "short" -> "All exercises at half time."
        "priority" -> "Only your priority exercises."
        else -> "All exercises at your planned durations."
    })
    if (stale) Note("This plan was prepared earlier today. Edits you make now apply to sessions that haven't been prepared yet.")
    Tile {
        selected.targets.forEach { PairLine(it.name, clock(it.seconds)) }
        HorizontalDivider()
        PairLine("Rest between exercises", clock(selected.restSeconds))
        PairLine("Total with breaks", clock(selected.totalSeconds() + selected.restSeconds * (selected.targets.size - 1)))
    }
    Primary("Start routine", enabled = true) { start() }
    Note("Keep Route open. Leaving the app pauses your timer.")
}

@Composable
internal fun Guided(
    checkpoint: GuidedCheckpoint, remainingMillis: Long, slotLabel: String,
    pause: () -> Unit, resume: () -> Unit, skipRest: () -> Unit, extend: () -> Unit, end: () -> Unit,
) {
    val interval = checkNotNull(checkpoint.interval)
    val definition = checkpoint.attempt.definition
    val stopped = checkpoint.attempt.state == AttemptState.PAUSED || checkpoint.attempt.state == AttemptState.INTERRUPTED
    val position = if (interval.kind == IntervalKind.COUNTDOWN) 0 else ((interval.id.ordinal + 1) / 2).toInt()
    Note("${slotLabel.uppercase()}   /   ${definition.name.uppercase()}   /   $position OF ${definition.targets.size}")
    Title(when (interval.kind) {
        IntervalKind.COUNTDOWN -> "Get ready"
        IntervalKind.REST -> "Rest"
        IntervalKind.EXERCISE -> interval.exercise?.name.orEmpty()
    })
    val seconds = ((remainingMillis + 999) / 1000).toInt()
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(242.dp).padding(8.dp)) {
            val stroke = Stroke(12.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Panel, style = stroke)
            drawArc(if (interval.kind == IntervalKind.REST) Accent else Lime, -90f,
                360f * (remainingMillis.toFloat() / interval.targetMillis.coerceAtLeast(1)), false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (interval.kind == IntervalKind.COUNTDOWN) seconds.toString() else clock(seconds),
                fontSize = 52.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("remaining"))
            Note(when (checkpoint.attempt.state) {
                AttemptState.PAUSED -> "Paused"
                AttemptState.INTERRUPTED -> "Stopped"
                else -> if (interval.presented) "Remaining" else "Starting…"
            })
        }
    }
    if (checkpoint.attempt.state == AttemptState.INTERRUPTED) {
        Note("Time away from Route was not counted. Tap Resume when you're ready.")
    }
    val next = when {
        interval.kind == IntervalKind.REST -> definition.targets.getOrNull((interval.id.ordinal / 2).toInt())?.name
        interval.kind == IntervalKind.COUNTDOWN -> definition.targets.first().name
        else -> definition.targets.getOrNull(position)?.name
    }
    Tile { PairLine("Next", next ?: "Review session") }
    Primary(if (stopped) "Resume" else "Pause") { if (stopped) resume() else pause() }
    Row {
        when (interval.kind) {
            IntervalKind.REST -> TextButton(enabled = !stopped && interval.presented, onClick = skipRest) { Text("Skip rest") }
            IntervalKind.EXERCISE -> TextButton(enabled = !stopped && interval.presented, onClick = extend) { Text("Add 10 seconds") }
            IntervalKind.COUNTDOWN -> Unit
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = end) { Text("End early", color = Accent) }
    }
}

@Composable
internal fun Review(
    checkpoint: GuidedCheckpoint, confirmation: ConfirmationUi, confirm: (Int?) -> Unit,
    reload: () -> Unit, discard: () -> Unit,
) {
    var effort by rememberSaveable(checkpoint.attempt.id.value) { mutableIntStateOf(0) }
    val exercises = checkpoint.results.filter { it.interval.kind == IntervalKind.EXERCISE }
    val rests = checkpoint.results.filter { it.interval.kind == IntervalKind.REST }
    val settledExercise = exercises.sumOf { it.interval.accountedMillis }
    val pauses = checkpoint.suspensionResults.count { it.suspension.reason == SuspensionReason.USER_PAUSE }
    val interruptions = checkpoint.suspensionResults.size - pauses
    Title("Review session")
    Note("Confirm you performed the exercises. Route timed each interval.")
    Tile {
        exercises.forEach {
            val extra = it.interval.extensions.sumOf { e -> e.millis }
            PairLine(it.interval.exercise?.name.orEmpty(),
                millisClock(it.interval.accountedMillis) + if (extra > 0) "  (+${millisClock(extra)})" else "")
        }
        HorizontalDivider()
        PairLine("Exercise", millisClock(settledExercise))
        PairLine("Rest", millisClock(rests.sumOf { it.interval.accountedMillis }))
        PairLine("Skipped breaks", rests.count { it.outcome == za.route.domain.timer.IntervalOutcome.SKIPPED }.toString())
        PairLine("Pauses  /  interruptions", "$pauses  /  $interruptions")
    }
    Text("Effort  /  " + if (effort == 0) "Optional" else "$effort out of 10")
    Slider(value = effort.toFloat(), onValueChange = { effort = it.toInt() }, valueRange = 0f..10f, steps = 9)
    val busy = confirmation is ConfirmationUi.Requested || confirmation is ConfirmationUi.Saving
    when (confirmation) {
        is ConfirmationUi.Failed -> Note("Not saved yet. " + confirmation.detail)
        is ConfirmationUi.Rejected -> Note("Not saved. " + confirmation.detail)
        ConfirmationUi.Requested -> Note("Confirming…")
        ConfirmationUi.Saving -> Note("Saving…")
        ConfirmationUi.Idle -> Unit
    }
    Primary(when (confirmation) {
        is ConfirmationUi.Failed -> "Retry save"
        ConfirmationUi.Requested, ConfirmationUi.Saving -> "Saving…"
        else -> "Confirm & save"
    }, enabled = !busy) { confirm(effort.takeIf { it > 0 }) }
    if (confirmation is ConfirmationUi.Rejected) TextButton(onClick = reload) { Text("Reload") }
    TextButton(enabled = !busy, onClick = discard) { Text("Discard session", color = Accent) }
}

@Composable
internal fun Summary(entry: HistoryEntry) {
    Tile {
        PairLine(friendlyDate(entry.id.serviceDate), entry.label)
        Text(when (entry.outcome) {
            OccurrenceOutcome.COMPLETED -> "Completed"
            OccurrenceOutcome.OVERRIDDEN -> "Skipped · not counted as exercise"
            OccurrenceOutcome.MISSED -> "Missed"
            else -> if (entry.conflict != null) "Needs inspection" else "Not completed"
        }, fontWeight = FontWeight.Bold)
        entry.provenance?.let {
            Note(if (it == Provenance.NATIVE) "Recorded in Route" else "Imported from an earlier version of Route")
        }
        if (entry.outcome == OccurrenceOutcome.COMPLETED) {
            entry.variantName?.let { Note("Variant  /  $it") }
            val planned = entry.plannedSeconds?.let { clock(it) } ?: "unknown"
            val measured = entry.exerciseMillis?.let { millisClock(it) }
            Note(if (measured != null) "Exercise time  /  $measured of $planned planned"
                else "Planned $planned  /  measured time was not recorded")
            Note("Effort  /  ${entry.effort ?: "–"}")
        }
        entry.settledAtWallMillis?.let { Note("Settled " + localDate(it, "d MMM yyyy, HH:mm")) }
        if (entry.abandonedAttempts > 0) Note("${entry.abandonedAttempts} session(s) ended early without saving")
        if (entry.expiredAttempts > 0) Note("${entry.expiredAttempts} session(s) expired at midnight")
        entry.conflict?.let { Note("Records disagree: $it") }
    }
}

@Composable
internal fun History(entries: List<HistoryEntry>) {
    Title("History")
    if (entries.isEmpty()) Note("Your first saved session will appear here.")
    var count by remember { mutableIntStateOf(7) }
    entries.take(count).forEach { Summary(it) }
    if (entries.size > count) TextButton(onClick = { count += 7 }) { Text("Show older sessions") }
}

@Composable
private fun Stepper(label: String, value: String, less: () -> Unit, more: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton(onClick = less) { Text("−", fontSize = 20.sp) }
        Text(value, color = Lime)
        TextButton(onClick = more) { Text("+", fontSize = 20.sp) }
    }
}

/** Survives Activity recreation, process death and a round trip through system settings. */
internal val DraftSaver = Saver<ConfigurationDraft, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<ConfigurationDraft>(it) },
)

@Composable
internal fun Editor(
    initial: ConfigurationDraft, access: Boolean, preparedToday: Boolean, request: () -> Unit,
    save: (ConfigurationDraft, (String?) -> Unit) -> Unit,
) {
    var p by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(initial) }
    var failure by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Title("Edit routine")
    Note("Saved changes apply to sessions you start from now. A session that is already prepared or saved keeps the plan it used" +
        if (preparedToday) ", so a plan prepared today changes from tomorrow." else ".")
    Tile {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Afternoon alarm", Modifier.weight(1f))
            Switch(checked = p.afternoonEnabled, onCheckedChange = { p = p.copy(afternoonEnabled = it) },
                modifier = Modifier.testTag("alarm-switch"))
        }
        if (p.afternoonEnabled) {
            TextButton(onClick = {
                TimePickerDialog(context, { _, h, m -> p = p.copy(afternoonMinute = h * 60 + m) },
                    p.afternoonMinute / 60, p.afternoonMinute % 60, true).show()
            }) { Text("Daily at " + clock(p.afternoonMinute) + " SAST  /  Change") }
            Stepper("Prep", "${p.preparationMinutes} min", { p = p.copy(preparationMinutes = maxOf(1, p.preparationMinutes - 1)) },
                { p = p.copy(preparationMinutes = minOf(30, p.preparationMinutes + 1)) })
            Note("Your reminder settings are saved. Alarm delivery is paused in this version, so Route will not ring.")
            if (!access) {
                Note("Allow notifications and Alarms & reminders for when delivery returns. Return here after each step. Your edits are kept.")
                TextButton(onClick = request) { Text("Allow access") }
            }
        }
        Stepper("Rest", clock(p.restSeconds), { p = p.copy(restSeconds = maxOf(0, p.restSeconds - 5)) },
            { p = p.copy(restSeconds = minOf(300, p.restSeconds + 5)) })
    }
    p.exercises.forEachIndexed { index, m ->
        fun change(move: DraftExercise) { p = p.copy(exercises = p.exercises.toMutableList().apply { set(index, move) }) }
        Tile {
            OutlinedTextField(value = m.name, onValueChange = { change(m.copy(name = it.take(35))) },
                modifier = Modifier.fillMaxWidth().testTag("exercise-name-$index"), singleLine = true,
                label = { Text("Exercise ${index + 1}") })
            Stepper("Time", clock(m.seconds), { change(m.copy(seconds = maxOf(5, m.seconds - 5))) },
                { change(m.copy(seconds = minOf(1800, m.seconds + 5))) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = m.priority, onCheckedChange = { change(m.copy(priority = it)) })
                Text("Priority", Modifier.weight(1f))
                TextButton(enabled = p.exercises.size > 1, onClick = {
                    p = p.copy(exercises = p.exercises.filterIndexed { i, _ -> i != index })
                }) { Text("Remove", color = Accent) }
            }
        }
    }
    if (p.exercises.size < 12) TextButton(onClick = { p = p.copy(exercises = p.exercises + DraftExercise(null, "", 60, false)) }) {
        Text("Add exercise")
    }
    val valid = runCatching { p.validate() }.isSuccess && p.exercises.all { it.name.isNotBlank() }
    if (!valid) Note("Check exercise names, priority selection and reminder settings.")
    failure?.let { Note("Not saved. $it") }
    Primary(if (saving) "Saving…" else "Save changes", valid && !saving) {
        saving = true
        failure = null
        save(p) { error -> saving = false; failure = error }
    }
}
