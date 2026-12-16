package za.route.data

import androidx.room.withTransaction
import java.util.UUID
import za.route.domain.Attempt
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.Completion
import za.route.domain.CompletionId
import za.route.domain.Habit
import za.route.domain.JohannesburgDay
import za.route.domain.Occurrence
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.OccurrenceTemplate
import za.route.domain.RoutineDefinition
import za.route.domain.TemplateId
import za.route.domain.VariantId
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.GuidedCheckpoint
import za.route.domain.timer.GuidedExerciseEngine
import za.route.domain.timer.SuspensionEnd
import za.route.domain.timer.SuspensionResult
import za.route.domain.timer.TimerReading
import za.route.domain.timer.TimerTarget
import za.route.domain.timer.withEvidence

internal data class ConfirmedCompletion(
    val completion: Completion,
    val requestedAtWallMillis: Long,
    val confirmedAtWallMillis: Long,
    val effort: Int?,
)

internal data class ReminderEvidence(
    val id: String,
    val occurrenceId: OccurrenceId,
    val event: String,
    val provenance: String,
    val observedAtWallMillis: Long?,
    val recordedAtWallMillis: Long,
)

/** Owns durable commands for the future coordinator. Use one instance of the database per app process. */
internal class RouteRepository(
    private val database: RouteDatabase,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.ledger()
    private val definitions = DefinitionStore(dao)
    private val checkpoints = CheckpointStore(dao)

    suspend fun registerDefinitions(habit: Habit, routine: RoutineDefinition) = database.withTransaction {
        definitions.register(habit, routine)
    }

    suspend fun materialize(habit: Habit, template: OccurrenceTemplate, routine: RoutineDefinition, at: Long): Occurrence =
        database.withTransaction { definitions.materialize(habit, template, routine, at) }

    suspend fun occurrence(id: OccurrenceId): Occurrence? = database.withTransaction {
        dao.occurrence(id.templateId.value, id.serviceDate)?.let(definitions::readOccurrence)
    }

    suspend fun occurrencesOn(serviceDate: String): List<Occurrence> = database.withTransaction {
        dao.occurrences(serviceDate).map(definitions::readOccurrence)
    }

    /** Read the last durable anchor as-is. Restore must dispatch Recover before fresh timer events. */
    suspend fun activeCheckpoint(): StoredCheckpoint? = database.withTransaction {
        activeAttempt()?.let(::readAttempt)
    }

    suspend fun checkpoint(id: AttemptId): StoredCheckpoint? = database.withTransaction {
        dao.attempt(id.value)?.let(::readAttempt)
    }

    suspend fun attempts(occurrenceId: OccurrenceId): List<StoredCheckpoint> = database.withTransaction {
        dao.attempts(occurrenceId.templateId.value, occurrenceId.serviceDate).map(::readAttempt)
    }

    suspend fun startAttempt(
        occurrenceId: OccurrenceId,
        variantId: VariantId,
        reading: TimerReading,
        countdownSeconds: Int = 3,
        attemptId: AttemptId = AttemptId(UUID.randomUUID().toString()),
    ): StoredCheckpoint = database.withTransaction {
        val occurrence = definitions.readOccurrence(requireOccurrence(occurrenceId))
        require(occurrence.outcome == OccurrenceOutcome.OPEN && occurrenceId.serviceDate == JohannesburgDay.at(nowMillis()))
        require(attemptId.value.isNotBlank() && dao.attempt(attemptId.value) == null)
        check(activeAttempt() == null) { "Another guided attempt is active" }
        val definition = requireNotNull(occurrence.routine.variants.singleOrNull { it.id == variantId }) {
            "Variant is not part of the occurrence snapshot"
        }
        val attempt = Attempt(attemptId, occurrenceId, definition, AttemptState.RUNNING_WORK)
        val initial = GuidedExerciseEngine { reading }.start(attempt, countdownSeconds)
        dao.insert(AttemptRow(attemptId.value, occurrenceId.templateId.value, occurrenceId.serviceDate,
            definition.versionId.value, attempt.state, activeSlot = 1))
        checkpoints.insert(initial)
    }

    /**
     * Settle one captured event against the persisted state. The storage version prevents a
     * delayed tick from reusing a still-current control revision. Terminal actions use the same guard.
     */
    suspend fun advance(
        expectedVersion: Long,
        target: TimerTarget,
        action: GuidedAction,
        reading: TimerReading,
    ): StoredCheckpoint = database.withTransaction {
        require(action !is GuidedAction.Submit) { "Use confirm to submit a review" }
        val saved = readAttempt(requireAttempt(target.attemptId))
        expectVersion(saved, expectedVersion)
        check(saved.checkpoint.target == target) { "Timer controls changed" }
        check(saved.checkpoint.attempt.state.isActive) { "Attempt is terminal" }
        val next = GuidedExerciseEngine { reading }.dispatch(saved.checkpoint, target, action, reading).checkpoint
        checkpoints.advance(saved, next)
    }

    /**
     * Accept only an engine submission intent derived from the current persisted review. On a
     * retry of the committed attempt, return the original identity and evidence before day/version checks.
     */
    suspend fun confirm(
        attemptId: AttemptId,
        expectedVersion: Long,
        target: TimerTarget,
        requestedAtWallMillis: Long,
        effort: Int? = null,
        completionId: CompletionId = CompletionId(UUID.randomUUID().toString()),
    ): ConfirmedCompletion = database.withTransaction {
        require(target.attemptId == attemptId)
        val row = requireAttempt(attemptId)
        val saved = readAttempt(row)
        dao.completion(row.id)?.let { return@withTransaction it.toDomain() }

        expectVersion(saved, expectedVersion)
        val review = saved.checkpoint
        check(review.attempt.state == AttemptState.REVIEW_READY && review.target == target) {
            "Attempt is not the current persisted review"
        }
        val occurrence = requireOccurrence(review.attempt.occurrenceId)
        val confirmedAt = nowMillis()
        check(occurrence.outcome == OccurrenceOutcome.OPEN &&
            occurrence.serviceDate == JohannesburgDay.at(confirmedAt) &&
            occurrence.serviceDate == JohannesburgDay.at(requestedAtWallMillis)
        ) { "Occurrence is not eligible for completion" }
        require(completionId.value.isNotBlank())
        val reading = TimerReading(requestedAtWallMillis, monotonic = null)
        val intent = requireNotNull(
            GuidedExerciseEngine { reading }.dispatch(review, target, GuidedAction.Submit(effort), reading).submission,
        ) { "Invalid submission intent" }
        val final = intent.review.copy(attempt = review.attempt.copy(state = AttemptState.SUBMITTED))
        checkpoints.advance(saved, final)
        check(dao.closeOccurrence(row.templateId, row.serviceDate, OccurrenceOutcome.COMPLETED, confirmedAt) == 1)
        val completion = CompletionRow(
            completionId.value, row.templateId, row.serviceDate, row.id,
            intent.requestedAtWallMillis, confirmedAt, intent.effort,
        )
        dao.insert(completion)
        // A future receipt outbox insert belongs here, before the Room transaction commits.
        completion.toDomain()
    }

    suspend fun closeOccurrence(id: OccurrenceId, outcome: OccurrenceOutcome): Occurrence = database.withTransaction {
        require(outcome == OccurrenceOutcome.MISSED || outcome == OccurrenceOutcome.OVERRIDDEN)
        val row = requireOccurrence(id)
        val occurrence = definitions.readOccurrence(row)
        if (occurrence.outcome == outcome) return@withTransaction occurrence
        check(occurrence.outcome == OccurrenceOutcome.OPEN) { "Occurrence is already terminal" }
        val at = nowMillis()
        val today = JohannesburgDay.at(at)
        require(if (outcome == OccurrenceOutcome.MISSED) id.serviceDate < today else id.serviceDate == today)
        val active = activeAttempt()
        if (active?.templateId == row.templateId && active.serviceDate == row.serviceDate) {
            val saved = readAttempt(active)
            checkpoints.advance(saved, saved.checkpoint.expireAtClosure(at))
        }
        check(dao.closeOccurrence(row.templateId, row.serviceDate, outcome, at) == 1)
        definitions.readOccurrence(requireOccurrence(id))
    }

    suspend fun recordReminder(
        id: String,
        occurrenceId: OccurrenceId,
        event: String,
        provenance: String,
        observedAtWallMillis: Long?,
    ): ReminderEvidence = database.withTransaction {
        require(id.isNotBlank() && event.isNotBlank() && provenance.isNotBlank())
        requireOccurrence(occurrenceId)
        val existing = dao.reminder(id)
        val row = ReminderRow(
            id, occurrenceId.templateId.value, occurrenceId.serviceDate, event, provenance,
            observedAtWallMillis, existing?.recordedAtWallMillis ?: nowMillis(),
        )
        if (existing == null) dao.insert(row)
        else require(existing == row) { "Reminder evidence ID already has different contents" }
        row.toDomain()
    }

    suspend fun reminders(id: OccurrenceId): List<ReminderEvidence> = database.withTransaction {
        dao.reminders(id.templateId.value, id.serviceDate).map { it.toDomain() }
    }

    private fun activeAttempt(): AttemptRow? {
        val active = dao.activeAttempts()
        evidence(active.size <= 1) { "Multiple active attempt records" }
        return active.singleOrNull()?.also {
            evidence(it.state.isActive && it.activeSlot == 1) { "Invalid active attempt claim" }
        }
    }

    private fun readAttempt(row: AttemptRow): StoredCheckpoint {
        val id = OccurrenceId(TemplateId(row.templateId), row.serviceDate)
        val occurrence = definitions.readOccurrence(requireOccurrence(id))
        val definition = occurrence.routine.variants.singleOrNull { it.versionId.value == row.versionId }
            ?: throw InvalidRouteEvidence("Attempt refers to a version outside its occurrence snapshot")
        val active = row.state.isActive
        evidence(row.activeSlot == if (active) 1 else null) { "Attempt state and slot disagree" }
        evidence(!active || occurrence.outcome == OccurrenceOutcome.OPEN) { "Active attempt has a closed occurrence" }
        val saved = checkpoints.read(Attempt(AttemptId(row.id), id, definition, row.state))
        val completion = dao.completion(row.id)
        evidence((row.state == AttemptState.SUBMITTED) == (completion != null)) { "Attempt state and completion disagree" }
        if (completion != null) {
            evidence(occurrence.outcome == OccurrenceOutcome.COMPLETED && completion.templateId == row.templateId &&
                completion.serviceDate == row.serviceDate && (completion.effort == null || completion.effort in 1..10) &&
                JohannesburgDay.at(completion.requestedAtWallMillis) == row.serviceDate &&
                JohannesburgDay.at(completion.confirmedAtWallMillis) == row.serviceDate
            ) { "Completion disagrees with its submitted attempt" }
        }
        return saved
    }

    private fun requireOccurrence(id: OccurrenceId): OccurrenceRow =
        requireNotNull(dao.occurrence(id.templateId.value, id.serviceDate)) { "Unknown occurrence $id" }

    private fun requireAttempt(id: AttemptId): AttemptRow =
        requireNotNull(dao.attempt(id.value)) { "Unknown attempt $id" }

    private fun expectVersion(saved: StoredCheckpoint, expected: Long) {
        if (saved.version != expected) throw StaleCheckpoint()
    }
}

private fun GuidedCheckpoint.expireAtClosure(at: Long): GuidedCheckpoint {
    val history = suspension?.let {
        suspensionResults.withEvidence(SuspensionResult(it, SuspensionEnd.EXPIRED, at, fullPauseDurationKnown = false))
    } ?: suspensionResults
    return copy(
        attempt = attempt.copy(state = AttemptState.EXPIRED), lastReading = TimerReading(at, null),
        interval = interval?.copy(presented = false), revision = revision + 1,
        suspension = null, suspensionResults = history,
    )
}

private fun CompletionRow.toDomain() = ConfirmedCompletion(
    Completion(CompletionId(id), OccurrenceId(TemplateId(templateId), serviceDate), AttemptId(attemptId)),
    requestedAtWallMillis, confirmedAtWallMillis, effort,
)

private fun ReminderRow.toDomain() = ReminderEvidence(
    id, OccurrenceId(TemplateId(templateId), serviceDate), event, provenance,
    observedAtWallMillis, recordedAtWallMillis,
)
