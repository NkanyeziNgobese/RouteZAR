package za.route.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import za.route.data.ConfirmationResult
import za.route.data.ConfirmedCompletion
import za.route.data.SessionControls
import za.route.data.SessionRejection
import za.route.data.SessionStore
import za.route.data.StaleCheckpoint
import za.route.data.StoredCheckpoint
import za.route.data.controls
import za.route.domain.Attempt
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.Completion
import za.route.domain.CompletionId
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.TemplateId
import za.route.domain.VariantId
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.GuidedExerciseEngine
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.TimerReading
import za.route.domain.timer.TimerTarget

class RouteSessionCoordinatorTest {
    @Test fun captureAndEnqueuePrecedeSuspendedWorkAndRecoveryPrecedesTicks() = runBlocking<Unit> {
        val scope = CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
        try {
            val store = RecordingStore()
            val coordinator = RouteSessionCoordinator(store, { reading(store.time) }, scope)
            val restored = store.state.controls
            store.time = 100
            val first = coordinator.dispatch(SessionCommand.Control(restored, TimerInput.Tick))
            store.entered.await()
            store.time = 200
            val second = coordinator.dispatch(SessionCommand.Interrupt(attempt.id))
            store.time = 900
            store.gate.complete(Unit)
            assertEquals(SessionRejection.STALE_COMMAND, (first.result.await() as SessionOutcome.Rejected).reason)
            second.result.await() as SessionOutcome.Updated
            assertEquals(listOf("recover:100", "control:100", "depart:200"), store.events)
            assertEquals(0L, store.state.checkpoint.interval?.accountedMillis)
            assertFalse(checkNotNull(store.state.checkpoint.interval).presented)
        } finally {
            scope.cancel()
        }
    }

    @Test fun confirmationIsRequestedWhileQueuedAndPendingUntilTheStoreReturns() = runBlocking<Unit> {
        val scope = CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
        try {
            val store = RecordingStore()
            store.state = StoredCheckpoint(7, store.state.checkpoint.copy(
                attempt = attempt.copy(state = AttemptState.REVIEW_READY), interval = null,
            ))
            val coordinator = RouteSessionCoordinator(store, { reading(store.time) }, scope)
            val request = coordinator.dispatch(SessionCommand.Confirm(store.state.controls, effort = 5))
            store.entered.await()
            val status = checkNotNull(request.confirmation)
            assertEquals(ConfirmationStatus.Requested, status.value)
            store.gate.complete(Unit)
            store.confirming.await()
            assertEquals(ConfirmationStatus.TransactionPending, status.value)
            assertFalse(request.result.isCompleted)
            store.commit.complete(Unit)
            val saved = request.result.await() as SessionOutcome.Saved
            assertEquals(ConfirmationStatus.Committed(saved.confirmation), status.value)
            assertFalse(saved.confirmation.alreadyCommitted)
            val replay = coordinator.dispatch(SessionCommand.Confirm(store.state.controls.copy(storageVersion = 0)))
                .result.await() as SessionOutcome.Saved
            assertEquals(saved.confirmation.saved, replay.confirmation.saved)
            assertTrue(replay.confirmation.alreadyCommitted)
            assertEquals(1, store.events.count { it == "commit" })
        } finally {
            scope.cancel()
        }
    }

    private class RecordingStore : SessionStore {
        var time = 0L
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val confirming = CompletableDeferred<Unit>()
        val commit = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        private val engine = GuidedExerciseEngine { reading(0) }
        var state = StoredCheckpoint(0, engine.start(attempt))
        private var completion: ConfirmedCompletion? = null

        override suspend fun reconcileExpired(observedAt: Long): List<za.route.data.OccurrenceView> {
            entered.complete(Unit)
            gate.await()
            return emptyList()
        }

        override suspend fun activeCheckpoint() = state
        override suspend fun checkpoint(id: AttemptId) = state

        override suspend fun recover(controls: SessionControls, reading: TimerReading): StoredCheckpoint {
            events += "recover:${reading.monotonic?.millis}"
            if (state.checkpoint.attempt.state != AttemptState.REVIEW_READY) {
                state = StoredCheckpoint(state.version + 1,
                    engine.dispatch(state.checkpoint, controls.target, GuidedAction.Recover, reading).checkpoint)
            }
            return state
        }

        override suspend fun advance(expectedVersion: Long, target: TimerTarget, action: GuidedAction, reading: TimerReading): StoredCheckpoint {
            events += "control:${reading.monotonic?.millis}"
            if (state.version != expectedVersion) throw StaleCheckpoint()
            error("Expected stale control")
        }

        override suspend fun interrupt(attemptId: AttemptId, reading: TimerReading): StoredCheckpoint {
            events += "depart:${reading.monotonic?.millis}"
            return state
        }

        override suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?): ConfirmationResult {
            confirming.complete(Unit)
            commit.await()
            val saved = ConfirmedCompletion(Completion(CompletionId("saved"), attempt.occurrenceId, attempt.id),
                requestedAt, requestedAt, effort)
            completion = saved
            events += "commit"
            return ConfirmationResult(saved, alreadyCommitted = false)
        }

        override suspend fun committedCompletion(attemptId: AttemptId) = completion
        override suspend fun overview(): Nothing = error("Unexpected overview")
        override suspend fun materializeToday(template: TemplateId, reading: TimerReading): Nothing = error("Unexpected materialization")
        override suspend fun startSession(id: OccurrenceId, variant: VariantId, reading: TimerReading, importedSessionId: String?): Nothing =
            error("Unexpected start")
        override suspend fun openReview(controls: SessionControls, reading: TimerReading): Nothing = error("Unexpected review")
        override suspend fun overrideToday(id: OccurrenceId, reading: TimerReading): Nothing = error("Unexpected override")
    }

    private companion object {
        const val DAYTIME = 1901448000000L
        val attempt = Attempt(AttemptId("attempt"), OccurrenceId(ExerciseSeed.morning.id, JohannesburgDay.at(DAYTIME)),
            ExerciseSeed.routine.variants.first(), AttemptState.RUNNING_WORK)
        fun reading(millis: Long) = TimerReading(DAYTIME + millis, MonotonicReading("test", millis))
    }
}
