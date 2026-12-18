package za.route.session

import android.content.Context
import android.database.sqlite.SQLiteDiskIOException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import za.route.Entry
import za.route.Journal
import za.route.Move
import za.route.Plan
import za.route.Session
import za.route.Slot
import za.route.Variant
import za.route.data.ConfirmationResult
import za.route.data.RouteDatabase
import za.route.data.RouteRepository
import za.route.data.SessionControls
import za.route.data.SessionRejection
import za.route.data.SessionStore
import za.route.data.StoredCheckpoint
import za.route.data.controls
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyInventory
import za.route.data.migration.LegacyRecoveryAction
import za.route.domain.AttemptState
import za.route.domain.AttemptId
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.OccurrenceTemplate
import za.route.domain.RoutineDefinition
import za.route.domain.VariantDefinition
import za.route.domain.VariantVersionId
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.SuspensionEnd
import za.route.domain.timer.SuspensionReason
import za.route.domain.timer.TimerReading

@RunWith(AndroidJUnit4::class)
class RouteSessionCoordinatorRoomTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "coordinator-${UUID.randomUUID()}.db"
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var db: RouteDatabase
    private lateinit var repo: RouteRepository
    private lateinit var coordinator: RouteSessionCoordinator
    @Volatile private var reading = TimerReading(NOON, MonotonicReading("epoch", 0))

    @Before fun open() {
        db = Room.databaseBuilder(context, RouteDatabase::class.java, file).build()
        repo = RouteRepository(db) { reading.wallMillis }
        coordinator = create(repo)
    }

    @After fun cleanUp() {
        scope.cancel()
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun reopenCountdownExerciseAndRestKeepsOnlyPersistedPrefixes() = runBlocking<Unit> {
        var state = start(materialize())
        listOf(IntervalKind.COUNTDOWN, IntervalKind.EXERCISE, IntervalKind.REST).forEachIndexed { index, kind ->
            state = control(state, TimerInput.Present)
            elapse(173)
            state = control(state, TimerInput.Tick)
            assertEquals(kind, state.checkpoint.interval?.kind)
            val before = state
            elapse(20_000, epoch = if (index == 1) "reboot" else checkNotNull(reading.monotonic).epoch)
            reopen()
            rejects(SessionRejection.STALE_COMMAND, send(SessionCommand.Control(before.controls, TimerInput.Tick)))
            state = restored(before)
            assertEquals(173L, state.checkpoint.interval?.accountedMillis)
            assertEquals(SuspensionReason.CHECKPOINT_RECOVERY, state.checkpoint.suspension?.reason)
            val resumed = control(state, TimerInput.Resume)
            assertFalse(checkNotNull(resumed.checkpoint.interval).presented)
            elapse(12_000)
            state = control(resumed, TimerInput.Tick)
            assertEquals(173L, state.checkpoint.interval?.accountedMillis)
            state = finishInterval(state)
            assertEquals(kind, state.checkpoint.results.last().interval.kind)
        }
    }

    @Test fun reopenAwaitingPresentationPausedInterruptedAndReview() = runBlocking<Unit> {
        val started = start(materialize())
        reopen()
        var state = restored(started)
        assertEquals(0L, state.checkpoint.interval?.accountedMillis)
        assertNull(state.checkpoint.interval?.firstPresentedAtWallMillis)
        state = control(control(state, TimerInput.Resume), TimerInput.Present)
        elapse(100)
        state = control(state, TimerInput.Pause)
        elapse(77)
        state = control(state, TimerInput.Tick)
        reopen()
        state = restored(state)
        val pause = state.checkpoint.suspensionResults.last()
        assertEquals(SuspensionReason.USER_PAUSE, pause.suspension.reason)
        assertEquals(SuspensionEnd.RECOVERED, pause.end)
        assertEquals(77L, pause.suspension.accountedPauseMillis)
        assertFalse(pause.fullPauseDurationKnown)
        state = control(control(state, TimerInput.Resume), TimerInput.Present)
        elapse(50)
        state = updated(send(SessionCommand.Interrupt(state.checkpoint.attempt.id)))
        assertEquals(SuspensionReason.LIFECYCLE, state.checkpoint.suspension?.reason)
        reopen()
        state = restored(state)
        assertEquals(SuspensionReason.LIFECYCLE, state.checkpoint.suspensionResults.last().suspension.reason)
        assertEquals(150L, state.checkpoint.interval?.accountedMillis)
        state = review(control(state, TimerInput.Resume))
        reopen()
        assertEquals(state, restored(state))
        assertEquals(state, (send(SessionCommand.OpenReview(state.controls)) as SessionOutcome.ReviewReady).review)
        assertNull(repo.committedCompletion(state.checkpoint.attempt.id))
    }

    @Test fun lifecycleDepartureTargetsAttemptAcrossBoundaryAndStaleStorageCannotReplaceProgress() = runBlocking<Unit> {
        val id = materialize()
        val active = control(start(id), TimerInput.Present)
        elapse(50)
        val advanced = repo.advance(active.version, active.checkpoint.target, GuidedAction.Tick, reading)
        assertEquals(active.checkpoint.target, advanced.checkpoint.target)
        val rejected = send(SessionCommand.Control(active.controls, TimerInput.Tick)) as SessionOutcome.Rejected
        assertEquals(SessionRejection.STALE_COMMAND, rejected.reason)
        assertEquals(advanced, rejected.latest)
        elapse(2_950)
        val tick = coordinator.dispatch(SessionCommand.Control(advanced.controls, TimerInput.Tick))
        val depart = coordinator.dispatch(SessionCommand.Interrupt(active.checkpoint.attempt.id))
        val pending = updated(tick.result.await())
        val interrupted = updated(depart.result.await())
        assertEquals(IntervalKind.EXERCISE, pending.checkpoint.interval?.kind)
        assertEquals(AttemptState.INTERRUPTED, interrupted.checkpoint.attempt.state)
        rejects(SessionRejection.STALE_COMMAND, send(SessionCommand.Control(pending.controls, TimerInput.Present)))
        elapse(9_000)
        assertEquals(0L, control(interrupted, TimerInput.Tick).checkpoint.interval?.accountedMillis)
        val running = control(control(interrupted, TimerInput.Resume), TimerInput.Present)
        elapse(checkNotNull(running.checkpoint.interval).remainingMillis)
        val atDeadline = updated(send(SessionCommand.Interrupt(running.checkpoint.attempt.id)))
        assertEquals(1L, atDeadline.checkpoint.suspension?.intervalId?.ordinal)
        assertEquals(IntervalKind.REST, atDeadline.checkpoint.interval?.kind)
    }

    @Test fun failedDepartureFencesCommandsUntilItsOriginalReadingCanBePersisted() = runBlocking<Unit> {
        val active = control(start(materialize()), TimerInput.Present)
        val id = active.checkpoint.attempt.id
        var fails = true
        val wrapped = object : SessionStore by repo {
            override suspend fun interrupt(attemptId: AttemptId, reading: TimerReading): StoredCheckpoint {
                if (fails) throw SQLiteDiskIOException("injected interruption failure")
                return repo.interrupt(attemptId, reading)
            }
        }
        coordinator = create(wrapped)
        // Establish this simulated owner's recovery, then run the restored interval.
        val prepared = control(control(restored(active), TimerInput.Resume), TimerInput.Present)
        elapse(100)
        assertTrue(send(SessionCommand.Interrupt(id)) is SessionOutcome.Retry)
        elapse(5_000)
        assertTrue(send(SessionCommand.Control(prepared.controls, TimerInput.Tick)) is SessionOutcome.Retry)
        fails = false
        rejects(SessionRejection.STALE_COMMAND, send(SessionCommand.Control(prepared.controls, TimerInput.Tick)))
        val state = restored(active)
        assertEquals(100L, state.checkpoint.interval?.accountedMillis)
        assertEquals(SuspensionReason.LIFECYCLE, state.checkpoint.suspension?.reason)
    }

    @Test fun twoCoordinatorsAndRepeatedConfirmationReturnTheOriginalEvidence() = runBlocking<Unit> {
        val morning = materialize()
        val afternoon = materialize(ExerciseSeed.afternoon)
        val state = review(start(morning))
        rejects(SessionRejection.ANOTHER_ATTEMPT_ACTIVE, send(SessionCommand.Start(afternoon, ExerciseSeed.standard)))
        val activeRead = CompletableDeferred<StoredCheckpoint?>()
        val resumePreparation = CompletableDeferred<Unit>()
        val second = create(object : SessionStore by repo {
            override suspend fun activeCheckpoint(): StoredCheckpoint? {
                val active = repo.activeCheckpoint()
                activeRead.complete(active)
                resumePreparation.await()
                return active
            }
        })
        val overlapping = second.dispatch(SessionCommand.Confirm(state.controls, 7))
        assertEquals(state, withTimeout(10_000) { activeRead.await() })
        val first = (send(SessionCommand.Confirm(state.controls, 4)) as SessionOutcome.Saved).confirmation
        assertFalse(first.alreadyCommitted)
        assertEquals(4, first.saved.effort)
        resumePreparation.complete(Unit)
        val outcome = withTimeout(10_000) { overlapping.result.await() }
        val rejection = outcome as? SessionOutcome.Rejected
        assertTrue("Expected Saved, got ${outcome::class.simpleName}: ${rejection?.reason}: ${rejection?.detail}",
            outcome is SessionOutcome.Saved)
        val repeated = (outcome as SessionOutcome.Saved).confirmation
        assertEquals(first.copy(alreadyCommitted = true), repeated)
        assertEquals(ConfirmationStatus.Committed(repeated), overlapping.confirmation?.value)
        val final = checkNotNull(repo.checkpoint(state.checkpoint.attempt.id))
        assertEquals(state.checkpoint.results, final.checkpoint.results)
        assertEquals(OccurrenceOutcome.OPEN, repo.occurrence(afternoon)?.outcome)
        reopen()
        shiftWall(DAY_MILLIS)
        val saved = send(SessionCommand.RestoreAttempt(state.checkpoint.attempt.id)) as SessionOutcome.Saved
        assertEquals(first.saved, saved.confirmation.saved)
        val replay = send(SessionCommand.Confirm(state.controls.copy(storageVersion = 0), 10)) as SessionOutcome.Saved
        assertEquals(saved, replay)
        assertEquals(final, repo.checkpoint(state.checkpoint.attempt.id))
        assertEquals(1, count("completions"))
    }

    @Test fun failureBeforeCommitKeepsReviewAndLostAcknowledgementResolvesAfterReopen() = runBlocking<Unit> {
        val state = review(start(materialize()))
        val unavailable = RouteRepository(db) { throw SQLiteDiskIOException("injected failure in Room confirmation") }
        coordinator = create(object : SessionStore by repo {
            override suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?) =
                unavailable.confirmReview(controls, requestedAt, effort)
        })
        val failed = coordinator.dispatch(SessionCommand.Confirm(state.controls))
        val retry = failed.result.await() as SessionOutcome.Retry
        assertEquals(state, retry.review)
        assertEquals(ConfirmationStatus.FailedRecoverable(retry), failed.confirmation?.value)
        assertEquals(0, count("completions"))
        reopen()
        assertEquals(state, restored(state))

        val committed = CompletableDeferred<ConfirmationResult>()
        val blockDelivery = CompletableDeferred<Unit>()
        coordinator = create(object : SessionStore by repo {
            override suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?): ConfirmationResult {
                val result = repo.confirmReview(controls, requestedAt, effort)
                committed.complete(result)
                blockDelivery.await()
                return result
            }
        })
        val lost = coordinator.dispatch(SessionCommand.Confirm(state.controls, 8))
        val original = committed.await()
        assertEquals(ConfirmationStatus.TransactionPending, lost.confirmation?.value)
        reopen() // Cancels the old owner while the committed response is withheld.
        val recovered = send(SessionCommand.Confirm(state.controls, 2)) as SessionOutcome.Saved
        assertTrue(recovered.confirmation.alreadyCommitted)
        assertEquals(original.saved, recovered.confirmation.saved)
        assertEquals(8, recovered.confirmation.saved.effort)
        assertEquals(1, count("completions"))
        assertTrue(lost.result.isCancelled)
    }

    @Test fun transactionAbortAfterInsertsIsAnInspectionFailureAndRollsBackReview() = runBlocking<Unit> {
        val state = review(start(materialize()))
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER failed_confirmation AFTER INSERT ON completions
            BEGIN SELECT RAISE(ABORT, 'fixture constraint'); END
        """.trimIndent())
        assertTrue(send(SessionCommand.Confirm(state.controls)) is SessionOutcome.Inspect)
        reopen()
        assertEquals(state, restored(state))
        assertEquals(0, count("completions"))
        assertEquals(OccurrenceOutcome.OPEN, repo.occurrence(state.checkpoint.attempt.occurrenceId)?.outcome)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER failed_confirmation")
        assertTrue(send(SessionCommand.Confirm(state.controls)) is SessionOutcome.Saved)
    }

    @Test fun midnightExpiresRunningAndOlderOpenOccurrencesWithoutFillingMissingDates() = runBlocking<Unit> {
        val older = materialize(at = NOON - 3 * DAY_MILLIS)
        val morning = materialize()
        val afternoon = materialize(ExerciseSeed.afternoon)
        val active = control(start(morning), TimerInput.Present)
        elapse(100)
        val saved = control(active, TimerInput.Tick)
        reading = reading.copy(wallMillis = MIDNIGHT - 1)
        assertEquals(OccurrenceOutcome.OPEN, repo.occurrence(morning)?.outcome)
        assertEquals(AttemptState.RUNNING_WORK, restored(saved).checkpoint.attempt.state)
        reading = reading.copy(wallMillis = MIDNIGHT)
        val expired = send(SessionCommand.ReconcileDay) as SessionOutcome.Reconciled
        assertEquals(setOf(morning, afternoon), expired.missed.map { it.id }.toSet())
        assertEquals(OccurrenceOutcome.MISSED, repo.occurrence(older)?.outcome)
        val terminal = checkNotNull(repo.checkpoint(saved.checkpoint.attempt.id))
        assertEquals(AttemptState.EXPIRED, terminal.checkpoint.attempt.state)
        assertEquals(100L, terminal.checkpoint.interval?.accountedMillis)
        reading = reading.copy(wallMillis = MIDNIGHT + 1)
        assertTrue((send(SessionCommand.ReconcileDay) as SessionOutcome.Reconciled).missed.isEmpty())
        val current = (send(SessionCommand.Materialize(ExerciseSeed.morning.id)) as SessionOutcome.Materialized).occurrence.id
        assertNotEquals(current, morning)
        assertEquals(4, count("occurrences"))
        reading = reading.copy(wallMillis = MIDNIGHT - 1)
        rejects(SessionRejection.EXPIRED_OCCURRENCE, send(SessionCommand.Start(morning, ExerciseSeed.standard)))
        assertEquals(0, count("completions"))
    }

    @Test fun pendingReviewConfirmationLosesToExpiryEvenWhenCapturedBeforeMidnight() = runBlocking<Unit> {
        val id = materialize()
        val state = review(start(id))
        val pending = CompletableDeferred<Unit>()
        val continueConfirmation = CompletableDeferred<Unit>()
        coordinator = create(object : SessionStore by repo {
            override suspend fun confirmReview(controls: SessionControls, requestedAt: Long, effort: Int?): ConfirmationResult {
                pending.complete(Unit)
                continueConfirmation.await()
                return repo.confirmReview(controls, requestedAt, effort)
            }
        })
        reading = reading.copy(wallMillis = MIDNIGHT - 1)
        val submit = coordinator.dispatch(SessionCommand.Confirm(state.controls))
        pending.await()
        reading = reading.copy(wallMillis = MIDNIGHT)
        assertEquals(listOf(id), repo.reconcileExpired(MIDNIGHT).map { it.id })
        continueConfirmation.complete(Unit)
        rejects(SessionRejection.EXPIRED_OCCURRENCE, submit.result.await())
        reading = reading.copy(wallMillis = MIDNIGHT - 1)
        rejects(SessionRejection.EXPIRED_OCCURRENCE, send(SessionCommand.Confirm(state.controls)))
        val expired = checkNotNull(repo.checkpoint(state.checkpoint.attempt.id))
        assertEquals(AttemptState.EXPIRED, expired.checkpoint.attempt.state)
        assertEquals(state.checkpoint.results, expired.checkpoint.results)
        assertEquals(0, count("completions"))
    }

    @Test fun abandonmentRetriesAndTerminalOutcomesRemainIndependentAfterRollback() = runBlocking<Unit> {
        val morning = materialize()
        val afternoon = materialize(ExerciseSeed.afternoon)
        val started = start(morning)
        rejects(SessionRejection.INVALID_TRANSITION, send(SessionCommand.Confirm(started.controls)))
        val abandoned = control(started, TimerInput.Abandon)
        assertEquals(AttemptState.ABANDONED, abandoned.checkpoint.attempt.state)
        val second = start(morning)
        assertNotEquals(started.checkpoint.attempt.id, second.checkpoint.attempt.id)
        val pending = review(second)
        reading = reading.copy(wallMillis = MIDNIGHT - 1)
        assertTrue(send(SessionCommand.Confirm(pending.controls)) is SessionOutcome.Saved)
        assertTrue(send(SessionCommand.Override(afternoon)) is SessionOutcome.Overridden)
        reading = reading.copy(wallMillis = MIDNIGHT)
        assertTrue((send(SessionCommand.ReconcileDay) as SessionOutcome.Reconciled).missed.isEmpty())
        reading = reading.copy(wallMillis = MIDNIGHT - 1)
        rejects(SessionRejection.INVALID_TRANSITION, send(SessionCommand.Start(morning, ExerciseSeed.standard)))
        rejects(SessionRejection.INVALID_TRANSITION, send(SessionCommand.Start(afternoon, ExerciseSeed.standard)))
        assertEquals(1, count("completions"))
    }

    @Test fun importedTerminalHistoryBlocksWritesAndConflictsRequireInspection() = runBlocking<Unit> {
        val morning = materialize()
        val afternoon = materialize(ExerciseSeed.afternoon)
        val nativeReview = review(start(morning))
        val morningEntry = legacyEntry(Slot.Morning, NOON)
        replay(Journal(morning.serviceDate, entries = listOf(morningEntry), overrides = listOf(NOON + 1)))
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.Confirm(nativeReview.controls)))
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.Start(afternoon, ExerciseSeed.standard)))
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.Override(morning)))
        val overview = (send(SessionCommand.Restore) as SessionOutcome.Overview).session
        assertEquals(OccurrenceOutcome.COMPLETED, overview.occurrences.first { it.id == morning }.history.outcome)
        val effectiveAfternoon = overview.occurrences.first { it.id == afternoon }.history
        assertEquals(OccurrenceOutcome.OVERRIDDEN, effectiveAfternoon.outcome)
        assertNull(effectiveAfternoon.legacyCompletion)
        replay(Journal(morning.serviceDate, entries = listOf(legacyEntry(Slot.Morning, NOON + 500))))
        rejects(SessionRejection.UNRESOLVED_LEGACY, send(SessionCommand.Confirm(nativeReview.controls)))
        shiftWall(DAY_MILLIS)
        assertTrue((send(SessionCommand.ReconcileDay) as SessionOutcome.Reconciled).missed.isEmpty())
        assertEquals(AttemptState.EXPIRED, repo.checkpoint(nativeReview.checkpoint.attempt.id)?.checkpoint?.attempt?.state)
        assertEquals(0, count("completions"))
        assertEquals(0, count("prerequisite_bindings"))
    }

    @Test fun importedReviewIsInspectionOnlyAndExplicitPartialRestartUsesCurrentConfiguration() = runBlocking<Unit> {
        val day = JohannesburgDay.at(NOON)
        val edited = Plan(moves = listOf(Move("Edited", 4, true)), rest = 2, alarm = true, minute = 1020, buffer = 7)
        val prototype = Session(Slot.Morning, Variant.Standard, NOON, listOf(Move("Historic", 8)), 10, index = 1)
        replay(Journal(day, plan = edited, syncedDay = day), prototype)
        val morning = (send(SessionCommand.Materialize(ExerciseSeed.morning.id)) as SessionOutcome.Materialized).occurrence
        val initial = (send(SessionCommand.Restore) as SessionOutcome.Overview).session
        assertEquals(LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW, initial.importedSessions.single().action)
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.Start(morning.id, ExerciseSeed.standard)))
        val legacyFact = checkNotNull(initial.importedSessions.single().session)
        assertTrue(initial.importedSessions.single().canRestart)
        val reviewRestart = updated(send(SessionCommand.RestartImported(morning.id, ExerciseSeed.standard, legacyFact.id)))
        assertEquals(IntervalKind.COUNTDOWN, reviewRestart.checkpoint.interval?.kind)
        assertEquals(0L, reviewRestart.checkpoint.interval?.accountedMillis)
        assertTrue(reviewRestart.checkpoint.results.isEmpty())
        rejects(SessionRejection.INVALID_TRANSITION, send(SessionCommand.Confirm(reviewRestart.controls)))
        control(reviewRestart, TimerInput.Abandon)
        val retry = updated(send(SessionCommand.RestartImported(morning.id, ExerciseSeed.standard, legacyFact.id)))
        assertNotEquals(reviewRestart.checkpoint.attempt.id, retry.checkpoint.attempt.id)
        control(retry, TimerInput.Abandon)
        val stillImported = (send(SessionCommand.Restore) as SessionOutcome.Overview).session.importedSessions.single()
        assertEquals(legacyFact, stillImported.session)
        assertEquals(LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW, stillImported.action)
        replay(Journal(day, plan = edited.copy(moves = listOf(Move("New edit", 6, true)))),
            prototype.copy(index = 0, elapsed = 220))
        val latest = (send(SessionCommand.Restore) as SessionOutcome.Overview).session
        assertEquals(LegacyRecoveryAction.RESTART_FROM_BEGINNING, latest.importedSessions.single().action)
        assertEquals("New edit", latest.routine.variants.first().targets.single().name)
        assertEquals(1020, latest.schedule.afternoonMinute)
        assertEquals(7, latest.schedule.preparationMinutes)
        val fresh = updated(send(SessionCommand.RestartImported(
            morning.id, ExerciseSeed.standard, checkNotNull(latest.importedSessions.single().session).id,
        )))
        assertEquals("Edited", fresh.checkpoint.attempt.definition.targets.single().name)
        assertEquals(IntervalKind.COUNTDOWN, fresh.checkpoint.interval?.kind)
        assertEquals(0L, fresh.checkpoint.interval?.accountedMillis)
        assertTrue(fresh.checkpoint.results.isEmpty())
        assertTrue(fresh.checkpoint.suspensionResults.isEmpty())
        rejects(SessionRejection.ANOTHER_ATTEMPT_ACTIVE, send(SessionCommand.RestartImported(
            morning.id, ExerciseSeed.standard, checkNotNull(latest.importedSessions.single().session).id,
        )))
        val nativeReview = review(fresh)
        val saved = send(SessionCommand.Confirm(nativeReview.controls)) as SessionOutcome.Saved
        assertEquals(fresh.checkpoint.attempt.id, saved.confirmation.saved.completion.attemptId)
        assertTrue(nativeReview.checkpoint.results.isNotEmpty())
        assertEquals(1, count("completions"))
        assertNull(morning.snapshot?.template?.binding)
        assertEquals(0, count("prerequisite_bindings"))
        assertEquals(0, count("sqlite_master WHERE name LIKE '%receipt%'"))
    }

    @Test fun importedReviewRestartCompletesFreshGuidedRoutineDurably() = runBlocking<Unit> {
        val day = JohannesburgDay.at(NOON)
        val prototype = Session(Slot.Morning, Variant.Standard, NOON, listOf(Move("Historic", 8)), 10, index = 1)
        replay(Journal(day), prototype)
        val id = materialize()
        val imported = (send(SessionCommand.Restore) as SessionOutcome.Overview).session.importedSessions.single()
        assertEquals(LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW, imported.action)
        assertTrue(imported.canRestart)
        val fresh = updated(send(SessionCommand.RestartImported(id, ExerciseSeed.standard, checkNotNull(imported.session).id)))
        assertEquals(IntervalKind.COUNTDOWN, fresh.checkpoint.interval?.kind)
        assertEquals(0L, fresh.checkpoint.interval?.accountedMillis)
        assertTrue(fresh.checkpoint.results.isEmpty())
        assertTrue(fresh.checkpoint.suspensionResults.isEmpty())
        assertEquals(0, count("completions"))

        val guidedReview = review(fresh)
        assertEquals(2, guidedReview.checkpoint.results.count { it.interval.kind == IntervalKind.EXERCISE })
        val saved = send(SessionCommand.Confirm(guidedReview.controls)) as SessionOutcome.Saved
        assertEquals(fresh.checkpoint.attempt.id, saved.confirmation.saved.completion.attemptId)
        reopen()
        val restored = send(SessionCommand.RestoreAttempt(fresh.checkpoint.attempt.id)) as SessionOutcome.Saved
        assertEquals(saved.confirmation.saved, restored.confirmation.saved)
        assertEquals(guidedReview.checkpoint.results, checkNotNull(repo.checkpoint(fresh.checkpoint.attempt.id)).checkpoint.results)
        assertEquals(1, count("completions"))
        assertEquals(0, count("prerequisite_bindings"))
    }

    @Test fun importedReviewRestartRejectsStaleVariantConflictsAndTerminalOutcomes() = runBlocking<Unit> {
        val day = JohannesburgDay.at(NOON)
        val prototype = Session(Slot.Morning, Variant.Standard, NOON, listOf(Move("Historic", 8)), 10, index = 1)
        replay(Journal(day), prototype)
        val id = materialize()
        val first = (send(SessionCommand.Restore) as SessionOutcome.Overview).session.importedSessions.single()
        val fact = checkNotNull(first.session).id
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.RestartImported(id, ExerciseSeed.standard, "stale")))
        rejects(SessionRejection.INVALID_TRANSITION, send(SessionCommand.RestartImported(id, za.route.domain.VariantId("not-approved"), fact)))
        val replacement = prototype.copy(moves = listOf(Move("Different target", 9)))
        replay(Journal(day), replacement)
        val replacementRecovery = (send(SessionCommand.Restore) as SessionOutcome.Overview).session.importedSessions.single()
        assertEquals(LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW, replacementRecovery.action)
        assertTrue(replacementRecovery.canRestart)
        val current = checkNotNull(replacementRecovery.session).id
        assertNotEquals(fact, current)
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.RestartImported(id, ExerciseSeed.standard, fact)))
        replay(Journal(day, entries = listOf(legacyEntry(Slot.Morning, NOON), legacyEntry(Slot.Morning, NOON + 400))), replacement)
        rejects(SessionRejection.UNRESOLVED_LEGACY, send(SessionCommand.RestartImported(id, ExerciseSeed.standard, current)))
    }

    @Test fun importedReviewRestartRejectsTerminalOutcome() = runBlocking<Unit> {
        val day = JohannesburgDay.at(NOON)
        val prototype = Session(Slot.Morning, Variant.Standard, NOON, listOf(Move("Historic", 8)), 10, index = 1)
        replay(Journal(day), prototype)
        val id = materialize()
        val fact = checkNotNull((send(SessionCommand.Restore) as SessionOutcome.Overview).session.importedSessions.single().session).id
        replay(Journal(day, entries = listOf(legacyEntry(Slot.Morning, NOON))), prototype)
        rejects(SessionRejection.INELIGIBLE_LEGACY, send(SessionCommand.RestartImported(id, ExerciseSeed.standard, fact)))
    }

    @Test fun importedReviewRestartRejectsExpiredOccurrence() = runBlocking<Unit> {
        val day = JohannesburgDay.at(NOON)
        val prototype = Session(Slot.Morning, Variant.Standard, NOON, listOf(Move("Historic", 8)), 10, index = 1)
        replay(Journal(day), prototype)
        val id = materialize()
        val fact = checkNotNull((send(SessionCommand.Restore) as SessionOutcome.Overview).session.importedSessions.single().session).id
        shiftWall(DAY_MILLIS)
        rejects(SessionRejection.EXPIRED_OCCURRENCE, send(SessionCommand.RestartImported(id, ExerciseSeed.standard, fact)))
    }

    @Test fun nativeCompletionRemainsAuthoritativeWhenLegacyClaimsArriveLater() = runBlocking<Unit> {
        val id = materialize()
        val review = review(start(id))
        val confirmed = send(SessionCommand.Confirm(review.controls, 6)) as SessionOutcome.Saved
        replay(Journal(id.serviceDate, entries = listOf(legacyEntry(Slot.Morning, NOON), legacyEntry(Slot.Morning, NOON + 400))))
        val overview = (send(SessionCommand.Restore) as SessionOutcome.Overview).session
        val history = overview.occurrences.first { it.id == id }.history
        assertEquals(OccurrenceOutcome.COMPLETED, history.outcome)
        assertNotNull(history.conflict)
        assertNull(history.legacyCompletion)
        assertEquals(confirmed.confirmation.saved.completion.id.value, history.guidedCompletion?.id)
        val repeated = send(SessionCommand.Confirm(review.controls)) as SessionOutcome.Saved
        assertEquals(confirmed.confirmation.saved, repeated.confirmation.saved)
        assertEquals(1, count("completions"))
    }

    private fun create(store: SessionStore) = RouteSessionCoordinator(store, { reading }, scope)

    private suspend fun reopen() {
        val job = scope.coroutineContext[kotlinx.coroutines.Job]!!
        scope.cancel()
        job.join()
        db.close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        open()
    }

    private suspend fun send(command: SessionCommand) = coordinator.dispatch(command).result.await()

    private suspend fun materialize(template: OccurrenceTemplate = ExerciseSeed.morning, at: Long = NOON): OccurrenceId {
        val seed = ExerciseSeed.routine
        val variant = VariantDefinition(ExerciseSeed.standard, VariantVersionId("coordinator-fixture"), "Test",
            seed.variants.first().targets.take(2).map { it.copy(seconds = 1) }, restSeconds = 1)
        return repo.materialize(ExerciseSeed.habit, template,
            RoutineDefinition(seed.id, seed.habitId, seed.name, listOf(variant)), at).id
    }

    private suspend fun start(id: OccurrenceId) = updated(send(SessionCommand.Start(id, ExerciseSeed.standard)))
    private suspend fun restored(state: StoredCheckpoint) =
        updated(send(SessionCommand.RestoreAttempt(state.checkpoint.attempt.id)))
    private suspend fun control(state: StoredCheckpoint, input: TimerInput) =
        updated(send(SessionCommand.Control(state.controls, input)))

    private suspend fun finishInterval(state: StoredCheckpoint): StoredCheckpoint {
        val presented = if (state.checkpoint.interval?.presented == true) state else control(state, TimerInput.Present)
        elapse(checkNotNull(presented.checkpoint.interval).remainingMillis)
        return control(presented, TimerInput.Tick)
    }

    private suspend fun review(start: StoredCheckpoint): StoredCheckpoint {
        var state = start
        while (state.checkpoint.interval != null) state = finishInterval(state)
        assertEquals(AttemptState.REVIEW_READY, state.checkpoint.attempt.state)
        return state
    }

    private fun updated(outcome: SessionOutcome): StoredCheckpoint = when (outcome) {
        is SessionOutcome.Updated -> outcome.state
        is SessionOutcome.ReviewReady -> outcome.review
        else -> error("Expected updated checkpoint, got $outcome")
    }

    private fun rejects(reason: SessionRejection, outcome: SessionOutcome) {
        assertTrue("Expected rejection, got $outcome", outcome is SessionOutcome.Rejected)
        assertEquals(reason, (outcome as SessionOutcome.Rejected).reason)
    }

    private fun elapse(millis: Long, epoch: String = checkNotNull(reading.monotonic).epoch) {
        val previous = checkNotNull(reading.monotonic)
        reading = TimerReading(reading.wallMillis + millis,
            MonotonicReading(epoch, if (epoch == previous.epoch) previous.millis + millis else 0))
    }

    private fun shiftWall(millis: Long) {
        reading = reading.copy(wallMillis = reading.wallMillis + millis)
    }

    private suspend fun count(table: String) = db.withTransaction {
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
    }

    private suspend fun replay(journal: Journal, session: Session? = null) {
        val values = mutableMapOf("journal" to Json.encodeToString(journal))
        if (session != null) values["session"] = Json.encodeToString(session)
        LegacyImporter(db).replay(LegacyInventory(values))
    }

    private fun legacyEntry(slot: Slot, at: Long) =
        Entry(Session(slot, Variant.Standard, at, listOf(Move("Historical", 1)), 0, index = 1), at + 1_000, 4, null)

    private companion object {
        const val NOON = 1901448000000L
        const val MIDNIGHT = 1901484000000L
        const val DAY_MILLIS = 86_400_000L
    }
}
