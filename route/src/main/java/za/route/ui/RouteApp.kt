package za.route.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import za.route.Accent
import za.route.Editor
import za.route.Guided
import za.route.History
import za.route.Lime
import za.route.MorningSync
import za.route.Note
import za.route.PairLine
import za.route.PlanView
import za.route.Primary
import za.route.Review
import za.route.Summary
import za.route.Tile
import za.route.Title
import za.route.clock
import za.route.data.OccurrenceView
import za.route.data.migration.LegacyRecovery
import za.route.data.migration.LegacyRecoveryAction
import za.route.domain.AttemptState
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceOutcome
import za.route.domain.TemplateId
import za.route.domain.VariantId
import za.route.friendlyDate
import za.route.localDate
import za.route.millisClock

private enum class Page { Today, Plan, Edit, History, Imported }

private fun label(template: TemplateId) = if (template == ExerciseSeed.morning.id) "Morning" else "Afternoon"

/** The production Compose surface. It reads only controller state and only sends typed intents. */
@Composable
internal fun RouteApp(controller: RouteController, access: Boolean, requestAccess: () -> Unit, keepScreenOn: (Boolean) -> Unit) {
    val ui by controller.state.collectAsState()
    var page by rememberSaveable { mutableStateOf(Page.Today) }
    var planSlot by rememberSaveable { mutableStateOf(ExerciseSeed.morning.id.value) }
    var variant by rememberSaveable { mutableStateOf(ExerciseSeed.standard.value) }
    var importedFact by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    val active = ui.active
    val running = active != null && active.checkpoint.attempt.state.let {
        it == AttemptState.RUNNING_WORK || it == AttemptState.RUNNING_REST
    }
    LaunchedEffect(running) { keepScreenOn(running) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ui.foreground, ui.overview?.serviceDate) {
        while (ui.foreground) {
            delay(if (running) 100 else 1000)
            now = System.currentTimeMillis()
            val day = ui.overview?.serviceDate
            if (day != null && JohannesburgDay.at(now) != day) { controller.reconcileDay(); delay(2000) }
        }
    }
    BackHandler(enabled = active != null || page != Page.Today || ui.saved != null) {
        when {
            active != null -> confirm = "end"
            ui.saved != null -> controller.dismissSaved()
            else -> page = Page.Today
        }
    }
    if (confirm == "end" && active != null) {
        val review = active.checkpoint.attempt.state == AttemptState.REVIEW_READY
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (review) "Discard session?" else "End this session?") },
            text = { Text("You'll lose this attempt. It won't count as completion, and today's routine will still be due.") },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Go back") } },
            confirmButton = { TextButton(onClick = { controller.abandon(); confirm = null; page = Page.Today }) {
                Text(if (review) "Discard" else "End early", color = Accent) } })
    }
    if (confirm == "skip") {
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text("Skip this afternoon?") },
            text = { Text("Route records an override. This won't count as completion.") },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Go back") } },
            confirmButton = { TextButton(onClick = {
                controller.skipOccurrence(ExerciseSeed.afternoon.id); confirm = null; page = Page.Today
            }) { Text("Skip today", color = Accent) } })
    }
    val overview = ui.overview
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Route", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Lime)
            Spacer(Modifier.weight(1f))
            if (active == null && ui.saved == null && page != Page.Today) {
                TextButton(onClick = { page = Page.Today }) { Text("Back to today") }
            } else Note(localDate(now, "EEE, d MMM"))
        }
        ui.notice?.let { Note(it, Modifier.testTag("notice")) }
        when {
            ui.inspection != null -> {
                Title("Saved data needs inspection")
                Note("Route stopped before changing anything. ${ui.inspection}")
                Primary("Reload") { controller.reload() }
            }
            !ui.ready || overview == null -> Note("Loading your routine…")
            ui.saved != null -> {
                val saved = ui.saved!!
                Title("Routine saved")
                saved.entry?.let { Summary(it) }
                if (saved.alreadyCommitted) Note("This session was already saved earlier. Nothing was changed.")
                Note(MorningSync.STATUS)
                Primary("Done") { controller.dismissSaved(); page = Page.Today }
            }
            active != null && active.checkpoint.attempt.state == AttemptState.REVIEW_READY ->
                Review(active.checkpoint, ui.confirmation, controller::confirm, controller::reload) { confirm = "end" }
            active != null -> {
                val stored = active
                LaunchedEffect(stored.version, ui.foreground, stored.checkpoint.interval?.id) {
                    androidx.compose.runtime.withFrameNanos { }
                    controller.onIntervalVisible(stored)
                }
                @Suppress("UNUSED_EXPRESSION") now
                Guided(stored.checkpoint, controller.remainingMillis(stored), label(stored.checkpoint.attempt.occurrenceId.templateId),
                    controller::pause, controller::resume, controller::skipRest, controller::extend) { confirm = "end" }
            }
            page == Page.Edit -> {
                val config = overview.native
                if (config == null) Note("Editing is unavailable until Route finishes preparing its saved data.")
                else Editor(config.draft(), access, preparedToday(overview.occurrences, overview.routine), requestAccess) { draft, done ->
                    controller.saveConfiguration(draft) { result ->
                        result.onSuccess { page = Page.Today; controller.noticeSaved(it) }
                        done(result.exceptionOrNull()?.message)
                    }
                }
            }
            page == Page.History -> History(ui.history)
            page == Page.Imported -> ImportedScreen(overview.importedSessions.firstOrNull { it.session?.id == importedFact },
                controller) { page = Page.Today }
            page == Page.Plan -> {
                val template = TemplateId(planSlot)
                val view = overview.occurrences.firstOrNull { it.id.templateId == template }
                val snapshot = view?.snapshot?.takeIf { it.outcome == OccurrenceOutcome.OPEN }
                val routine = snapshot?.routine ?: overview.routine
                PlanView(label(template), routine.variants, VariantId(variant), { variant = it.value },
                    snapshot != null && snapshot.routine.variants != overview.routine.variants) {
                    controller.start(template, VariantId(variant)); page = Page.Today
                }
                if (template == ExerciseSeed.afternoon.id) TextButton(onClick = { confirm = "skip" }) { Text("Skip this afternoon") }
            }
            else -> Today(overview, controller, access, onPlan = { slot ->
                variant = ExerciseSeed.standard.value; planSlot = slot.value; page = Page.Plan
            }, onEdit = { page = Page.Edit }, onHistory = { page = Page.History; controller.refreshHistory() },
                onInspect = { importedFact = it; page = Page.Imported })
        }
    }
}

private fun preparedToday(occurrences: List<OccurrenceView>, current: za.route.domain.RoutineDefinition) =
    occurrences.any { it.snapshot?.outcome == OccurrenceOutcome.OPEN && it.snapshot.routine.variants != current.variants }

@Composable
private fun Today(
    overview: za.route.data.SessionOverview, controller: RouteController, access: Boolean,
    onPlan: (TemplateId) -> Unit, onEdit: () -> Unit, onHistory: () -> Unit, onInspect: (String) -> Unit,
) {
    val seeds = listOf(ExerciseSeed.morning, ExerciseSeed.afternoon)
    val views = seeds.associate { seed -> seed.id to overview.occurrences.firstOrNull { it.id.templateId == seed.id } }
    val completed = views.values.count { it?.history?.outcome == OccurrenceOutcome.COMPLETED }
    Title("Today")
    Note("$completed of 2 sessions complete")
    seeds.forEach { seed ->
        val view = views[seed.id]
        val outcome = view?.history?.outcome
        val settled = outcome != null && outcome != OccurrenceOutcome.OPEN
        val conflict = view?.history?.conflict
        val imported = settled && view?.snapshot?.outcome.let { it == null || it == OccurrenceOutcome.OPEN }
        val text = when {
            conflict != null -> "Records disagree  /  needs inspection"
            outcome == OccurrenceOutcome.COMPLETED -> "Completed" + if (imported) "  /  imported from an earlier version" else ""
            outcome == OccurrenceOutcome.OVERRIDDEN -> "Skipped today  /  not counted as exercise" + if (imported) "  /  imported" else ""
            outcome == OccurrenceOutcome.MISSED -> "Missed"
            seed.id == ExerciseSeed.morning.id -> "Before DSA & SQL  /  No alarm"
            !overview.schedule.afternoonEnabled -> "Start any time  /  Alarm off"
            else -> "Alarm paused  /  Start any time  /  Set for " + clock(overview.schedule.afternoonMinute) + " SAST"
        }
        Tile(Modifier.clickable(enabled = !settled && conflict == null) { onPlan(seed.id) }.testTag("tile-${seed.id.value}")) {
            Text("${label(seed.id)} routine", fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Note(text)
            if (!settled && conflict == null) Text("View plan   →", color = Lime)
        }
    }
    overview.importedSessions.filter {
        it.action == LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW || it.action == LegacyRecoveryAction.RESTART_FROM_BEGINNING
    }.forEach { recovery ->
        val session = recovery.session ?: return@forEach
        Tile(Modifier.testTag("imported-${session.id}")) {
            Text("Earlier unfinished session", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Note("${label(TemplateId(session.templateId.orEmpty()))} · recorded by an earlier version of Route · not confirmed")
            TextButton(onClick = { onInspect(session.id) }) { Text("Inspect") }
        }
    }
    if (overview.schedule.afternoonEnabled) {
        Note("Afternoon alarm delivery is paused in this version. Your schedule is saved. Reminders return with the alarm update. Open Route to start the afternoon routine." +
            if (!access) " Notification or alarm access is also not granted." else "",
            Modifier.testTag("alarm-status"))
    }
    Row {
        TextButton(onClick = onEdit) { Text("Edit routine & alarm") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onHistory) { Text("History") }
    }
    Note(MorningSync.STATUS)
}

@Composable
private fun ImportedScreen(recovery: LegacyRecovery?, controller: RouteController, done: () -> Unit) {
    Title("Earlier session")
    if (recovery?.session == null) { Note("This record is no longer available."); Primary("Back") { done() }; return }
    val session = recovery.session
    Note("Recorded by an earlier version of Route on ${friendlyDate(session.serviceDate.orEmpty())}. " +
        "It has no measured guided evidence, so it can't be confirmed as a completed session.")
    recovery.definition?.let { definition ->
        Tile {
            PairLine("Variant", definition.variant.name)
            definition.selectedMoves.forEach { PairLine(it.name, clock(it.seconds)) }
        }
    }
    Note("Starting a fresh attempt begins a new countdown and counts from zero. The earlier record stays as evidence.")
    Primary("Start a fresh attempt", recovery.canRestart) { controller.restartImported(recovery); done() }
    TextButton(onClick = done) { Text("Back to today") }
}
