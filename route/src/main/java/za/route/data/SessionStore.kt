package za.route.data

import za.route.data.migration.ImportedOccurrenceHistory
import za.route.data.migration.LegacyConfiguration
import za.route.data.migration.LegacyRecovery
import za.route.data.migration.LegacySchedule
import za.route.domain.AttemptId
import za.route.domain.Occurrence
import za.route.domain.OccurrenceId
import za.route.domain.RoutineDefinition
import za.route.domain.TemplateId
import za.route.domain.VariantId
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.TimerReading
import za.route.domain.timer.TimerTarget

internal enum class SessionRejection {
    STALE_COMMAND, INVALID_TRANSITION, ANOTHER_ATTEMPT_ACTIVE, EXPIRED_OCCURRENCE,
    INELIGIBLE_LEGACY, UNRESOLVED_LEGACY,
}

internal class SessionRejected(val reason: SessionRejection, message: String) : IllegalStateException(message)

internal data class SessionControls(val target: TimerTarget, val storageVersion: Long)

internal val StoredCheckpoint.controls: SessionControls
    get() = SessionControls(checkpoint.target, version)

internal data class OccurrenceView(
    val id: OccurrenceId,
    val snapshot: Occurrence?,
    val history: ImportedOccurrenceHistory,
)

internal data class SessionOverview(
    val serviceDate: String,
    val routine: RoutineDefinition,
    val schedule: LegacySchedule,
    val legacyConfiguration: LegacyConfiguration,
    val occurrences: List<OccurrenceView>,
    val importedSessions: List<LegacyRecovery>,
    val active: StoredCheckpoint?,
    /** Present once configuration is native. Null only for isolated repository use before ownership. */
    val native: NativeConfiguration? = null,
    val ownership: OwnershipRow? = null,
)

internal data class ConfirmationResult(val saved: ConfirmedCompletion, val alreadyCommitted: Boolean)

/** Durable operations used by the coordinator. Room is the production implementation. */
internal interface SessionStore {
    suspend fun reconcileExpired(observedAt: Long): List<OccurrenceView>
    suspend fun overview(): SessionOverview
    suspend fun materializeToday(template: TemplateId, reading: TimerReading): OccurrenceView
    suspend fun activeCheckpoint(): StoredCheckpoint?
    suspend fun checkpoint(id: AttemptId): StoredCheckpoint?
    suspend fun startSession(
        id: OccurrenceId, variant: VariantId, reading: TimerReading, importedSessionId: String?,
    ): StoredCheckpoint
    suspend fun advance(
        expectedVersion: Long, target: TimerTarget, action: GuidedAction, reading: TimerReading,
    ): StoredCheckpoint
    suspend fun recover(controls: SessionControls, reading: TimerReading): StoredCheckpoint
    suspend fun interrupt(attemptId: AttemptId, reading: TimerReading): StoredCheckpoint
    suspend fun openReview(controls: SessionControls, reading: TimerReading): StoredCheckpoint
    suspend fun committedCompletion(attemptId: AttemptId): ConfirmedCompletion?
    suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?): ConfirmationResult
    suspend fun overrideToday(id: OccurrenceId, reading: TimerReading): OccurrenceView
}
