package za.route.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import za.route.domain.Attempt
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.VariantDefinition
import za.route.domain.timer.ExerciseExtension
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.GuidedCheckpoint
import za.route.domain.timer.GuidedExerciseEngine
import za.route.domain.timer.IntervalId
import za.route.domain.timer.IntervalOutcome
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.TimerReading

class CheckpointValidationTest {
    @Test fun invalidIdentityTargetAndDurationsFailClosed() {
        val session = Session()
        session.finish()
        session.send(GuidedAction.Present)
        session.send(GuidedAction.Tick, 500)
        val state = session.checkpoint
        val work = checkNotNull(state.interval)
        validateCheckpoint(state)
        rejects(state.copy(interval = work.copy(id = IntervalId(AttemptId("someone-else"), 1))))
        rejects(state.copy(interval = work.copy(plannedMillis = 1)))
        rejects(state.copy(interval = work.copy(accountedMillis = work.targetMillis)))
        rejects(state.copy(interval = work.copy(extensions = listOf(ExerciseExtension(Long.MAX_VALUE, wall)))))
        rejects(state.copy(interval = work.copy(firstPresentedAtWallMillis = null)))
        rejects(state.copy(lastReading = state.lastReading.copy(monotonic = null)))
        rejects(state.copy(attempt = state.attempt.copy(state = AttemptState.REVIEW_READY)))
    }

    @Test fun missingOrFabricatedResultsCannotReachReview() {
        val session = Session(restSeconds = 0)
        repeat(3) { session.finish() }
        val state = session.checkpoint
        assertEquals(AttemptState.REVIEW_READY, state.attempt.state)
        validateCheckpoint(state)
        rejects(state.copy(results = state.results.drop(1)))
        rejects(state.copy(results = state.results.reversed()))
        rejects(state.copy(results = state.results.map {
            if (it.outcome == IntervalOutcome.ZERO_DURATION) it.copy(outcome = IntervalOutcome.SKIPPED) else it
        }))
    }

    @Test fun lifecycleOriginCanPrecedeStructuralRestAndPendingExercise() {
        val session = Session(restSeconds = 0)
        session.finish()
        session.send(GuidedAction.Present)
        session.send(GuidedAction.Interrupt, 60_000)
        val state = session.checkpoint
        validateCheckpoint(state)
        assertEquals(1L, state.suspension?.intervalId?.ordinal)
        assertEquals(3L, state.interval?.id?.ordinal)
        val origin = checkNotNull(state.suspension)
        rejects(state.copy(suspension = origin.copy(intervalId = origin.intervalId.copy(ordinal = 0))))
        rejects(state.copy(suspension = origin.copy(accountedPauseMillis = 0)))
        session.send(GuidedAction.Recover, 100_000)
        validateCheckpoint(session.checkpoint)
        session.send(GuidedAction.Resume)
        validateCheckpoint(session.checkpoint)
    }

    @Test fun wallClockCorrectionsAndExpiryPreserveAccountedPrefix() {
        val session = Session()
        session.finish()
        session.send(GuidedAction.Present)
        session.send(GuidedAction.Tick, 500, wallDelta = -5_000)
        session.send(GuidedAction.Pause)
        session.send(GuidedAction.Tick, 1_000)
        session.send(GuidedAction.Recover, 0, wallDelta = 86_400_000)
        val state = session.checkpoint
        validateCheckpoint(state)
        assertEquals(AttemptState.EXPIRED, state.attempt.state)
        assertEquals(500L, state.interval?.accountedMillis)
        assertEquals(1_000L, state.suspensionResults.single().suspension.accountedPauseMillis)
        rejects(state.copy(suspensionResults = state.suspensionResults.map { it.copy(fullPauseDurationKnown = true) }))
    }

    private fun rejects(value: GuidedCheckpoint) {
        assertThrows(InvalidRouteEvidence::class.java) { validateCheckpoint(value) }
    }

    private class Session(restSeconds: Int = 10) {
        private var reading = TimerReading(wall, MonotonicReading("test", 1_000))
        private val engine = GuidedExerciseEngine { reading }
        private val seed = ExerciseSeed.routine.variants.first()
        private val variant = VariantDefinition(seed.id, seed.versionId, seed.name, seed.targets.take(2), restSeconds)
        var checkpoint = engine.start(
            Attempt(AttemptId("test-attempt"), OccurrenceId(ExerciseSeed.morning.id, JohannesburgDay.at(wall)),
                variant, AttemptState.RUNNING_WORK),
            countdownSeconds = 1,
        )
            private set

        fun send(action: GuidedAction, delta: Long = 0, wallDelta: Long = delta) {
            val monotonic = checkNotNull(reading.monotonic)
            reading = TimerReading(reading.wallMillis + wallDelta, monotonic.copy(millis = monotonic.millis + delta))
            checkpoint = engine.dispatch(checkpoint, checkpoint.target, action).checkpoint
        }

        fun finish() {
            send(GuidedAction.Present)
            send(GuidedAction.Tick, checkNotNull(checkpoint.interval).remainingMillis)
        }
    }

    private companion object {
        const val wall = 1_767_261_600_000L
    }
}
