package za.route.data

import java.util.Collections
import za.route.domain.Attempt
import za.route.domain.AttemptId
import za.route.domain.timer.ExerciseExtension
import za.route.domain.timer.GuidedCheckpoint
import za.route.domain.timer.IntervalId
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.IntervalProgress
import za.route.domain.timer.IntervalResult
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.Suspension
import za.route.domain.timer.SuspensionResult
import za.route.domain.timer.TimerReading

internal data class StoredCheckpoint(val version: Long, val checkpoint: GuidedCheckpoint)

internal class StaleCheckpoint : IllegalStateException("Checkpoint changed. Reload the attempt before writing.")

/** Reads and writes the timer aggregate inside the caller's Room transaction. */
internal class CheckpointStore(private val dao: RouteDao) {
    fun read(attempt: Attempt): StoredCheckpoint {
        val id = attempt.id.value
        val header = dao.checkpoint(id) ?: throw InvalidRouteEvidence("Attempt $id has no checkpoint")
        val intervals = dao.intervals(id)
        val extensions = dao.extensions(id).groupBy { it.ordinal }
        evidence(intervals.map { it.ordinal }.toSet().containsAll(extensions.keys)) { "Orphan interval extensions" }
        val currentRow = intervals.singleOrNull { it.ordinal == header.currentOrdinal }
        evidence(header.currentOrdinal == null || currentRow != null) { "Checkpoint current interval is missing" }
        evidence(header.storageVersion >= 0 && header.revision >= 0) { "Invalid checkpoint version" }
        evidence((header.monotonicEpoch == null) == (header.monotonicMillis == null)) { "Incomplete monotonic reading" }
        val monotonic = header.monotonicEpoch?.let { epoch ->
            val millis = checkNotNull(header.monotonicMillis)
            evidence(epoch.isNotBlank() && millis >= 0) { "Invalid monotonic reading" }
            MonotonicReading(epoch, millis)
        }

        fun progress(row: IntervalRow): IntervalProgress {
            val intervalExtensions = extensions[row.ordinal].orEmpty().mapIndexed { position, extension ->
                evidence(extension.position == position) { "Missing extension in interval ${row.ordinal}" }
                ExerciseExtension(extension.millis, extension.requestedAtWallMillis)
            }
            val exercise = if (row.kind == IntervalKind.EXERCISE && row.ordinal > 0) {
                val index = (row.ordinal - 1) / 2
                if (index < attempt.definition.targets.size) attempt.definition.targets[index.toInt()] else null
            } else {
                null
            }
            return IntervalProgress(
                IntervalId(attempt.id, row.ordinal), row.kind, exercise, row.plannedMillis,
                row.accountedMillis, Collections.unmodifiableList(intervalExtensions),
                row.presented, row.firstPresentedAtWallMillis,
            )
        }

        val current = currentRow?.let {
            evidence(it.outcome == null && it.observedEndAtWallMillis == null) { "Current interval already has an outcome" }
            progress(it)
        }
        val results = intervals.filter { it.ordinal != header.currentOrdinal }.map { row ->
            val outcome = row.outcome ?: throw InvalidRouteEvidence("Interval ${row.ordinal} has no outcome")
            val endedAt = row.observedEndAtWallMillis ?: throw InvalidRouteEvidence("Interval ${row.ordinal} has no end")
            IntervalResult(progress(row), outcome, endedAt)
        }
        val suspensions = dao.suspensions(id).mapIndexed { position, row ->
            evidence(row.position == position) { "Missing suspension result" }
            SuspensionResult(row.origin.toDomain(attempt.id), row.end, row.endedAtWallMillis, row.fullPauseDurationKnown)
        }
        val checkpoint = GuidedCheckpoint(
            attempt, header.startedAtWallMillis, TimerReading(header.lastWallMillis, monotonic),
            current, header.revision, Collections.unmodifiableList(results),
            header.openSuspension?.toDomain(attempt.id), Collections.unmodifiableList(suspensions),
        )
        validateCheckpoint(checkpoint)
        return StoredCheckpoint(header.storageVersion, checkpoint)
    }

    fun insert(initial: GuidedCheckpoint): StoredCheckpoint {
        validateCheckpoint(initial)
        val current = checkNotNull(initial.interval)
        dao.insert(current.toRow())
        dao.insert(initial.toRow(version = 0))
        return StoredCheckpoint(0, initial)
    }

    fun advance(previous: StoredCheckpoint, next: GuidedCheckpoint): StoredCheckpoint {
        val old = previous.checkpoint
        check(next.attempt.copy(state = old.attempt.state) == old.attempt && next.revision >= old.revision)
        check(next.startedAtWallMillis == old.startedAtWallMillis)
        check(next.results.take(old.results.size) == old.results)
        check(next.suspensionResults.take(old.suspensionResults.size) == old.suspensionResults)
        validateCheckpoint(next)
        if (old == next) return previous

        val id = old.attempt.id.value
        if (dao.claimCheckpointVersion(id, previous.version) != 1) throw StaleCheckpoint()
        next.results.drop(old.results.size).forEach { result ->
            writeInterval(
                result.interval, result.interval.toRow().copy(
                    outcome = result.outcome,
                    observedEndAtWallMillis = result.observedEndAtWallMillis,
                ), old.interval,
            )
        }
        next.interval?.let { if (it != old.interval) writeInterval(it, it.toRow(), old.interval) }
        val closedCount = old.suspensionResults.size
        val newSuspensions = next.suspensionResults.drop(closedCount).mapIndexed { index, result ->
            SuspensionRow(
                id, closedCount + index, result.suspension.toFields(), result.end,
                result.endedAtWallMillis, result.fullPauseDurationKnown,
            )
        }
        if (newSuspensions.isNotEmpty()) dao.insertSuspensions(newSuspensions)
        val state = next.attempt.state
        check(dao.setAttemptState(id, state, if (state.isActive) 1 else null) == 1)
        val version = previous.version + 1
        check(dao.updateCheckpoint(next.toRow(version)) == 1)
        return StoredCheckpoint(version, next)
    }

    private fun writeInterval(value: IntervalProgress, row: IntervalRow, previous: IntervalProgress?) {
        val previousExtensions = if (value.id == previous?.id) {
            check(value.accountedMillis >= previous.accountedMillis)
            check(previous.firstPresentedAtWallMillis == null ||
                value.firstPresentedAtWallMillis == previous.firstPresentedAtWallMillis)
            check(value.extensions.take(previous.extensions.size) == previous.extensions)
            check(dao.updateInterval(row) == 1)
            previous.extensions.size
        } else {
            dao.insert(row)
            0
        }
        if (value.extensions.size > previousExtensions) {
            dao.insertExtensions(value.extensions.drop(previousExtensions).mapIndexed { index, extension ->
                ExtensionRow(row.attemptId, row.ordinal, previousExtensions + index, extension.millis, extension.requestedAtWallMillis)
            })
        }
    }
}

private fun GuidedCheckpoint.toRow(version: Long) = CheckpointRow(
    attempt.id.value, version, revision, startedAtWallMillis, lastReading.wallMillis,
    lastReading.monotonic?.epoch, lastReading.monotonic?.millis, interval?.id?.ordinal, suspension?.toFields(),
)

private fun IntervalProgress.toRow() = IntervalRow(
    id.attemptId.value, id.ordinal, kind, plannedMillis, accountedMillis, presented, firstPresentedAtWallMillis,
    outcome = null, observedEndAtWallMillis = null,
)

private fun Suspension.toFields() =
    SuspensionFields(intervalId.ordinal, reason, startedAtWallMillis, accountedPauseMillis)

private fun SuspensionFields.toDomain(id: AttemptId) =
    Suspension(IntervalId(id, originOrdinal), reason, startedAtWallMillis, accountedPauseMillis)
