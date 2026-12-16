package za.route.domain.timer

import za.route.domain.Attempt
import za.route.domain.AttemptState
import za.route.domain.JohannesburgDay

internal class GuidedExerciseEngine(private val clock: GuidedClock) {
    fun start(attempt: Attempt, countdownSeconds: Int = 3): GuidedCheckpoint {
        val at = clock.read()
        require(attempt.state == AttemptState.RUNNING_WORK && countdownSeconds > 0)
        require(attempt.occurrenceId.serviceDate == JohannesburgDay.at(at.wallMillis))
        return GuidedCheckpoint(
            attempt = attempt,
            startedAtWallMillis = at.wallMillis,
            lastReading = at,
            interval = IntervalProgress(
                IntervalId(attempt.id, 0), IntervalKind.COUNTDOWN, null, countdownSeconds * 1_000L,
            ),
        )
    }

    fun dispatch(
        state: GuidedCheckpoint,
        target: TimerTarget,
        action: GuidedAction,
        at: TimerReading = clock.read(),
    ): GuidedUpdate {
        if (target != state.target || state.attempt.state in terminalStates) return GuidedUpdate(state)
        if (JohannesburgDay.at(at.wallMillis) != state.attempt.occurrenceId.serviceDate) {
            // There is no trustworthy monotonic timestamp for the service-day cutoff.
            return GuidedUpdate(state.end(at, AttemptState.EXPIRED, SuspensionEnd.EXPIRED, false))
        }
        if (action == GuidedAction.Recover) return GuidedUpdate(recover(state, at))
        if (state.attempt.state == AttemptState.REVIEW_READY) return review(state, action, at)

        val interval = checkNotNull(state.interval)
        if (!available(state, interval, action)) return GuidedUpdate(state)

        val settled = settle(state, at)
        if (action == GuidedAction.Abandon) {
            return GuidedUpdate(settled.end(at, AttemptState.ABANDONED, SuspensionEnd.ABANDONED, true))
        }
        if (action == GuidedAction.Interrupt && settled.attempt.state != AttemptState.REVIEW_READY &&
            settled.attempt.state != AttemptState.INTERRUPTED
        ) {
            return GuidedUpdate(settled.suspend(at, interval.id, SuspensionReason.LIFECYCLE))
        }
        // A deadline or clock fault may have made this action obsolete during settlement.
        if (settled.target != target) return GuidedUpdate(settled)

        return GuidedUpdate(when (action) {
            GuidedAction.Present -> settled.copy(
                interval = interval.copy(
                    presented = true,
                    firstPresentedAtWallMillis = interval.firstPresentedAtWallMillis ?: at.wallMillis,
                ),
                revision = settled.revision + 1,
            )
            GuidedAction.Pause -> settled.suspend(at, interval.id, SuspensionReason.USER_PAUSE)
            GuidedAction.Resume -> resume(settled, at)
            GuidedAction.SkipRest -> finish(settled, IntervalOutcome.SKIPPED, at)
            is GuidedAction.Extend -> extend(settled, action, at)
            else -> settled
        })
    }

    private fun available(state: GuidedCheckpoint, interval: IntervalProgress, action: GuidedAction): Boolean =
        when (action) {
            GuidedAction.Present -> state.suspension == null && !interval.presented
            GuidedAction.Pause -> interval.presented
            GuidedAction.Resume -> state.suspension != null
            GuidedAction.SkipRest -> interval.presented && interval.kind == IntervalKind.REST
            is GuidedAction.Extend -> interval.presented && interval.kind == IntervalKind.EXERCISE
            GuidedAction.Interrupt -> state.attempt.state != AttemptState.INTERRUPTED
            GuidedAction.Tick, GuidedAction.Abandon -> true
            else -> false
        }

    private fun settle(state: GuidedCheckpoint, at: TimerReading): GuidedCheckpoint {
        if (state.attempt.state == AttemptState.INTERRUPTED) return state
        val interval = checkNotNull(state.interval)
        val delta = at.elapsedSince(state.lastReading)
            ?: return state.suspend(at, interval.id, SuspensionReason.CLOCK_DISCONTINUITY)
        val updated = state.copy(lastReading = at)
        val suspension = state.suspension
        if (suspension != null) {
            val paused = checkNotNull(suspension.accountedPauseMillis)
            return updated.copy(suspension = suspension.copy(accountedPauseMillis = paused + delta))
        }
        if (!interval.presented) return updated

        val used = minOf(delta, interval.remainingMillis)
        val progress = interval.copy(accountedMillis = interval.accountedMillis + used)
        val credited = updated.copy(interval = progress)
        return if (progress.remainingMillis == 0L) finish(credited, IntervalOutcome.ELAPSED, at) else credited
    }

    private fun extend(state: GuidedCheckpoint, action: GuidedAction.Extend, at: TimerReading): GuidedCheckpoint {
        val interval = checkNotNull(state.interval)
        if (action.millis <= 0 || action.millis > Long.MAX_VALUE - interval.targetMillis) return state
        return state.copy(
            interval = interval.copy(extensions = interval.extensions.withEvidence(
                ExerciseExtension(action.millis, at.wallMillis),
            )),
            revision = state.revision + 1,
        )
    }

    private fun finish(state: GuidedCheckpoint, outcome: IntervalOutcome, at: TimerReading): GuidedCheckpoint {
        val interval = checkNotNull(state.interval)
        var results = state.results.withEvidence(IntervalResult(interval, outcome, at.wallMillis))
        val definition = state.attempt.definition
        var ordinal = interval.id.ordinal + 1
        val finalExercise = 2L * definition.targets.size - 1
        if (ordinal > finalExercise) {
            return state.copy(
                attempt = state.attempt.copy(state = AttemptState.REVIEW_READY),
                interval = null,
                results = results,
                revision = state.revision + 1,
            )
        }
        if (ordinal % 2 == 0L && definition.restSeconds == 0) {
            val rest = intervalFor(state.attempt, ordinal)
            results = results.withEvidence(IntervalResult(rest, IntervalOutcome.ZERO_DURATION, at.wallMillis))
            ordinal++
        }
        val next = intervalFor(state.attempt, ordinal)
        return state.copy(
            attempt = state.attempt.copy(state = runningState(next)),
            interval = next,
            results = results,
            revision = state.revision + 1,
        )
    }

    private fun intervalFor(attempt: Attempt, ordinal: Long): IntervalProgress {
        val id = IntervalId(attempt.id, ordinal)
        if (ordinal % 2 == 0L) {
            return IntervalProgress(id, IntervalKind.REST, null, attempt.definition.restSeconds * 1_000L)
        }
        val exercise = attempt.definition.targets[((ordinal - 1) / 2).toInt()]
        return IntervalProgress(id, IntervalKind.EXERCISE, exercise, exercise.seconds * 1_000L)
    }

    private fun recover(state: GuidedCheckpoint, at: TimerReading): GuidedCheckpoint {
        val interval = state.interval ?: return state
        if (state.suspension?.reason == SuspensionReason.CHECKPOINT_RECOVERY) return state
        return state.suspend(at, interval.id, SuspensionReason.CHECKPOINT_RECOVERY)
    }

    private fun resume(state: GuidedCheckpoint, at: TimerReading): GuidedCheckpoint {
        if (at.monotonic == null) return state
        val interval = checkNotNull(state.interval)
        return state.closeSuspension(at, SuspensionEnd.RESUMED, true).copy(
            interval = interval.copy(presented = false),
            attempt = state.attempt.copy(state = runningState(interval)),
            lastReading = at,
            revision = state.revision + 1,
        )
    }

    private fun review(state: GuidedCheckpoint, action: GuidedAction, at: TimerReading): GuidedUpdate =
        when (action) {
            GuidedAction.Abandon -> GuidedUpdate(
                state.end(at, AttemptState.ABANDONED, SuspensionEnd.ABANDONED, true),
            )
            is GuidedAction.Submit -> {
                if (action.effort != null && action.effort !in 1..10) {
                    GuidedUpdate(state)
                } else {
                    val requested = state.copy(revision = state.revision + 1)
                    GuidedUpdate(requested, SubmissionIntent(requested, at.wallMillis, action.effort))
                }
            }
            else -> GuidedUpdate(state)
        }

    private fun GuidedCheckpoint.suspend(
        at: TimerReading,
        intervalId: IntervalId,
        reason: SuspensionReason,
    ): GuidedCheckpoint {
        val userPause = reason == SuspensionReason.USER_PAUSE
        val end = if (reason == SuspensionReason.CHECKPOINT_RECOVERY) SuspensionEnd.RECOVERED
            else SuspensionEnd.INTERRUPTED
        return closeSuspension(at, end, reason == SuspensionReason.LIFECYCLE).copy(
            attempt = attempt.copy(state = if (userPause) AttemptState.PAUSED else AttemptState.INTERRUPTED),
            interval = interval?.copy(presented = false),
            suspension = Suspension(intervalId, reason, at.wallMillis, if (userPause) 0 else null),
            lastReading = at,
            revision = revision + 1,
        )
    }

    private fun GuidedCheckpoint.end(
        at: TimerReading,
        state: AttemptState,
        end: SuspensionEnd,
        fullPauseDurationKnown: Boolean,
    ): GuidedCheckpoint = closeSuspension(at, end, fullPauseDurationKnown).copy(
        attempt = attempt.copy(state = state),
        interval = interval?.copy(presented = false),
        lastReading = at,
        revision = revision + 1,
    )

    private fun GuidedCheckpoint.closeSuspension(
        at: TimerReading,
        end: SuspensionEnd,
        fullPauseDurationKnown: Boolean,
    ): GuidedCheckpoint {
        val open = suspension ?: return this
        val result = SuspensionResult(open, end, at.wallMillis,
            fullPauseDurationKnown && open.accountedPauseMillis != null)
        return copy(suspension = null, suspensionResults = suspensionResults.withEvidence(result))
    }

    private fun runningState(interval: IntervalProgress): AttemptState =
        if (interval.kind == IntervalKind.REST) AttemptState.RUNNING_REST else AttemptState.RUNNING_WORK

    private companion object {
        val terminalStates = setOf(AttemptState.ABANDONED, AttemptState.EXPIRED, AttemptState.SUBMITTED)
    }
}
