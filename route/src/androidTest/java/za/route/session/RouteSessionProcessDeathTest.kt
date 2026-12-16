package za.route.session

import android.os.Process
import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import za.route.data.ConfirmationResult
import za.route.data.RouteDatabase
import za.route.data.RouteRepository
import za.route.data.SessionControls
import za.route.data.SessionStore
import za.route.data.StoredCheckpoint
import za.route.data.controls
import za.route.domain.AttemptState
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.RoutineDefinition
import za.route.domain.VariantDefinition
import za.route.domain.VariantVersionId
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.TimerReading

/** Driven in separate instrumentation invocations by the process-death verification script. */
@RunWith(AndroidJUnit4::class)
class RouteSessionProcessDeathTest {
    @Test fun verifyAcrossForcedProcessStop() = runBlocking<Unit> {
        val registry = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("routeProcessPhase")
        assumeTrue("Requires an external ADB process-stop harness", phase != null)
        require(phase in setOf("seed", "verify"))
        val fixture = requireNotNull(args.getString("routeProcessFixture"))
        require(fixture.matches(Regex("[a-zA-Z0-9-]+")))
        val cut = requireNotNull(args.getString("routeProcessCut"))
        require(cut == "before" || cut == "after")
        val context = registry.targetContext
        val file = "route-process-$fixture.db"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val db = Room.databaseBuilder(context, RouteDatabase::class.java, file).build()
        try {
            if (phase == "seed") {
                withTimeout(60_000) { seed(db, scope, fixture, cut) }
            } else {
                verify(db, scope, fixture, cut)
            }
        } finally {
            scope.cancel()
            db.close()
            if (phase == "verify") context.deleteDatabase(file)
        }
    }

    private suspend fun seed(db: RouteDatabase, scope: CoroutineScope, fixture: String, cut: String) {
        var now = START
        val repo = RouteRepository(db) { now }
        val definition = VariantDefinition(ExerciseSeed.standard, VariantVersionId("process-test"), "Test",
            ExerciseSeed.routine.variants.first().targets.take(1).map { it.copy(seconds = 1) }, 0)
        val routine = RoutineDefinition(ExerciseSeed.routine.id, ExerciseSeed.habit.id, "Test", listOf(definition))
        repo.materialize(ExerciseSeed.habit, ExerciseSeed.morning, routine, now)
        val wrapper = object : SessionStore by repo {
            override suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?): ConfirmationResult {
                if (cut == "before") {
                    db.withTransaction {
                        repo.confirmReview(controls, requestedAt, effort)
                        waitForKill(fixture, cut)
                    }
                }
                repo.confirmReview(controls, requestedAt, effort)
                waitForKill(fixture, cut)
            }
        }
        val coordinator = RouteSessionCoordinator(wrapper, { TimerReading(now, MonotonicReading("seed", now - START)) }, scope)
        var state = stateOf(coordinator.dispatch(SessionCommand.Start(OCCURRENCE, definition.id)).result.await())
        repeat(2) {
            state = stateOf(coordinator.dispatch(SessionCommand.Control(state.controls, TimerInput.Present)).result.await())
            now += checkNotNull(state.checkpoint.interval).remainingMillis
            state = stateOf(coordinator.dispatch(SessionCommand.Control(state.controls, TimerInput.Tick)).result.await())
        }
        assertEquals(AttemptState.REVIEW_READY, state.checkpoint.attempt.state)
        coordinator.dispatch(SessionCommand.Confirm(state.controls, 8)).result.await()
        error("The host should stop this process before confirmation is acknowledged")
    }

    private suspend fun verify(db: RouteDatabase, scope: CoroutineScope, fixture: String, cut: String) {
        val now = START + 120_000
        val repo = RouteRepository(db) { now }
        val coordinator = RouteSessionCoordinator(repo, { TimerReading(now, MonotonicReading("verify", 0)) }, scope)
        val attempt = repo.attempts(OCCURRENCE).single()
        val id = attempt.checkpoint.attempt.id
        val restored = coordinator.dispatch(SessionCommand.RestoreAttempt(id)).result.await()
        if (cut == "before") {
            val review = (restored as SessionOutcome.ReviewReady).review
            assertEquals(AttemptState.REVIEW_READY, attempt.checkpoint.attempt.state)
            assertEquals(listOf(3_000L, 1_000L), review.checkpoint.results.map { it.interval.accountedMillis })
            assertEquals(OccurrenceOutcome.OPEN, repo.occurrence(OCCURRENCE)?.outcome)
            assertNull(repo.committedCompletion(id))
            val submitted = coordinator.dispatch(SessionCommand.Confirm(review.controls, 5)).result.await() as SessionOutcome.Saved
            assertFalse(submitted.confirmation.alreadyCommitted)
            assertEquals(5, submitted.confirmation.saved.effort)
        } else {
            val saved = restored as SessionOutcome.Saved
            assertEquals(AttemptState.SUBMITTED, attempt.checkpoint.attempt.state)
            assertTrue(saved.confirmation.alreadyCommitted)
            assertEquals(8, saved.confirmation.saved.effort)
            val repeat = coordinator.dispatch(SessionCommand.Confirm(attempt.controls.copy(storageVersion = 0), 5))
                .result.await() as SessionOutcome.Saved
            assertEquals(saved, repeat)
        }
        assertEquals(OccurrenceOutcome.COMPLETED, repo.occurrence(OCCURRENCE)?.outcome)
        assertEquals(1, db.withTransaction {
            db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM completions").use { it.moveToFirst(); it.getInt(0) }
        })
        Log.i(TAG, "VERIFIED fixture=$fixture cut=$cut pid=${Process.myPid()}")
    }

    private suspend fun waitForKill(fixture: String, cut: String): Nothing {
        Log.i(TAG, "STOP fixture=$fixture cut=$cut pid=${Process.myPid()}")
        awaitCancellation()
    }

    private fun stateOf(outcome: SessionOutcome): StoredCheckpoint = when (outcome) {
        is SessionOutcome.Updated -> outcome.state
        is SessionOutcome.ReviewReady -> outcome.review
        else -> error("Unexpected coordinator state $outcome")
    }

    private companion object {
        const val TAG = "RouteProcessProbe"
        const val START = 1901448000000L
        val OCCURRENCE = OccurrenceId(ExerciseSeed.morning.id, JohannesburgDay.at(START))
    }
}
