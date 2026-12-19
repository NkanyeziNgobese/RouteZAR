package za.route.ui

import android.content.Context
import android.database.sqlite.SQLiteDiskIOException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import za.route.Journal
import za.route.Move
import za.route.Plan
import za.route.Session
import za.route.Slot
import za.route.Variant
import za.route.data.RouteDatabase
import za.route.data.RouteRepository
import za.route.data.SessionStore
import za.route.data.controls
import za.route.data.Provenance
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyInventory
import za.route.data.migration.LegacyRecoveryAction
import za.route.domain.AttemptState
import za.route.domain.ExerciseSeed
import za.route.domain.OccurrenceOutcome
import za.route.domain.timer.GuidedClock
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.TimerReading
import za.route.session.RouteSessionCoordinator
import za.route.session.SessionCommand
import za.route.session.SessionOutcome

/** Journeys through the production controller, coordinator and Room with a controllable clock. */
@RunWith(AndroidJUnit4::class)
class RouteControllerJourneyTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "journey-${UUID.randomUUID()}.db"
    private val clock = FakeClock()
    private val scopes = mutableListOf<CoroutineScope>()
    private lateinit var db: RouteDatabase
    private lateinit var repository: RouteRepository
    private lateinit var coordinator: RouteSessionCoordinator
    private lateinit var controller: RouteController
    private val flaky = FlakyStore()

    private class FakeClock : GuidedClock {
        @Volatile var wall = START
        @Volatile var mono = 1_000L
        fun advance(millis: Long) { wall += millis; mono += millis }
        override fun read() = TimerReading(wall, MonotonicReading("fake", mono))
    }

    private class FlakyStore : SessionStore {
        lateinit var delegate: SessionStore
        val confirmFailures = AtomicInteger()
        override suspend fun reconcileExpired(observedAt: Long) = delegate.reconcileExpired(observedAt)
        override suspend fun overview() = delegate.overview()
        override suspend fun materializeToday(template: za.route.domain.TemplateId, reading: TimerReading) = delegate.materializeToday(template, reading)
        override suspend fun activeCheckpoint() = delegate.activeCheckpoint()
        override suspend fun checkpoint(id: za.route.domain.AttemptId) = delegate.checkpoint(id)
        override suspend fun startSession(id: za.route.domain.OccurrenceId, variant: za.route.domain.VariantId, reading: TimerReading, importedSessionId: String?) =
            delegate.startSession(id, variant, reading, importedSessionId)
        override suspend fun advance(expectedVersion: Long, target: za.route.domain.timer.TimerTarget, action: za.route.domain.timer.GuidedAction, reading: TimerReading) =
            delegate.advance(expectedVersion, target, action, reading)
        override suspend fun recover(controls: za.route.data.SessionControls, reading: TimerReading) = delegate.recover(controls, reading)
        override suspend fun interrupt(attemptId: za.route.domain.AttemptId, reading: TimerReading) = delegate.interrupt(attemptId, reading)
        override suspend fun openReview(controls: za.route.data.SessionControls, reading: TimerReading) = delegate.openReview(controls, reading)
        override suspend fun committedCompletion(attemptId: za.route.domain.AttemptId) = delegate.committedCompletion(attemptId)
        override suspend fun confirmReview(controls: za.route.data.SessionControls, requestedAt: Long, effort: Int?) =
            if (confirmFailures.getAndDecrement() > 0) throw SQLiteDiskIOException("injected") else delegate.confirmReview(controls, requestedAt, effort)
        override suspend fun overrideToday(id: za.route.domain.OccurrenceId, reading: TimerReading) = delegate.overrideToday(id, reading)
    }

    @After fun tearDown() {
        scopes.forEach { it.cancel() }
        if (this::db.isInitialized) db.close()
        context.deleteDatabase(file)
    }

    private fun build(legacy: LegacyInventory = LegacyInventory(emptyMap<String, Any>())) = runBlocking {
        db = Room.databaseBuilder(context, RouteDatabase::class.java, file).build()
        repository = RouteRepository(db) { clock.wall }
        LegacyImporter(db).replay(legacy)
        repository.commitOwnership(legacy)
        flaky.delegate = repository
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        coordinator = RouteSessionCoordinator(flaky, clock, scope)
        val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scopes += it }
        controller = RouteController(repository, coordinator, ui, clock)
        onMain { controller.onForeground() }
        until { it.ready }
    }

    private suspend fun <T> onMain(block: () -> T): T = withContext(Dispatchers.Main.immediate) { block() }

    private suspend fun until(timeout: Long = 15_000, condition: (RouteUiState) -> Boolean): RouteUiState = withTimeout(timeout) {
        while (!condition(controller.state.value)) delay(10)
        controller.state.value
    }

    private val RouteUiState.attemptState get() = active?.checkpoint?.attempt?.state

    /** Present each interval as a visible surface would, then let fake time elapse and settle it. */
    private suspend fun driveToReview() {
        repeat(80) {
            val s = until { it.active != null }.active!!
            val c = s.checkpoint
            when {
                c.attempt.state == AttemptState.REVIEW_READY -> return
                c.suspension != null -> { onMain { controller.resume() }; until { it.active?.version != s.version } }
                c.interval?.presented == false -> { onMain { controller.onIntervalVisible(s) }; until { it.active?.version != s.version } }
                else -> {
                    clock.advance(controller.remainingMillis(s) + 1)
                    onMain { controller.tick() }
                    until { it.active?.version != s.version }
                }
            }
        }
        error("Never reached Review")
    }

    private suspend fun startAndComplete(template: za.route.domain.TemplateId, variant: za.route.domain.VariantId, effort: Int? = null) {
        onMain { controller.start(template, variant) }
        until { it.active != null }
        driveToReview()
        onMain { controller.confirm(effort) }
        until { it.saved != null }
        onMain { controller.dismissSaved() }
    }

    private fun count(table: String) = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test fun everyApprovedVariantCompletesAndRecordsItsOwnEvidence() = runBlocking<Unit> {
        build()
        val variants = listOf(ExerciseSeed.standard to (285 to "Standard"), ExerciseSeed.short to (143 to "Short"), ExerciseSeed.priority to (120 to "Priority"))
        variants.forEachIndexed { day, (variant, expected) ->
            clock.advance(if (day == 0) 0 else DAY)
            onMain { controller.onForeground() }
            until { it.ready }
            startAndComplete(ExerciseSeed.morning.id, variant, effort = day + 4)
            val history = withContext(Dispatchers.IO) { repository.history() }
            val entry = history.first()
            assertEquals(expected.second, entry.variantName)
            assertEquals(OccurrenceOutcome.COMPLETED, entry.outcome)
            assertEquals(Provenance.NATIVE, entry.provenance)
            assertEquals(expected.first, entry.plannedSeconds)
            assertEquals(expected.first * 1000L, entry.exerciseMillis)
            assertEquals(day + 4, entry.effort)
        }
        assertEquals(3, count("completions"))
    }

    @Test fun morningAndAfternoonOutcomesAreIndependent() = runBlocking<Unit> {
        build()
        startAndComplete(ExerciseSeed.morning.id, ExerciseSeed.priority)
        onMain { controller.skipOccurrence(ExerciseSeed.afternoon.id) }
        val ui = until { state -> state.overview?.occurrences?.any { it.id.templateId == ExerciseSeed.afternoon.id && it.history.outcome == OccurrenceOutcome.OVERRIDDEN } == true }
        val outcomes = ui.overview!!.occurrences.associate { it.id.templateId to it.history.outcome }
        assertEquals(OccurrenceOutcome.COMPLETED, outcomes[ExerciseSeed.morning.id])
        assertEquals(OccurrenceOutcome.OVERRIDDEN, outcomes[ExerciseSeed.afternoon.id])
        assertEquals(1, count("completions"))
        // An override grants zero exercise credit: no attempt exists for the afternoon obligation.
        assertEquals(0, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM attempts WHERE templateId = '${ExerciseSeed.afternoon.id.value}'").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun leavingTheForegroundFreezesCreditAndRecoveryNeedsResumeThenPresentation() = runBlocking<Unit> {
        build()
        onMain { controller.start(ExerciseSeed.morning.id, ExerciseSeed.standard) }
        var s = until { it.active != null }.active!!
        // The countdown becomes a visible interval and then elapses.
        onMain { controller.onIntervalVisible(s) }
        s = until { it.active?.checkpoint?.interval?.presented == true }.active!!
        clock.advance(3_000)
        onMain { controller.tick() }
        s = until { it.active?.checkpoint?.interval?.kind == IntervalKind.EXERCISE }.active!!
        assertFalse(s.checkpoint.interval!!.presented)
        assertEquals(0L, s.checkpoint.interval!!.accountedMillis)
        onMain { controller.onIntervalVisible(s) }
        s = until { it.active?.checkpoint?.interval?.presented == true }.active!!
        clock.advance(1_000)
        onMain { controller.tick() }
        s = until { it.active?.checkpoint?.interval?.accountedMillis == 1_000L }.active!!

        // Departure freezes the attempt. Time away earns nothing.
        onMain { controller.onBackground() }
        s = until { it.attemptState == AttemptState.INTERRUPTED }.active!!
        clock.advance(120_000)
        onMain { controller.onForeground() }
        s = until { it.foreground && it.attemptState == AttemptState.INTERRUPTED }.active!!
        assertEquals(1_000L, s.checkpoint.interval!!.accountedMillis)
        // Resume alone starts no credit, and a visible Present is still required.
        onMain { controller.resume() }
        s = until { it.attemptState == AttemptState.RUNNING_WORK }.active!!
        assertFalse(s.checkpoint.interval!!.presented)
        clock.advance(10_000)
        onMain { controller.tick() }
        delay(300)
        assertEquals(1_000L, controller.state.value.active!!.checkpoint.interval!!.accountedMillis)
        onMain { controller.onIntervalVisible(controller.state.value.active!!) }
        s = until { it.active?.checkpoint?.interval?.presented == true }.active!!
        clock.advance(500)
        onMain { controller.tick() }
        s = until { it.active?.checkpoint?.interval?.accountedMillis == 1_500L }.active!!
        // The next interval cannot inherit credit from the preceding one.
        clock.advance(controller.remainingMillis(s))
        onMain { controller.tick() }
        s = until { it.active?.checkpoint?.interval?.kind == IntervalKind.REST }.active!!
        assertEquals(0L, s.checkpoint.interval!!.accountedMillis)
        assertFalse(s.checkpoint.interval!!.presented)
        clock.advance(8_000)
        onMain { controller.tick() }
        delay(300)
        assertEquals(0L, controller.state.value.active!!.checkpoint.interval!!.accountedMillis)
    }

    @Test fun aStaleControlIsRejectedVisiblyAndAPauseCannotAppearSuccessful() = runBlocking<Unit> {
        build()
        onMain { controller.start(ExerciseSeed.morning.id, ExerciseSeed.standard) }
        var s = until { it.active != null }.active!!
        onMain { controller.onIntervalVisible(s) }
        s = until { it.active?.checkpoint?.interval?.presented == true }.active!!
        // A competing tick advances storage behind the controller's back, so its controls are stale.
        val staleVersion = s.version
        clock.advance(200)
        val raced = coordinator.dispatch(SessionCommand.Control(s.controls, za.route.session.TimerInput.Tick)).result.await()
        assertTrue(raced is SessionOutcome.Updated)
        onMain { controller.pause() }
        val ui = until { it.notice != null }
        assertTrue(ui.notice!!, ui.notice!!.contains("Pause did not apply"))
        // The display still says the timer is running, because the durable state is running.
        val latest = until { (it.active?.version ?: 0) > staleVersion }.active!!
        assertEquals(AttemptState.RUNNING_WORK.takeIf { latest.checkpoint.interval?.kind == IntervalKind.EXERCISE } ?: AttemptState.RUNNING_WORK, latest.checkpoint.attempt.state)
        assertNull(latest.checkpoint.suspension)
        // A fresh pause uses the latest controls and succeeds.
        onMain { controller.pause() }
        until { it.attemptState == AttemptState.PAUSED }
    }

    @Test fun confirmationFailureIsRecoverableAndReplayAndConcurrentConfirmationsAreIdempotent() = runBlocking<Unit> {
        build()
        onMain { controller.start(ExerciseSeed.morning.id, ExerciseSeed.priority) }
        until { it.active != null }
        driveToReview()
        flaky.confirmFailures.set(1)
        onMain { controller.confirm(8) }
        val failed = until { it.confirmation is ConfirmationUi.Failed }
        assertEquals(AttemptState.REVIEW_READY, failed.attemptState)
        assertNull(failed.saved)
        assertEquals(0, count("completions"))
        // Retry commits exactly one completion and shows Saved only afterwards.
        onMain { controller.confirm(8) }
        val saved = until { it.saved != null }.saved!!
        assertFalse(saved.alreadyCommitted)
        assertEquals(1, count("completions"))
        // Replaying the original review controls resolves to the same committed completion.
        val replay = coordinator.dispatch(SessionCommand.Confirm(failed.active!!.controls, 8)).result.await() as SessionOutcome.Saved
        assertTrue(replay.confirmation.alreadyCommitted)
        assertEquals(saved.completion.completion.id, replay.confirmation.saved.completion.id)
        assertEquals(8, replay.confirmation.saved.effort)
        onMain { controller.dismissSaved() }

        // Two simultaneous confirmations of one review produce one completion.
        clock.advance(DAY)
        onMain { controller.onForeground() }
        until { it.ready }
        onMain { controller.start(ExerciseSeed.morning.id, ExerciseSeed.priority) }
        until { it.active != null }
        driveToReview()
        val review = controller.state.value.active!!
        val first = coordinator.dispatch(SessionCommand.Confirm(review.controls, null))
        val second = coordinator.dispatch(SessionCommand.Confirm(review.controls, null))
        val a = first.result.await() as SessionOutcome.Saved
        val b = second.result.await() as SessionOutcome.Saved
        assertEquals(a.confirmation.saved.completion.id, b.confirmation.saved.completion.id)
        assertEquals(1, listOf(a, b).count { !it.confirmation.alreadyCommitted })
        assertEquals(2, count("completions"))
    }

    @Test fun anImportedUnsubmittedReviewIsNotConfirmableAndRestartBeginsAFreshNativeAttempt() = runBlocking<Unit> {
        val plan = Plan(moves = listOf(Move("Old squat", 30, true), Move("Old plank", 20)), rest = 5)
        val session = Session(Slot.Morning, Variant.Standard, START, plan.moves, plan.rest, index = plan.moves.size)
        build(LegacyInventory(mapOf(
            "journal" to Json.encodeToString(Journal(DAY_KEY, plan = plan)),
            "session" to Json.encodeToString(session),
        )))
        val recovery = controller.state.value.overview!!.importedSessions.single()
        assertEquals(LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW, recovery.action)
        assertTrue(recovery.canRestart)
        assertNull(controller.state.value.active)
        // Nothing can confirm it: there is no native review to target.
        onMain { controller.confirm(5) }
        delay(200)
        assertEquals(0, count("completions"))
        val facts = count("legacy_facts")

        onMain { controller.restartImported(recovery) }
        val fresh = until { it.active != null }.active!!
        assertEquals(AttemptState.RUNNING_WORK, fresh.checkpoint.attempt.state)
        assertEquals(IntervalKind.COUNTDOWN, fresh.checkpoint.interval!!.kind)
        assertEquals(0L, fresh.checkpoint.interval!!.accountedMillis)
        assertTrue(fresh.checkpoint.results.isEmpty())
        driveToReview()
        onMain { controller.confirm(null) }
        until { it.saved != null }
        val entry = withContext(Dispatchers.IO) { repository.history() }.first { it.outcome == OccurrenceOutcome.COMPLETED }
        assertEquals(Provenance.NATIVE, entry.provenance)
        assertEquals(50_000L, entry.exerciseMillis) // full guided completion, not the imported 50 seconds of target
        assertEquals(facts, count("legacy_facts")) // the original evidence is preserved
        assertNotNull(withContext(Dispatchers.IO) { repository.occurrence(fresh.checkpoint.attempt.occurrenceId) })
    }

    @Test fun abandonedSessionsAreRecordedAsEvidenceAndAFreshAttemptIsAllowed() = runBlocking<Unit> {
        build()
        onMain { controller.start(ExerciseSeed.afternoon.id, ExerciseSeed.short) }
        until { it.active != null }
        onMain { controller.abandon() }
        until { it.active == null && it.overview?.active == null }
        val entry = withContext(Dispatchers.IO) { repository.history() }.single()
        assertEquals(1, entry.abandonedAttempts)
        assertNull(entry.outcome)
        startAndComplete(ExerciseSeed.afternoon.id, ExerciseSeed.short)
        assertEquals(OccurrenceOutcome.COMPLETED, withContext(Dispatchers.IO) { repository.history() }.single().outcome)
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
        const val DAY_KEY = "2026-12-16"
        const val START = 1_797_408_000_000L + 60_000 // 2026-12-16 10:01 SAST
    }
}
