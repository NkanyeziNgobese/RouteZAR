package za.route.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import za.route.Variant
import za.route.data.ConfigurationDraft
import za.route.data.ConfirmedCompletion
import za.route.data.HistoryEntry
import za.route.data.NativeConfiguration
import za.route.data.RouteRepository
import za.route.data.SessionOverview
import za.route.data.SessionRejection
import za.route.data.StoredCheckpoint
import za.route.data.controls
import za.route.data.migration.LegacyRecovery
import za.route.domain.AttemptState
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.TemplateId
import za.route.domain.VariantId
import za.route.domain.timer.GuidedClock
import za.route.session.ConfirmationStatus
import za.route.session.RouteSessionCoordinator
import za.route.session.SessionCommand
import za.route.session.SessionDispatch
import za.route.session.SessionOutcome
import za.route.session.TimerInput

internal sealed interface ConfirmationUi {
    data object Idle : ConfirmationUi
    data object Requested : ConfirmationUi
    data object Saving : ConfirmationUi
    data class Failed(val detail: String) : ConfirmationUi
    data class Rejected(val detail: String) : ConfirmationUi
}

internal data class SavedUi(val completion: ConfirmedCompletion, val alreadyCommitted: Boolean, val entry: HistoryEntry?)

internal data class RouteUiState(
    val ready: Boolean = false,
    val overview: SessionOverview? = null,
    val history: List<HistoryEntry> = emptyList(),
    /** The latest durable checkpoint of the active attempt. Every control targets it. */
    val active: StoredCheckpoint? = null,
    val foreground: Boolean = false,
    val confirmation: ConfirmationUi = ConfirmationUi.Idle,
    val saved: SavedUi? = null,
    /** A visible account of a rejected or stale action. Cleared by the next user action. */
    val notice: String? = null,
    /** Stored evidence that must be inspected before it is trusted. */
    val inspection: String? = null,
)

/**
 * Adapter between Compose and the coordinator. Every method runs on the main thread. A user or lifecycle
 * event calls [SessionCommand] dispatch synchronously where it is observed, so the captured clock and queue
 * order are those of the event itself. State is only ever taken from durable results, never guessed.
 */
internal class RouteController(
    private val repository: RouteRepository,
    private val coordinator: RouteSessionCoordinator,
    private val scope: CoroutineScope,
    private val clock: GuidedClock,
) {
    private val mutable = MutableStateFlow(RouteUiState())
    val state: StateFlow<RouteUiState> = mutable.asStateFlow()
    private var generation = 0L
    private var timer: Job? = null
    private var offeredPresentation: Pair<String, Long>? = null

    private fun update(change: (RouteUiState) -> RouteUiState) { mutable.value = change(mutable.value) }

    // --- foreground lifecycle ------------------------------------------------------------------------------

    /** The Activity became visible. Recover first. Credit only restarts after Resume and a visible Present. */
    fun onForeground() {
        update { it.copy(foreground = true) }
        submit(SessionCommand.Restore)
        refreshHistory()
    }

    /** The surface left the screen. Invalidate callbacks immediately, then freeze the attempt it hosted. */
    fun onBackground() {
        generation++
        timer?.cancel()
        offeredPresentation = null
        update { it.copy(foreground = false) }
        val active = mutable.value.active ?: return
        if (active.checkpoint.attempt.state == AttemptState.REVIEW_READY) return
        submit(SessionCommand.Interrupt(active.checkpoint.attempt.id))
    }

    /** Called after the guided surface for [stored] has actually been composed while the Activity is visible. */
    fun onIntervalVisible(stored: StoredCheckpoint) {
        val current = mutable.value
        val active = current.active ?: return
        val checkpoint = active.checkpoint
        val interval = checkpoint.interval ?: return
        val running = checkpoint.attempt.state == AttemptState.RUNNING_WORK ||
            checkpoint.attempt.state == AttemptState.RUNNING_REST
        if (!current.foreground || active.version != stored.version || !running ||
            checkpoint.suspension != null || interval.presented) return
        val key = checkpoint.attempt.id.value to active.version
        if (offeredPresentation == key) return
        offeredPresentation = key
        submit(SessionCommand.Control(active.controls, TimerInput.Present))
    }

    /** Remaining time of the presented interval, derived from the durable anchor and the live monotonic clock. */
    fun remainingMillis(stored: StoredCheckpoint): Long {
        val checkpoint = stored.checkpoint
        val interval = checkpoint.interval ?: return 0
        val live = interval.presented && checkpoint.suspension == null &&
            (checkpoint.attempt.state == AttemptState.RUNNING_WORK || checkpoint.attempt.state == AttemptState.RUNNING_REST)
        val elapsed = if (live) clock.read().elapsedSince(checkpoint.lastReading) ?: 0L else 0L
        return (interval.remainingMillis - elapsed).coerceIn(0, interval.targetMillis)
    }

    // --- user intents --------------------------------------------------------------------------------------

    /** The service day comes from the same clock the coordinator samples, never from a possibly stale overview. */
    private fun today() = JohannesburgDay.at(clock.read().wallMillis)

    fun start(template: TemplateId, variant: VariantId) {
        if (mutable.value.overview == null) return
        val day = today()
        clearNotice()
        submit(SessionCommand.Materialize(template))
        submit(SessionCommand.Start(OccurrenceId(template, day), variant))
    }

    fun skipOccurrence(template: TemplateId) {
        if (mutable.value.overview == null) return
        val day = today()
        clearNotice()
        submit(SessionCommand.Materialize(template))
        submit(SessionCommand.Override(OccurrenceId(template, day)))
    }

    fun restartImported(recovery: LegacyRecovery) {
        val session = recovery.session ?: return
        val template = TemplateId(session.templateId ?: return)
        val day = session.serviceDate ?: return
        val wanted = when (recovery.definition?.variant) {
            Variant.Short -> ExerciseSeed.short
            Variant.Priority -> ExerciseSeed.priority
            else -> ExerciseSeed.standard
        }
        val offered = mutable.value.overview?.routine?.variants?.any { it.id == wanted } == true
        clearNotice()
        submit(SessionCommand.Materialize(template))
        submit(SessionCommand.RestartImported(OccurrenceId(template, day), if (offered) wanted else ExerciseSeed.standard, session.id))
    }

    fun pause() = control(TimerInput.Pause)
    fun resume() = control(TimerInput.Resume)
    fun skipRest() = control(TimerInput.SkipRest)
    fun extend() = control(TimerInput.Extend())
    fun abandon() = control(TimerInput.Abandon)

    /** Settle elapsed credit and write a checkpoint. The scheduler and tests are its only callers. */
    internal fun tick() {
        val active = mutable.value.active ?: return
        submit(SessionCommand.Control(active.controls, TimerInput.Tick))
    }

    private fun control(input: TimerInput) {
        val active = mutable.value.active ?: return
        clearNotice()
        submit(SessionCommand.Control(active.controls, input))
    }

    /** Explicit confirmation is the only way to write a completion. A retry reuses the same attempt identity. */
    fun confirm(effort: Int?) {
        val current = mutable.value
        val review = current.active ?: return
        if (review.checkpoint.attempt.state != AttemptState.REVIEW_READY) return
        if (current.confirmation is ConfirmationUi.Requested || current.confirmation is ConfirmationUi.Saving) return
        val command = SessionCommand.Confirm(review.controls, effort)
        val dispatch = coordinator.dispatch(command)
        update { it.copy(confirmation = ConfirmationUi.Requested, notice = null) }
        val watcher = scope.launch {
            dispatch.confirmation?.collect { status ->
                if (status is ConfirmationStatus.TransactionPending) {
                    update { if (it.confirmation is ConfirmationUi.Requested) it.copy(confirmation = ConfirmationUi.Saving) else it }
                }
            }
        }
        scope.launch {
            val outcome = await(dispatch)
            watcher.cancel()
            consume(outcome, command)
        }
    }

    /** Say precisely when a saved edit takes effect. */
    fun noticeSaved(config: NativeConfiguration) {
        update { it.copy(notice = "Saved. The change applies to sessions you start from now. Sessions already prepared today keep their earlier plan.") }
    }

    fun reconcileDay() { submit(SessionCommand.ReconcileDay) }
    fun reload() { clearInspection(); submit(SessionCommand.Restore); refreshHistory() }
    fun dismissSaved() { update { it.copy(saved = null, confirmation = ConfirmationUi.Idle) } }
    fun clearNotice() { update { it.copy(notice = null) } }
    private fun clearInspection() { update { it.copy(inspection = null) } }

    /** Persist an editor draft. The result is delivered on the main thread. */
    fun saveConfiguration(draft: ConfigurationDraft, done: (Result<NativeConfiguration>) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repository.saveConfiguration(draft) } }
            if (result.isSuccess) submit(SessionCommand.Restore)
            done(result)
        }
    }

    fun refreshHistory() {
        scope.launch {
            val history = try {
                withContext(Dispatchers.IO) { repository.history() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@launch update { it.copy(notice = "History could not be read. Reload to try again.") }
            }
            update { state ->
                state.copy(history = history, saved = state.saved?.let { saved ->
                    saved.copy(entry = history.firstOrNull { it.id == saved.completion.completion.occurrenceId })
                })
            }
        }
    }

    // --- dispatch and results ------------------------------------------------------------------------------

    private fun submit(command: SessionCommand): SessionDispatch {
        val dispatch = coordinator.dispatch(command) // clock sample and queue position happen here
        scope.launch { consume(await(dispatch), command) }
        return dispatch
    }

    private suspend fun await(dispatch: SessionDispatch): SessionOutcome = try {
        dispatch.result.await()
    } catch (failure: Throwable) {
        if (!currentCoroutineContext().isActive) throw failure
        SessionOutcome.Inspect(failure.message ?: "Route could not complete that action.")
    }

    private fun consume(outcome: SessionOutcome, command: SessionCommand) {
        when (outcome) {
            is SessionOutcome.Overview -> applyOverview(outcome.session)
            is SessionOutcome.Reconciled -> {
                applyOverview(outcome.session)
                if (outcome.missed.isNotEmpty()) refreshHistory()
            }
            is SessionOutcome.Materialized -> Unit
            is SessionOutcome.Overridden -> { submit(SessionCommand.Restore); refreshHistory() }
            is SessionOutcome.Updated -> accept(outcome.state)
            is SessionOutcome.ReviewReady -> accept(outcome.review)
            is SessionOutcome.Saved -> {
                update {
                    it.copy(active = null, confirmation = ConfirmationUi.Idle, notice = null,
                        saved = SavedUi(outcome.confirmation.saved, outcome.confirmation.alreadyCommitted, null))
                }
                generation++
                timer?.cancel()
                submit(SessionCommand.Restore)
                refreshHistory()
            }
            is SessionOutcome.Rejected -> rejected(outcome, command)
            is SessionOutcome.Retry -> {
                outcome.review?.let(::accept)
                update {
                    it.copy(notice = outcome.detail,
                        confirmation = if (command is SessionCommand.Confirm) ConfirmationUi.Failed(outcome.detail) else it.confirmation)
                }
            }
            is SessionOutcome.Inspect -> update { it.copy(inspection = outcome.detail, confirmation = ConfirmationUi.Idle) }
        }
    }

    private fun rejected(outcome: SessionOutcome.Rejected, command: SessionCommand) {
        val message = when (outcome.reason) {
            SessionRejection.STALE_COMMAND -> "That control was out of date, so nothing changed. Check the timer and try again."
            SessionRejection.INVALID_TRANSITION -> "That action isn't available right now. Nothing changed."
            SessionRejection.ANOTHER_ATTEMPT_ACTIVE -> "Another session is already active. Finish or end it first."
            SessionRejection.EXPIRED_OCCURRENCE -> "That session ran past midnight and can no longer be saved. See History."
            SessionRejection.INELIGIBLE_LEGACY -> "An earlier version of Route already recorded this session. See History."
            SessionRejection.UNRESOLVED_LEGACY -> "Earlier records for this day disagree and need inspection before a new session."
        }
        val pause = command is SessionCommand.Control && command.input == TimerInput.Pause
        update {
            it.copy(
                notice = if (pause) "Pause did not apply. Time is still counting. $message" else message,
                confirmation = if (command is SessionCommand.Confirm) ConfirmationUi.Rejected(message) else it.confirmation,
            )
        }
        outcome.latest?.let(::accept)
        if (command !is SessionCommand.Restore) { submit(SessionCommand.Restore); refreshHistory() }
    }

    private fun applyOverview(overview: SessionOverview) {
        update { it.copy(ready = true, overview = overview, inspection = null) }
        val active = overview.active
        if (active == null) {
            update { it.copy(active = null) }
            generation++
            timer?.cancel()
        } else accept(active)
    }

    /** Take a durable checkpoint unless a newer one is already known. Terminal attempts leave the surface. */
    private fun accept(stored: StoredCheckpoint) {
        val known = mutable.value.active
        val sameAttempt = known?.checkpoint?.attempt?.id == stored.checkpoint.attempt.id
        if (sameAttempt && stored.version < known!!.version) return
        val terminal = stored.checkpoint.attempt.state.let {
            it == AttemptState.ABANDONED || it == AttemptState.EXPIRED || it == AttemptState.SUBMITTED
        }
        if (terminal) {
            update { it.copy(active = null, notice = it.notice ?: terminalNotice(stored.checkpoint.attempt.state)) }
            generation++
            timer?.cancel()
            submit(SessionCommand.Restore)
            refreshHistory()
            return
        }
        update { it.copy(active = stored) }
        schedule(stored)
    }

    private fun terminalNotice(state: AttemptState) = when (state) {
        AttemptState.EXPIRED -> "The session expired at midnight. It was not saved as complete."
        else -> null
    }

    /** At most one pending callback per checkpoint. It checkpoints every five seconds and at the deadline. */
    private fun schedule(stored: StoredCheckpoint) {
        timer?.cancel()
        val generationNow = ++generation
        val checkpoint = stored.checkpoint
        val interval = checkpoint.interval ?: return
        val running = checkpoint.attempt.state == AttemptState.RUNNING_WORK ||
            checkpoint.attempt.state == AttemptState.RUNNING_REST
        if (!mutable.value.foreground || !running || checkpoint.suspension != null || !interval.presented) return
        val wait = (remainingMillis(stored) + 20).coerceIn(20, CHECKPOINT_MILLIS)
        timer = scope.launch {
            delay(wait)
            if (generationNow == generation && mutable.value.foreground) tick()
        }
    }

    private companion object { const val CHECKPOINT_MILLIS = 5_000L }
}
