package za.route

import android.app.TimePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
fun Tile(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun Title(text: String) = Text(text, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)

@Composable
fun Note(text: String) = Text(text, color = Muted, fontSize = 15.sp, lineHeight = 21.sp)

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

@Composable
fun PlanView(plan: Plan, slot: Slot, variant: Variant, choose: (Variant) -> Unit, start: () -> Unit) {
    val moves = plan.select(variant)
    Title("${slot.name} routine")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Variant.entries.forEach { v ->
            FilterChip(selected = variant == v, onClick = { choose(v) }, label = { Text(v.name) })
        }
    }
    Note(when (variant) {
        Variant.Standard -> "All exercises at your planned durations."
        Variant.Short -> "All exercises at half time."
        Variant.Priority -> "Only your priority exercises."
    })
    Tile {
        moves.forEach { PairLine(it.name, clock(it.seconds)) }
        HorizontalDivider()
        PairLine("Rest between exercises", clock(plan.rest))
        PairLine("Total with breaks", clock(moves.sumOf { it.seconds } + plan.rest * (moves.size - 1)))
    }
    Primary("Start routine", moves.isNotEmpty(), start)
    Note("Keep Route open. Leaving the app pauses your timer.")
}

@Composable
fun Timer(s: Session, action: (String) -> Unit, discard: () -> Unit) {
    Note("${s.slot.name.uppercase()}   /   ${s.variant.name.uppercase()}   /   ${s.index + 1} OF ${s.moves.size}")
    Title(if (s.resting) "Rest" else s.moves[s.index].name)
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(242.dp).padding(8.dp)) {
            val stroke = Stroke(12.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Panel, style = stroke)
            drawArc(if (s.resting) Accent else Lime, -90f,
                360f * (1f - s.elapsed.toFloat() / s.target), false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock(s.remaining), fontSize = 52.sp, fontWeight = FontWeight.Bold)
            Note(if (s.paused) "Paused" else "Remaining")
        }
    }
    val next = s.moves.getOrNull(if (s.resting) s.index else s.index + 1)
    Tile { PairLine("Next", next?.name ?: "Review session") }
    Primary(if (s.paused) "Resume" else "Pause") { action("pause") }
    Row {
        if (s.resting) TextButton(enabled = !s.paused, onClick = { action("rest") }) { Text("Skip rest") }
        else TextButton(onClick = { action("more") }) { Text("Add 10 seconds") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = discard) { Text("End early", color = Accent) }
    }
}

@Composable
fun Review(s: Session, submit: (Int?) -> Unit, discard: () -> Unit) {
    var effort by rememberSaveable(s.start) { mutableIntStateOf(0) }
    Title("Review session")
    Note("Confirm you performed the exercises. Route timed each interval.")
    Tile {
        s.moves.forEach { PairLine(it.name, clock(it.seconds)) }
        HorizontalDivider()
        PairLine("Exercise", clock(s.total))
        PairLine("Rest", clock((s.rests.sum() / 1000).toInt()))
        PairLine("Skipped breaks", s.skips.toString())
    }
    Text("Effort  /  " + if (effort == 0) "Optional" else "$effort out of 10")
    Slider(value = effort.toFloat(), onValueChange = { effort = it.toInt() }, valueRange = 0f..10f, steps = 9)
    Primary("Confirm & save") { submit(effort.takeIf { it > 0 }) }
    TextButton(onClick = discard) { Text("Discard session", color = Accent) }
}

@Composable
fun Summary(entry: Entry) {
    val s = entry.session
    Tile {
        PairLine("${s.slot.name} / ${s.variant.name}", clock(s.total))
        Note(localDate(s.start, "d MMM yyyy, HH:mm") + " – " + localDate(entry.end, "HH:mm"))
        s.moves.forEach { PairLine(it.name, clock(it.seconds)) }
        Note("${s.pauses} pauses   •   ${s.skips} skipped rests   •   Effort ${entry.effort ?: "–"}")
        entry.prompt?.let { p -> Note("${p.rings} alarm prompts" +
            if (p.ack > 0) "   •   Acknowledged " + localDate(p.ack, "HH:mm") else "") }
    }
}

@Composable
fun History(j: Journal) {
    Title("History")
    if (j.entries.isEmpty()) Note("Your first saved session will appear here.")
    if (j.overrides.isNotEmpty()) Note("Skipped afternoons  /  " +
        j.overrides.takeLast(7).joinToString { localDate(it, "d MMM") })
    var count by remember { mutableIntStateOf(7) }
    j.entries.take(count).forEach { Summary(it) }
    if (j.entries.size > count) TextButton(onClick = { count += 7 }) { Text("Show older sessions") }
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

@Composable
fun Editor(initial: Plan, access: Boolean, request: () -> Unit, save: (Plan) -> Unit) {
    var p by remember { mutableStateOf(initial) }
    val context = LocalContext.current
    Title("Edit routine")
    Note("Changes apply to future sessions in both time slots. Keep at least one priority exercise.")
    Tile {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Afternoon alarm", Modifier.weight(1f))
            Switch(checked = p.alarm, onCheckedChange = { p = p.copy(alarm = it) })
        }
        if (p.alarm) {
            TextButton(onClick = {
                TimePickerDialog(context, { _, h, m -> p = p.copy(minute = h * 60 + m) },
                    p.minute / 60, p.minute % 60, true).show()
            }) { Text("Daily at " + clock(p.minute) + " SAST  /  Change") }
            Stepper("Prep", "${p.buffer} min", { p = p.copy(buffer = maxOf(1, p.buffer - 1)) },
                { p = p.copy(buffer = minOf(30, p.buffer + 1)) })
            if (!access) {
                Note("Allow notifications and Alarms & reminders. Return here after each step. If denied, check Android app settings.")
                TextButton(onClick = request) { Text("Allow access") }
            }
        }
        Stepper("Rest", clock(p.rest), { p = p.copy(rest = maxOf(0, p.rest - 5)) },
            { p = p.copy(rest = minOf(300, p.rest + 5)) })
    }
    p.moves.forEachIndexed { index, m ->
        fun change(move: Move) { p = p.copy(moves = p.moves.toMutableList().apply { set(index, move) }) }
        Tile {
            OutlinedTextField(value = m.name, onValueChange = { change(m.copy(name = it.take(35))) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Exercise ${index + 1}") })
            Stepper("Time", clock(m.seconds), { change(m.copy(seconds = maxOf(5, m.seconds - 5))) },
                { change(m.copy(seconds = minOf(1800, m.seconds + 5))) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = m.priority, onCheckedChange = { change(m.copy(priority = it)) })
                Text("Priority", Modifier.weight(1f))
                TextButton(enabled = p.moves.size > 1, onClick = {
                    p = p.copy(moves = p.moves.filterIndexed { i, _ -> i != index })
                }) { Text("Remove", color = Accent) }
            }
        }
    }
    if (p.moves.size < 12) TextButton(onClick = { p = p.copy(moves = p.moves + Move("", 60)) }) {
        Text("Add exercise")
    }
    val valid = p.moves.all { it.name.isNotBlank() } && p.moves.any { it.priority } && (!p.alarm || access)
    if (!valid) Note("Check exercise names, priority selection and alarm access.")
    Primary("Save changes", valid) { save(p) }
}
