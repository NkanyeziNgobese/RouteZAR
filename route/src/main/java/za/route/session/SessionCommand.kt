package za.route.session

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.StateFlow
import za.route.data.ConfirmationResult
import za.route.data.OccurrenceView
import za.route.data.SessionControls
import za.route.data.SessionOverview
import za.route.data.SessionRejection
import za.route.data.StoredCheckpoint
import za.route.domain.AttemptId
import za.route.domain.OccurrenceId
import za.route.domain.TemplateId
import za.route.domain.VariantId
import za.route.domain.timer.GuidedAction

internal sealed interface SessionCommand {
    data object Restore : SessionCommand
    data class RestoreAttempt(val attemptId: AttemptId) : SessionCommand
    data object ReconcileDay : SessionCommand
    data class Materialize(val templateId: TemplateId) : SessionCommand
    data class Start(val occurrence: OccurrenceId, val variant: VariantId) : SessionCommand
    data class RestartImported(val occurrence: OccurrenceId, val variant: VariantId, val sourceFactId: String) : SessionCommand
    data class Control(val controls: SessionControls, val input: TimerInput) : SessionCommand
    data class Interrupt(val attemptId: AttemptId) : SessionCommand
    data class OpenReview(val controls: SessionControls) : SessionCommand
    data class Confirm(val controls: SessionControls, val effort: Int? = null) : SessionCommand
    data class Override(val occurrence: OccurrenceId) : SessionCommand
}

/** The ordinary timer controls cannot carry a recovery, departure or submission action. */
internal sealed class TimerInput(val action: GuidedAction) {
    data object Present : TimerInput(GuidedAction.Present)
    data object Tick : TimerInput(GuidedAction.Tick)
    data object Pause : TimerInput(GuidedAction.Pause)
    data object Resume : TimerInput(GuidedAction.Resume)
    data object SkipRest : TimerInput(GuidedAction.SkipRest)
    data class Extend(val millis: Long = 10_000) : TimerInput(GuidedAction.Extend(millis))
    data object Abandon : TimerInput(GuidedAction.Abandon)
}

internal sealed interface SessionOutcome {
    data class Overview(val session: SessionOverview) : SessionOutcome
    data class Materialized(val occurrence: OccurrenceView) : SessionOutcome
    data class Overridden(val occurrence: OccurrenceView) : SessionOutcome
    data class Reconciled(val missed: List<OccurrenceView>, val session: SessionOverview) : SessionOutcome
    data class Updated(val state: StoredCheckpoint) : SessionOutcome
    data class ReviewReady(val review: StoredCheckpoint) : SessionOutcome
    data class Saved(val confirmation: ConfirmationResult) : SessionOutcome
    data class Rejected(
        val reason: SessionRejection, val detail: String, val latest: StoredCheckpoint? = null,
    ) : SessionOutcome
    data class Retry(val detail: String, val review: StoredCheckpoint? = null) : SessionOutcome
    data class Inspect(val detail: String) : SessionOutcome
}

internal sealed interface ConfirmationStatus {
    data object Requested : ConfirmationStatus
    data object TransactionPending : ConfirmationStatus
    data class Committed(val result: ConfirmationResult) : ConfirmationStatus
    data class FailedRecoverable(val retry: SessionOutcome.Retry) : ConfirmationStatus
    data class Rejected(val reason: SessionOutcome) : ConfirmationStatus
}

internal data class SessionDispatch(
    val result: Deferred<SessionOutcome>,
    val confirmation: StateFlow<ConfirmationStatus>?,
)
