package za.route.data

import za.route.domain.AttemptState
import za.route.domain.JohannesburgDay
import za.route.domain.timer.GuidedCheckpoint
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.IntervalOutcome
import za.route.domain.timer.IntervalProgress
import za.route.domain.timer.Suspension
import za.route.domain.timer.SuspensionEnd
import za.route.domain.timer.SuspensionReason

internal class InvalidRouteEvidence(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

internal inline fun evidence(valid: Boolean, message: () -> String) {
    if (!valid) throw InvalidRouteEvidence(message())
}

internal val AttemptState.isActive: Boolean
    get() = this != AttemptState.SUBMITTED && this != AttemptState.ABANDONED && this != AttemptState.EXPIRED

/** Validate shapes produced by the timer, including structural results and partial terminal intervals. */
internal fun validateCheckpoint(checkpoint: GuidedCheckpoint) {
    val (attempt, startedAt, reading, current, revision, results, open, history) = checkpoint
    val lastOrdinal = attempt.definition.targets.size * 2L - 1
    val day = attempt.occurrenceId.serviceDate
    evidence(revision >= 0 && JohannesburgDay.at(startedAt) == day) { "Invalid checkpoint header" }
    evidence(attempt.state == AttemptState.EXPIRED || JohannesburgDay.at(reading.wallMillis) == day) {
        "Checkpoint reading is outside its service day"
    }
    evidence(results.size.toLong() <= lastOrdinal + 1) { "Too many interval results" }
    results.forEachIndexed { index, result ->
        val interval = result.interval
        validateInterval(checkpoint, interval, index.toLong())
        evidence(JohannesburgDay.at(result.observedEndAtWallMillis) == day) { "Interval ended outside its service day" }
        evidence(when (result.outcome) {
            IntervalOutcome.ELAPSED -> interval.presented && interval.plannedMillis > 0 && interval.remainingMillis == 0L
            IntervalOutcome.SKIPPED -> interval.presented && interval.kind == IntervalKind.REST &&
                interval.plannedMillis > 0 && interval.remainingMillis > 0
            IntervalOutcome.ZERO_DURATION -> !interval.presented && interval.kind == IntervalKind.REST &&
                interval.plannedMillis == 0L && interval.firstPresentedAtWallMillis == null
        }) { "Invalid result for interval $index" }
    }
    if (current != null) {
        evidence(results.size.toLong() <= lastOrdinal) { "Current interval is past the end of the plan" }
        validateInterval(checkpoint, current, results.size.toLong())
        evidence(current.remainingMillis > 0) { "A current interval must have work remaining" }
        evidence(!current.presented || reading.monotonic != null) { "Presentation has no trusted clock anchor" }
    } else {
        evidence(results.size.toLong() == lastOrdinal + 1) { "Checkpoint is missing unfinished intervals" }
    }
    evidence(when (attempt.state) {
        AttemptState.RUNNING_WORK -> current != null && current.kind != IntervalKind.REST && open == null
        AttemptState.RUNNING_REST -> current?.kind == IntervalKind.REST && open == null
        AttemptState.PAUSED -> current?.presented == false && open?.reason == SuspensionReason.USER_PAUSE
        AttemptState.INTERRUPTED -> current?.presented == false && open != null && open.reason != SuspensionReason.USER_PAUSE
        AttemptState.REVIEW_READY, AttemptState.SUBMITTED -> current == null && open == null
        AttemptState.ABANDONED, AttemptState.EXPIRED -> current?.presented != true && open == null
    }) { "Checkpoint does not match attempt state ${attempt.state}" }

    var previousOrigin = -1L
    history.forEachIndexed { index, result ->
        validateSuspension(checkpoint, result.suspension)
        evidence(result.suspension.intervalId.ordinal >= previousOrigin) { "Suspension origins are out of order" }
        previousOrigin = result.suspension.intervalId.ordinal
        val pause = result.suspension.reason == SuspensionReason.USER_PAUSE
        evidence(!result.fullPauseDurationKnown || pause &&
            result.end in setOf(SuspensionEnd.INTERRUPTED, SuspensionEnd.RESUMED, SuspensionEnd.ABANDONED)
        ) { "Unknown suspension duration marked fully measured" }
        when (result.end) {
            SuspensionEnd.ABANDONED, SuspensionEnd.EXPIRED -> {
                val expected = if (result.end == SuspensionEnd.ABANDONED) AttemptState.ABANDONED else AttemptState.EXPIRED
                evidence(index == history.lastIndex && attempt.state == expected &&
                    result.endedAtWallMillis == reading.wallMillis
                ) { "Suspension terminal outcome does not match the checkpoint" }
            }
            SuspensionEnd.INTERRUPTED -> evidence(pause) { "Only a user pause can end by interruption" }
            SuspensionEnd.RECOVERED, SuspensionEnd.RESUMED -> Unit
        }
        evidence(result.end == SuspensionEnd.EXPIRED || JohannesburgDay.at(result.endedAtWallMillis) == day) {
            "Suspension ended outside its service day"
        }
    }
    if (open != null) {
        validateSuspension(checkpoint, open)
        val origin = open.intervalId.ordinal
        val pending = checkNotNull(current).id.ordinal
        evidence(origin >= previousOrigin) { "Open suspension predates the recorded history" }
        // At an exact boundary Lifecycle can name the elapsed outgoing interval. A structural
        // zero-duration rest, when present, is recorded between the origin and pending exercise.
        evidence(origin == pending || open.reason == SuspensionReason.LIFECYCLE &&
            pending - origin in 1L..2L &&
            results[origin.toInt()].outcome == IntervalOutcome.ELAPSED &&
            results[origin.toInt()].observedEndAtWallMillis == open.startedAtWallMillis &&
            (pending - origin == 1L || results[(origin + 1).toInt()].outcome == IntervalOutcome.ZERO_DURATION) &&
            current.firstPresentedAtWallMillis == null
        ) { "Open suspension has an invalid interval origin" }
    }
}

private fun validateInterval(checkpoint: GuidedCheckpoint, interval: IntervalProgress, ordinal: Long) {
    val attempt = checkpoint.attempt
    evidence(interval.id.attemptId == attempt.id && interval.id.ordinal == ordinal) { "Unexpected interval identity" }
    when {
        ordinal == 0L -> evidence(interval.kind == IntervalKind.COUNTDOWN && interval.exercise == null &&
            interval.plannedMillis in 1_000..Int.MAX_VALUE * 1_000L && interval.plannedMillis % 1_000L == 0L
        ) { "Invalid countdown plan" }
        ordinal % 2L == 0L -> evidence(interval.kind == IntervalKind.REST && interval.exercise == null &&
            interval.plannedMillis == attempt.definition.restSeconds * 1_000L
        ) { "Rest does not match its immutable plan" }
        else -> {
            val target = attempt.definition.targets[((ordinal - 1) / 2).toInt()]
            evidence(interval.kind == IntervalKind.EXERCISE && interval.exercise == target &&
                interval.plannedMillis == target.seconds * 1_000L
            ) { "Exercise does not match its immutable target" }
        }
    }
    val first = interval.firstPresentedAtWallMillis
    val day = attempt.occurrenceId.serviceDate
    evidence(first != null || !interval.presented && interval.accountedMillis == 0L && interval.extensions.isEmpty()) {
        "Unpresented interval has progress or extensions"
    }
    evidence(first == null || JohannesburgDay.at(first) == day) { "Invalid presentation date" }
    var targetMillis = interval.plannedMillis
    interval.extensions.forEach { extension ->
        evidence(interval.kind == IntervalKind.EXERCISE && extension.millis > 0 &&
            extension.millis <= Long.MAX_VALUE - targetMillis && JohannesburgDay.at(extension.requestedAtWallMillis) == day
        ) { "Invalid exercise extension" }
        targetMillis += extension.millis
    }
    evidence(interval.accountedMillis in 0..targetMillis) { "Accounted duration exceeds the interval target" }
}

private fun validateSuspension(checkpoint: GuidedCheckpoint, suspension: Suspension) {
    val origin = suspension.intervalId
    val index = origin.ordinal
    val end = checkpoint.interval?.id?.ordinal ?: checkpoint.results.lastIndex.toLong()
    evidence(origin.attemptId == checkpoint.attempt.id && index in 0..end &&
        JohannesburgDay.at(suspension.startedAtWallMillis) == checkpoint.attempt.occurrenceId.serviceDate
    ) { "Unknown suspension origin" }
    val interval = checkpoint.results.getOrNull(index.toInt())?.interval ?: checkNotNull(checkpoint.interval)
    evidence(interval.kind != IntervalKind.REST || interval.plannedMillis > 0) { "Structural rest cannot be suspended" }
    val pause = suspension.accountedPauseMillis
    evidence(if (suspension.reason == SuspensionReason.USER_PAUSE) {
        pause != null && pause >= 0 && interval.firstPresentedAtWallMillis != null
    } else {
        pause == null
    }) { "Invalid suspension duration or provenance" }
}
