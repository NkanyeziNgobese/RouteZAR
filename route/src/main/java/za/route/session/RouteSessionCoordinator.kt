package za.route.session

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatatypeMismatchException
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import za.route.data.ConfirmationResult
import za.route.data.InvalidRouteEvidence
import za.route.data.SessionRejected
import za.route.data.SessionRejection
import za.route.data.SessionStore
import za.route.data.StaleCheckpoint
import za.route.data.StoredCheckpoint
import za.route.data.controls
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.timer.GuidedClock
import za.route.domain.timer.TimerReading

/** One process-scoped owner. All adapters submit synchronously from the event source. */
internal class RouteSessionCoordinator(
    private val store: SessionStore,
    private val clock: GuidedClock,
    scope: CoroutineScope,
) {
    private class Event(val command: SessionCommand, val reading: TimerReading) {
        val result = CompletableDeferred<SessionOutcome>()
        val confirmation = if (command is SessionCommand.Confirm) {
            MutableStateFlow<ConfirmationStatus>(ConfirmationStatus.Requested)
        } else null
    }

    private val ingress = Any()
    private val queue = Channel<Event>(Channel.UNLIMITED, onUndeliveredElement = { it.result.cancel() })
    private val departures = ArrayDeque<Event>()
    private var preparedAttempt: AttemptId? = null

    init {
        scope.launch {
            for (event in queue) {
                try {
                    deliver(event)
                } catch (cancelled: CancellationException) {
                    event.result.cancel(cancelled)
                    throw cancelled
                } catch (unexpected: Exception) {
                    event.result.completeExceptionally(unexpected)
                }
            }
        }.invokeOnCompletion { queue.cancel() }
    }

    /** Sample and enqueue in the same critical section, before any coroutine handoff. */
    fun dispatch(command: SessionCommand): SessionDispatch = synchronized(ingress) {
        val event = Event(command, clock.read())
        if (queue.trySend(event).isFailure) event.result.cancel()
        SessionDispatch(event.result, event.confirmation?.asStateFlow())
    }

    private suspend fun deliver(event: Event) {
        val outcome = try {
            execute(event)
        } catch (stale: StaleCheckpoint) {
            rejection(event, SessionRejection.STALE_COMMAND, stale.message.orEmpty())
        } catch (rejected: SessionRejected) {
            rejection(event, rejected.reason, rejected.message.orEmpty())
        } catch (integrity: InvalidRouteEvidence) {
            SessionOutcome.Inspect(integrity.message.orEmpty())
        } catch (decode: kotlinx.serialization.SerializationException) {
            SessionOutcome.Inspect(decode.message.orEmpty())
        } catch (failure: SQLiteException) {
            databaseFailure(event, failure)
        }
        event.confirmation?.value = when (outcome) {
            is SessionOutcome.Saved -> ConfirmationStatus.Committed(outcome.confirmation)
            is SessionOutcome.Retry -> ConfirmationStatus.FailedRecoverable(outcome)
            else -> ConfirmationStatus.Rejected(outcome)
        }
        event.result.complete(outcome)
    }

    private suspend fun execute(event: Event): SessionOutcome {
        val command = event.command
        val reading = event.reading
        // Resolve committed retries before reconciliation, even with expired review controls.
        resolveCommitted(command)?.let { return it }
        if (command is SessionCommand.Interrupt) departures.addLast(event)
        val missed = store.reconcileExpired(reading.wallMillis)
        prepare(reading)
        val departure = finishDepartures(event)
        return when (command) {
            SessionCommand.Restore -> SessionOutcome.Overview(store.overview())
            is SessionCommand.RestoreAttempt -> restoreAttempt(command.attemptId, reading)
            SessionCommand.ReconcileDay -> SessionOutcome.Reconciled(missed, store.overview())
            is SessionCommand.Materialize -> SessionOutcome.Materialized(store.materializeToday(command.templateId, reading))
            is SessionCommand.Start -> start(store.startSession(command.occurrence, command.variant, reading, null))
            is SessionCommand.RestartImported ->
                start(store.startSession(command.occurrence, command.variant, reading, command.sourceFactId))
            is SessionCommand.Control -> {
                val updated = store.advance(command.controls.storageVersion, command.controls.target, command.input.action, reading)
                if (updated.version == command.controls.storageVersion && command.input != TimerInput.Tick) {
                    SessionOutcome.Rejected(SessionRejection.INVALID_TRANSITION, "Control is unavailable in this state", updated)
                } else if (updated.checkpoint.attempt.state == AttemptState.REVIEW_READY) {
                    SessionOutcome.ReviewReady(updated)
                } else SessionOutcome.Updated(updated)
            }
            is SessionCommand.Interrupt -> SessionOutcome.Updated(checkNotNull(departure))
            is SessionCommand.OpenReview -> SessionOutcome.ReviewReady(store.openReview(command.controls, reading))
            is SessionCommand.Confirm -> {
                event.confirmation?.value = ConfirmationStatus.TransactionPending
                SessionOutcome.Saved(store.confirmReview(command.controls, reading.wallMillis, command.effort))
            }
            is SessionCommand.Override -> SessionOutcome.Overridden(store.overrideToday(command.occurrence, reading))
        }
    }

    private suspend fun prepare(reading: TimerReading) {
        val active = store.activeCheckpoint() ?: return
        val id = active.checkpoint.attempt.id
        if (id != preparedAttempt) {
            store.recover(active.controls, reading)
            preparedAttempt = id
        }
    }

    private fun start(state: StoredCheckpoint): SessionOutcome.Updated {
        preparedAttempt = state.checkpoint.attempt.id
        return SessionOutcome.Updated(state)
    }

    private suspend fun restoreAttempt(id: AttemptId, reading: TimerReading): SessionOutcome {
        // A competing confirmation can land between the initial lookup and the checkpoint read.
        val saved = store.checkpoint(id)
            ?: return SessionOutcome.Rejected(SessionRejection.STALE_COMMAND, "Unknown attempt")
        return when (saved.checkpoint.attempt.state) {
            AttemptState.SUBMITTED -> {
                val completion = store.committedCompletion(id) ?: throw InvalidRouteEvidence("Missing committed completion")
                SessionOutcome.Saved(ConfirmationResult(completion, alreadyCommitted = true))
            }
            AttemptState.REVIEW_READY -> SessionOutcome.ReviewReady(store.openReview(saved.controls, reading))
            AttemptState.EXPIRED -> SessionOutcome.Rejected(SessionRejection.EXPIRED_OCCURRENCE, "The attempt has expired", saved)
            AttemptState.ABANDONED -> SessionOutcome.Rejected(SessionRejection.STALE_COMMAND, "The attempt was abandoned", saved)
            else -> SessionOutcome.Updated(saved)
        }
    }

    private suspend fun finishDepartures(current: Event): StoredCheckpoint? {
        var latest: StoredCheckpoint? = null
        while (departures.isNotEmpty()) {
            val departure = departures.first()
            val command = departure.command as SessionCommand.Interrupt
            try {
                latest = store.interrupt(command.attemptId, departure.reading)
                departures.removeFirst()
            } catch (rejected: SessionRejected) {
                departures.removeFirst()
                if (departure === current) throw rejected
            }
        }
        return latest
    }

    private suspend fun rejection(event: Event, reason: SessionRejection, detail: String): SessionOutcome =
        try {
            store.reconcileExpired(event.reading.wallMillis)
            val latest = if (reason == SessionRejection.ANOTHER_ATTEMPT_ACTIVE) store.activeCheckpoint()
                else event.command.attemptId()?.let { store.checkpoint(it) }
            // A competing confirmation can commit between the active read and its recovery.
            val committed = if (latest?.checkpoint?.attempt?.state == AttemptState.SUBMITTED) {
                resolveCommitted(event.command)
            } else null
            committed ?: SessionOutcome.Rejected(reason, detail, latest)
        } catch (integrity: InvalidRouteEvidence) {
            SessionOutcome.Inspect(integrity.message.orEmpty())
        } catch (failure: SQLiteException) {
            databaseFailure(event, failure)
        }

    private suspend fun resolveCommitted(command: SessionCommand): SessionOutcome.Saved? = when (command) {
        is SessionCommand.Confirm, is SessionCommand.RestoreAttempt ->
            store.committedCompletion(checkNotNull(command.attemptId()))?.let {
                SessionOutcome.Saved(ConfirmationResult(it, alreadyCommitted = true))
            }
        else -> null
    }

    private suspend fun databaseFailure(event: Event, failure: SQLiteException): SessionOutcome {
        if (failure.requiresInspection()) return SessionOutcome.Inspect(failure.message.orEmpty())
        val confirm = event.command as? SessionCommand.Confirm
        val review = if (confirm == null) null else try {
            val id = confirm.controls.target.attemptId
            store.committedCompletion(id)?.let { return SessionOutcome.Saved(ConfirmationResult(it, alreadyCommitted = true)) }
            store.checkpoint(id)?.takeIf { it.controls == confirm.controls && it.checkpoint.attempt.state == AttemptState.REVIEW_READY }
        } catch (integrity: InvalidRouteEvidence) {
            return SessionOutcome.Inspect(integrity.message.orEmpty())
        } catch (unavailable: SQLiteException) {
            if (unavailable.requiresInspection()) return SessionOutcome.Inspect(unavailable.message.orEmpty())
            null
        }
        return SessionOutcome.Retry("Local storage is unavailable. Retry this command.", review)
    }
}

private fun SQLiteException.requiresInspection(): Boolean =
    this is SQLiteDatabaseCorruptException || this is SQLiteConstraintException || this is SQLiteDatatypeMismatchException

private fun SessionCommand.attemptId(): AttemptId? = when (this) {
    is SessionCommand.RestoreAttempt -> attemptId
    is SessionCommand.Control -> controls.target.attemptId
    is SessionCommand.OpenReview -> controls.target.attemptId
    is SessionCommand.Confirm -> controls.target.attemptId
    is SessionCommand.Interrupt -> attemptId
    else -> null
}
