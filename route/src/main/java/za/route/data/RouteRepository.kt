package za.route.data

import androidx.room.withTransaction
import java.util.UUID
import za.route.Plan
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyConfiguration
import za.route.data.migration.LegacyKind
import za.route.data.migration.LegacyRecoveryAction
import za.route.data.migration.LegacySchedule
import za.route.domain.Attempt
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.Completion
import za.route.domain.CompletionId
import za.route.domain.ExerciseSeed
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
) : SessionStore {
    private val dao = database.ledger()
    private val definitions = DefinitionStore(dao)
    private val checkpoints = CheckpointStore(dao)
    private val legacy = LegacyImporter(database)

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
    override suspend fun activeCheckpoint(): StoredCheckpoint? = database.withTransaction {
        activeAttempt()?.let(::readAttempt)
    }

    override suspend fun checkpoint(id: AttemptId): StoredCheckpoint? = database.withTransaction {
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
        importedSessionId: String? = null,
    ): StoredCheckpoint = database.withTransaction {
        val occurrence = requireEligible(occurrenceId)
        requireCurrentDay(occurrenceId, reading.wallMillis, nowMillis())
        require(attemptId.value.isNotBlank() && dao.attempt(attemptId.value) == null)
        if (activeAttempt() != null) reject(SessionRejection.ANOTHER_ATTEMPT_ACTIVE, "Open the active attempt")
        requireLegacyStart(occurrenceId, reading.wallMillis, importedSessionId)
        val definition = occurrence.routine.variants.singleOrNull { it.id == variantId }
            ?: reject(SessionRejection.INVALID_TRANSITION, "Choose an approved variant")
        val attempt = Attempt(attemptId, occurrenceId, definition, AttemptState.RUNNING_WORK)
        val initial = GuidedExerciseEngine { reading }.start(attempt, countdownSeconds)
        dao.insert(AttemptRow(attemptId.value, occurrenceId.templateId.value, occurrenceId.serviceDate,
            definition.versionId.value, attempt.state, activeSlot = 1))
        checkpoints.insert(initial)
    }

    override suspend fun startSession(
        id: OccurrenceId, variant: VariantId, reading: TimerReading, importedSessionId: String?,
    ): StoredCheckpoint = startAttempt(id, variant, reading, importedSessionId = importedSessionId)

    /**
     * Settle one captured event against the persisted state. The storage version prevents a
     * delayed tick from reusing a still-current control revision. Terminal actions use the same guard.
     */
    override suspend fun advance(
        expectedVersion: Long,
        target: TimerTarget,
        action: GuidedAction,
        reading: TimerReading,
    ): StoredCheckpoint = database.withTransaction {
        require(action !is GuidedAction.Submit) { "Use confirm to submit a review" }
        val saved = requireSessionAttempt(target.attemptId)
        val attempt = saved.checkpoint.attempt
        requireActive(attempt)
        expectControls(saved, SessionControls(target, expectedVersion))
        requireCurrentDay(attempt.occurrenceId, reading.wallMillis, nowMillis())
        if (action != GuidedAction.Abandon && action != GuidedAction.Recover && action != GuidedAction.Interrupt) {
            requireEligible(attempt.occurrenceId)
        }
        if (action is GuidedAction.Extend && (action.millis <= 0 ||
                action.millis > Long.MAX_VALUE - (saved.checkpoint.interval?.targetMillis ?: 0))
        ) reject(SessionRejection.INVALID_TRANSITION, "Choose a valid extension")
        apply(saved, action, reading)
    }

    override suspend fun recover(controls: SessionControls, reading: TimerReading): StoredCheckpoint =
        database.withTransaction {
            val saved = requireSessionAttempt(controls.target.attemptId)
            requireActive(saved.checkpoint.attempt)
            expectControls(saved, controls)
            apply(saved, GuidedAction.Recover, recoveryReading(saved, reading))
        }

    override suspend fun interrupt(attemptId: AttemptId, reading: TimerReading): StoredCheckpoint =
        database.withTransaction {
            val saved = requireSessionAttempt(attemptId)
            requireActive(saved.checkpoint.attempt)
            val day = saved.checkpoint.attempt.occurrenceId.serviceDate
            if (JohannesburgDay.at(reading.wallMillis) != day || JohannesburgDay.at(nowMillis()) != day) {
                apply(saved, GuidedAction.Recover, recoveryReading(saved, reading))
            } else {
                // Departure belongs to the attempt, even if a tick has already replaced its interval.
                apply(saved, GuidedAction.Interrupt, reading)
            }
        }

    override suspend fun openReview(controls: SessionControls, reading: TimerReading): StoredCheckpoint =
        database.withTransaction {
            val saved = requireSessionAttempt(controls.target.attemptId)
            val attempt = saved.checkpoint.attempt
            requireActive(attempt)
            expectControls(saved, controls)
            requireReview(saved)
            requireCurrentDay(attempt.occurrenceId, reading.wallMillis, nowMillis())
            requireEligible(attempt.occurrenceId)
            saved
        }

    override suspend fun committedCompletion(attemptId: AttemptId): ConfirmedCompletion? = database.withTransaction {
        dao.completion(attemptId.value)?.also { readAttempt(requireAttempt(attemptId)) }?.toDomain()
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
    ): ConfirmedCompletion {
        require(target.attemptId == attemptId)
        return confirmReview(SessionControls(target, expectedVersion), requestedAtWallMillis, effort, completionId).saved
    }

    override suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?): ConfirmationResult =
        confirmReview(controls, requestedAt, effort, CompletionId(UUID.randomUUID().toString()))

    private suspend fun confirmReview(
        controls: SessionControls, requestedAt: Long, effort: Int?, completionId: CompletionId,
    ): ConfirmationResult = database.withTransaction {
        val attemptId = controls.target.attemptId
        val row = dao.attempt(attemptId.value) ?: reject(SessionRejection.STALE_COMMAND, "Unknown attempt")
        val saved = readAttempt(row)
        dao.completion(row.id)?.let { return@withTransaction ConfirmationResult(it.toDomain(), alreadyCommitted = true) }

        requireActive(saved.checkpoint.attempt)
        expectControls(saved, controls)
        requireReview(saved)
        val review = saved.checkpoint
        val confirmedAt = nowMillis()
        requireCurrentDay(review.attempt.occurrenceId, requestedAt, confirmedAt)
        requireEligible(review.attempt.occurrenceId)
        require(completionId.value.isNotBlank())
        val reading = TimerReading(requestedAt, monotonic = null)
        val intent = GuidedExerciseEngine { reading }
            .dispatch(review, controls.target, GuidedAction.Submit(effort), reading).submission
            ?: reject(SessionRejection.INVALID_TRANSITION, "Effort must be absent or between 1 and 10")
        val final = intent.review.copy(attempt = review.attempt.copy(state = AttemptState.SUBMITTED))
        checkpoints.advance(saved, final)
        check(dao.closeOccurrence(row.templateId, row.serviceDate, OccurrenceOutcome.COMPLETED, confirmedAt) == 1)
        val completion = CompletionRow(
            completionId.value, row.templateId, row.serviceDate, row.id,
            intent.requestedAtWallMillis, confirmedAt, intent.effort,
        )
        dao.insert(completion)
        // A future receipt outbox insert belongs here, before the Room transaction commits.
        ConfirmationResult(completion.toDomain(), alreadyCommitted = false)
    }

    suspend fun closeOccurrence(id: OccurrenceId, outcome: OccurrenceOutcome): Occurrence = database.withTransaction {
        require(outcome == OccurrenceOutcome.MISSED || outcome == OccurrenceOutcome.OVERRIDDEN)
        val row = requireOccurrence(id)
        val occurrence = definitions.readOccurrence(row)
        if (occurrence.outcome == outcome) return@withTransaction occurrence
        requireEligible(id)
        val at = nowMillis()
        val today = JohannesburgDay.at(at)
        require(if (outcome == OccurrenceOutcome.MISSED) id.serviceDate < today else id.serviceDate == today)
        close(row, outcome, at)
    }

    override suspend fun overrideToday(id: OccurrenceId, reading: TimerReading): OccurrenceView =
        database.withTransaction {
            val at = nowMillis()
            requireCurrentDay(id, reading.wallMillis, at)
            requireEligible(id)
            close(requireOccurrence(id), OccurrenceOutcome.OVERRIDDEN, at)
            occurrenceView(id)
        }

    override suspend fun reconcileExpired(observedAt: Long): List<OccurrenceView> = database.withTransaction {
        val transactionAt = nowMillis()
        val at = maxOf(transactionAt, observedAt)
        val expired = dao.openOccurrencesBefore(JohannesburgDay.at(at)).mapNotNull { row ->
            val id = row.occurrenceId
            val view = occurrenceView(id)
            if (view.history.outcome != null || view.history.conflict != null) {
                // Keep legacy outcomes and unresolved claims in their ledger. Release any native
                // attempt without manufacturing a miss or a competing native terminal outcome.
                expireAttempt(id, at)
                null
            } else {
                close(row, OccurrenceOutcome.MISSED, at)
                occurrenceView(id)
            }
        }
        val active = activeAttempt()
        if (active != null && active.serviceDate > JohannesburgDay.at(transactionAt)) {
            val saved = readAttempt(active)
            apply(saved, GuidedAction.Recover, saved.checkpoint.lastReading.copy(monotonic = null))
        }
        expired
    }

    override suspend fun overview(): SessionOverview = database.withTransaction {
        val at = nowMillis()
        val day = JohannesburgDay.at(at)
        val configuration = legacy.configurationInTransaction()
        val ids = (seedTemplates.map { OccurrenceId(it.id, day) } + dao.occurrences(day).map { it.occurrenceId }).distinct()
        SessionOverview(day, currentRoutine(configuration), configuration.schedule ?: defaultSchedule,
            configuration, ids.map(::occurrenceView), legacy.recoveryInTransaction(at), activeAttempt()?.let(::readAttempt))
    }

    override suspend fun materializeToday(template: TemplateId, reading: TimerReading): OccurrenceView =
        database.withTransaction {
            val day = JohannesburgDay.at(reading.wallMillis)
            val id = OccurrenceId(template, day)
            requireCurrentDay(id, reading.wallMillis, nowMillis())
            val seed = seedTemplates.singleOrNull { it.id == template }
                ?: reject(SessionRejection.INVALID_TRANSITION, "Unknown occurrence template")
            val existing = occurrenceView(id)
            if (existing.snapshot != null || existing.history.outcome != null || existing.history.conflict != null) {
                return@withTransaction existing
            }
            val latestClosureDay = dao.latestClosure()?.let(JohannesburgDay::at)
            if (listOfNotNull(dao.latestMaterializedDay(), latestClosureDay).any { it > day }) {
                reject(SessionRejection.EXPIRED_OCCURRENCE, "Correct the service date before creating an obligation")
            }
            val configuration = legacy.configurationInTransaction()
            val scheduled = if (seed == ExerciseSeed.afternoon && configuration.schedule != null) {
                seed.copy(minuteOfDay = configuration.schedule.afternoonMinute)
            } else seed
            definitions.materialize(ExerciseSeed.habit, scheduled, currentRoutine(configuration), reading.wallMillis)
            occurrenceView(id)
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

    private fun occurrenceView(id: OccurrenceId) = OccurrenceView(
        id, dao.occurrence(id.templateId.value, id.serviceDate)?.let(definitions::readOccurrence),
        legacy.historyInTransaction(id),
    )

    private fun requireEligible(id: OccurrenceId): Occurrence {
        val view = occurrenceView(id)
        val native = view.snapshot
        if (native?.outcome == OccurrenceOutcome.MISSED) {
            reject(SessionRejection.EXPIRED_OCCURRENCE, "The occurrence has expired")
        }
        if (native != null && native.outcome != OccurrenceOutcome.OPEN) {
            reject(SessionRejection.INVALID_TRANSITION, "The occurrence is already settled")
        }
        view.history.conflict?.let { reject(SessionRejection.UNRESOLVED_LEGACY, it) }
        if (view.history.outcome != null) {
            reject(SessionRejection.INELIGIBLE_LEGACY, "Inspect the imported terminal outcome")
        }
        return native ?: reject(SessionRejection.INVALID_TRANSITION, "Materialize the occurrence first")
    }

    private fun requireLegacyStart(id: OccurrenceId, at: Long, selected: String?) {
        val candidates = legacy.recoveryInTransaction(at).filter { candidate ->
            candidate.session?.let { it.templateId == id.templateId.value && it.serviceDate == id.serviceDate } == true
        }
        if (selected != null) {
            if (candidates.none { it.session?.id == selected && it.canRestart }) {
                reject(SessionRejection.INELIGIBLE_LEGACY, "Reload the imported session and inspect its available actions")
            }
        } else if (candidates.any { it.action == LegacyRecoveryAction.RESTART_FROM_BEGINNING ||
                it.session?.kind == LegacyKind.PENDING_REVIEW.name && it.action == LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW
            }
        ) {
            reject(SessionRejection.INELIGIBLE_LEGACY, "Open the imported session to inspect it or explicitly restart")
        }
    }

    private fun requireCurrentDay(id: OccurrenceId, observed: Long, transaction: Long) {
        if (id.serviceDate != JohannesburgDay.at(observed) || id.serviceDate != JohannesburgDay.at(transaction)) {
            reject(SessionRejection.EXPIRED_OCCURRENCE, "The occurrence is outside the current Johannesburg service day")
        }
    }

    private fun requireSessionAttempt(id: AttemptId): StoredCheckpoint =
        dao.attempt(id.value)?.let(::readAttempt) ?: reject(SessionRejection.STALE_COMMAND, "Unknown attempt")

    private fun requireActive(attempt: Attempt) {
        if (attempt.state == AttemptState.EXPIRED) {
            reject(SessionRejection.EXPIRED_OCCURRENCE, "The attempt has expired")
        }
        if (!attempt.state.isActive) reject(SessionRejection.STALE_COMMAND, "The attempt is closed")
    }

    private fun requireReview(saved: StoredCheckpoint) {
        if (saved.checkpoint.attempt.state != AttemptState.REVIEW_READY) {
            reject(SessionRejection.INVALID_TRANSITION, "Finish the guided session before opening Review")
        }
    }

    private fun expectControls(saved: StoredCheckpoint, controls: SessionControls) {
        expectVersion(saved, controls.storageVersion)
        if (saved.checkpoint.target != controls.target) throw StaleCheckpoint()
    }

    private fun recoveryReading(saved: StoredCheckpoint, reading: TimerReading): TimerReading =
        if (saved.checkpoint.attempt.occurrenceId.serviceDate == JohannesburgDay.at(reading.wallMillis)) reading
        else saved.checkpoint.lastReading.copy(monotonic = null)

    private fun apply(saved: StoredCheckpoint, action: GuidedAction, reading: TimerReading): StoredCheckpoint {
        val engine = GuidedExerciseEngine { reading }
        return checkpoints.advance(saved, engine.dispatch(saved.checkpoint, saved.checkpoint.target, action, reading).checkpoint)
    }

    private fun expireAttempt(id: OccurrenceId, at: Long) {
        val active = activeAttempt()?.takeIf { it.templateId == id.templateId.value && it.serviceDate == id.serviceDate }
            ?: return
        val saved = readAttempt(active)
        checkpoints.advance(saved, saved.checkpoint.expireAtClosure(at))
    }

    private fun close(row: OccurrenceRow, outcome: OccurrenceOutcome, at: Long): Occurrence {
        expireAttempt(row.occurrenceId, at)
        evidence(dao.closeOccurrence(row.templateId, row.serviceDate, outcome, at) == 1) {
            "Open occurrence changed during closure"
        }
        return definitions.readOccurrence(requireOccurrence(row.occurrenceId))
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

    private companion object {
        val seedTemplates = listOf(ExerciseSeed.morning, ExerciseSeed.afternoon)
        val defaultSchedule = Plan().let { LegacySchedule(it.alarm, it.minute, it.buffer) }

        fun currentRoutine(configuration: LegacyConfiguration): RoutineDefinition =
            configuration.routine?.editableDefinition(checkNotNull(configuration.routineId)) ?: ExerciseSeed.routine
    }
}

private fun reject(reason: SessionRejection, message: String): Nothing = throw SessionRejected(reason, message)

private val OccurrenceRow.occurrenceId: OccurrenceId get() = OccurrenceId(TemplateId(templateId), serviceDate)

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
