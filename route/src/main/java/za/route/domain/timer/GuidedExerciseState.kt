package za.route.domain.timer

import java.util.Collections
import za.route.domain.Attempt
import za.route.domain.AttemptId
import za.route.domain.ExerciseTarget

/** Null monotonic evidence means the adapter cannot vouch for the clock. */
internal data class TimerReading(val wallMillis: Long, val monotonic: MonotonicReading?) {
    fun elapsedSince(previous: TimerReading): Long? {
        val now = monotonic ?: return null
        val before = previous.monotonic ?: return null
        if (now.epoch != before.epoch || now.millis < before.millis) return null
        return now.millis - before.millis
    }
}

/** The epoch must change whenever continuity across readings cannot be guaranteed. */
internal data class MonotonicReading(val epoch: String, val millis: Long) {
    init {
        require(epoch.isNotBlank() && millis >= 0)
    }
}

internal fun interface GuidedClock {
    fun read(): TimerReading
}

internal data class IntervalId(val attemptId: AttemptId, val ordinal: Long)
internal enum class IntervalKind { COUNTDOWN, EXERCISE, REST }

/** A revision identifies the current controls within an interval, even after pause/resume. */
internal data class TimerTarget(val attemptId: AttemptId, val intervalId: IntervalId?, val revision: Long)

internal data class ExerciseExtension(val millis: Long, val requestedAtWallMillis: Long)
internal data class IntervalProgress(
    val id: IntervalId,
    val kind: IntervalKind,
    val exercise: ExerciseTarget?,
    val plannedMillis: Long,
    val accountedMillis: Long = 0,
    val extensions: List<ExerciseExtension> = emptyList(),
    val presented: Boolean = false,
    val firstPresentedAtWallMillis: Long? = null,
) {
    val targetMillis: Long get() = plannedMillis + extensions.sumOf { it.millis }
    val remainingMillis: Long get() = targetMillis - accountedMillis
}

internal enum class IntervalOutcome { ELAPSED, SKIPPED, ZERO_DURATION }

internal data class IntervalResult(
    val interval: IntervalProgress,
    val outcome: IntervalOutcome,
    val observedEndAtWallMillis: Long,
)

internal enum class SuspensionReason { USER_PAUSE, LIFECYCLE, CHECKPOINT_RECOVERY, CLOCK_DISCONTINUITY }
internal enum class SuspensionEnd { RESUMED, INTERRUPTED, RECOVERED, ABANDONED, EXPIRED }

internal data class Suspension(
    val intervalId: IntervalId,
    val reason: SuspensionReason,
    val startedAtWallMillis: Long,
    // Null for interruptions. An ended pause can retain a measured prefix with an unknown tail.
    val accountedPauseMillis: Long? = null,
)

internal data class SuspensionResult(
    val suspension: Suspension,
    val end: SuspensionEnd,
    val endedAtWallMillis: Long,
    val fullPauseDurationKnown: Boolean,
)

/** An engine-produced snapshot. Persist the entire checkpoint and recover before using its clock anchor. */
internal data class GuidedCheckpoint(
    val attempt: Attempt,
    val startedAtWallMillis: Long,
    val lastReading: TimerReading,
    val interval: IntervalProgress?,
    val revision: Long = 0,
    val results: List<IntervalResult> = emptyList(),
    val suspension: Suspension? = null,
    val suspensionResults: List<SuspensionResult> = emptyList(),
) {
    val target: TimerTarget get() = TimerTarget(attempt.id, interval?.id, revision)
}

internal sealed interface GuidedAction {
    data object Present : GuidedAction
    data object Tick : GuidedAction
    data object Pause : GuidedAction
    data object Resume : GuidedAction
    data object SkipRest : GuidedAction
    data class Extend(val millis: Long = 10_000) : GuidedAction
    data object Interrupt : GuidedAction
    data object Recover : GuidedAction
    data object Abandon : GuidedAction
    data class Submit(val effort: Int? = null) : GuidedAction
}

/** Carries settled evidence to the future repository. The attempt is still REVIEW_READY. */
internal data class SubmissionIntent(
    val review: GuidedCheckpoint,
    val requestedAtWallMillis: Long,
    val effort: Int?,
)

internal data class GuidedUpdate(val checkpoint: GuidedCheckpoint, val submission: SubmissionIntent? = null)

internal fun <T> List<T>.withEvidence(value: T): List<T> = Collections.unmodifiableList(this + value)
