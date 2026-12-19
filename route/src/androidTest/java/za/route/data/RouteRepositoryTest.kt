package za.route.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import za.route.Entry
import za.route.Journal
import za.route.Move
import za.route.Session
import za.route.Slot
import za.route.Variant
import za.route.data.migration.LegacyDisposition
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyInventory
import za.route.data.migration.occurrence
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.BindingId
import za.route.domain.CompletionId
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.OccurrenceTemplate
import za.route.domain.PrerequisiteBinding
import za.route.domain.RoutineDefinition
import za.route.domain.RoutineId
import za.route.domain.VariantDefinition
import za.route.domain.VariantVersionId
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.IntervalOutcome
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.SuspensionReason
import za.route.domain.timer.TimerReading

@RunWith(AndroidJUnit4::class)
class RouteRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "route-room-test-${UUID.randomUUID()}.db"
    private lateinit var db: RouteDatabase
    private lateinit var repository: RouteRepository
    private var now = wall

    @get:Rule
    val schema = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RouteDatabase::class.java)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, RouteDatabase::class.java).build()
        repository = RouteRepository(db) { now }
    }

    @After fun tearDown() {
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun materializationDeduplicatesAndVersionsStayImmutable() = runBlocking<Unit> {
        val binding = PrerequisiteBinding(BindingId("recorded-binding"), "test-key", ExerciseSeed.morning.id)
        val morningTemplate = ExerciseSeed.morning.copy(binding = binding)
        val first = materialize(morningTemplate)
        val afternoon = materialize(ExerciseSeed.afternoon)
        assertNull(afternoon.template.binding)
        val updated = definition(version = "version-two", seconds = 9)
        val edit = morningTemplate.copy(name = "Renamed", minuteOfDay = 720, binding = null)
        assertEquals(first.template, materialize(edit, updated).template)
        val conflict = definition(seconds = 9)
        rejects<IllegalArgumentException> { repository.registerDefinitions(ExerciseSeed.habit, conflict) }
        val otherRoutine = RoutineDefinition(RoutineId("another-routine"), routine.habitId, routine.name, routine.variants)
        rejects<IllegalArgumentException> { repository.registerDefinitions(ExerciseSeed.habit, otherRoutine) }
        repository.registerDefinitions(ExerciseSeed.habit, updated)
        assertEquals(2, repository.occurrencesOn(first.id.serviceDate).count { it.outcome == OccurrenceOutcome.OPEN })
        now += dayMillis
        val next = materialize(edit, updated)
        assertEquals(updated.variants.single(), next.routine.variants.single())
        assertEquals(720, next.template.minuteOfDay)
        val original = checkNotNull(repository.occurrence(first.id))
        assertEquals(first.template, original.template)
        assertEquals(routine.variants.single(), original.routine.variants.single())
    }

    @Test fun editedConfigurationPersistsWithoutChangingExistingSnapshots() = runBlocking<Unit> {
        val first = repository.materializeToday(ExerciseSeed.morning.id, TimerReading(now, null)).snapshot!!
        val draft = ConfigurationDraft(listOf(DraftExercise(null, "Edited", 42, true)), 15, false, 900, 10)
        repository.saveConfiguration(draft)
        assertEquals("Edited", repository.overview().routine.variants.first().targets.first().name)
        assertEquals(first.routine.variants, repository.occurrence(first.id)?.routine?.variants)
        now += dayMillis
        val next = repository.materializeToday(ExerciseSeed.morning.id, TimerReading(now, null)).snapshot!!
        assertEquals("Edited", next.routine.variants.first().targets.first().name)
        assertEquals(first.routine.variants, repository.occurrence(first.id)?.routine?.variants)
    }

    @Test fun foreignKeysRejectCrossOccurrenceAttemptsBindingsAndCompletions() = runBlocking<Unit> {
        val binding = PrerequisiteBinding(BindingId("binding-a"), "scope-a", ExerciseSeed.morning.id)
        val morning = materialize(ExerciseSeed.morning.copy(binding = binding))
        val afternoon = materialize(ExerciseSeed.afternoon, definition(version = "afternoon-only"))
        val active = start(morning.id)
        val id = active.state.checkpoint.attempt.id.value
        rejects<SQLiteConstraintException> {
            db.withTransaction {
                db.ledger().insert(AttemptRow("orphan", morning.id.templateId.value, morning.id.serviceDate,
                    "afternoon-only", AttemptState.ABANDONED, null))
            }
        }
        rejects<SQLiteConstraintException> {
            db.withTransaction {
                db.ledger().insert(CompletionRow("wrong-occurrence", afternoon.id.templateId.value, afternoon.id.serviceDate,
                    id, now, now, null))
            }
        }
        rejects<SQLiteConstraintException> {
            db.withTransaction {
                val afternoonRow = checkNotNull(db.ledger().occurrence(afternoon.id.templateId.value, afternoon.id.serviceDate))
                db.ledger().insert(afternoonRow.copy(serviceDate = "2030-04-05", bindingId = binding.id.value))
            }
        }
        rejects<SQLiteConstraintException> {
            db.withTransaction {
                val existing = checkNotNull(db.ledger().attempt(id))
                db.ledger().insert(existing.copy(id = "second-slot-claim"))
            }
        }
        assertEquals(active.state, repository.activeCheckpoint())
    }

    @Test fun competingStartsSameDayRetryAndIndependentCompletion() = runBlocking<Unit> {
        val morning = materialize(ExerciseSeed.morning)
        val afternoon = materialize(ExerciseSeed.afternoon)
        val starts = listOf(morning, afternoon).map { occurrence ->
            async(Dispatchers.Default) { runCatching { start(occurrence.id) } }
        }.awaitAll()
        assertEquals(1, starts.count { it.isSuccess })
        val first = starts.single { it.isSuccess }.getOrThrow()
        val firstId = first.state.checkpoint.attempt.id
        first.send(GuidedAction.Abandon)
        assertEquals(AttemptState.ABANDONED, first.state.checkpoint.attempt.state)
        val retry = start(first.state.checkpoint.attempt.occurrenceId)
        assertNotEquals(firstId, retry.state.checkpoint.attempt.id)
        retry.finishAll()
        val confirmed = retry.confirm()
        val other = if (confirmed.completion.occurrenceId == morning.id) afternoon.id else morning.id
        assertEquals(OccurrenceOutcome.OPEN, repository.occurrence(other)?.outcome)
        val independent = start(other)
        independent.finishAll()
        assertNotEquals(confirmed.completion.id, independent.confirm().completion.id)
        assertTrue(repository.occurrencesOn(morning.id.serviceDate).all { it.outcome == OccurrenceOutcome.COMPLETED })
    }

    @Test fun ticksWithEqualControlRevisionCannotOverwriteNewerEvidence() = runBlocking<Unit> {
        val run = start(materialize(ExerciseSeed.morning).id)
        run.send(GuidedAction.Present)
        run.send(GuidedAction.Tick, 200)
        val older = run.state
        val oldReading = run.reading
        run.send(GuidedAction.Tick, 100)
        assertEquals(older.checkpoint.target, run.state.checkpoint.target)
        assertEquals(older.version + 1, run.state.version)
        rejects<StaleCheckpoint> {
            repository.advance(older.version, older.checkpoint.target, GuidedAction.Tick, oldReading)
        }
        assertEquals(300L, repository.activeCheckpoint()?.checkpoint?.interval?.accountedMillis)
        assertEquals(run.state, repository.activeCheckpoint())
    }

    @Test fun reopenRestRecoverResumeAndPersistPausePrefix() = runBlocking<Unit> {
        openFile()
        val run = start(materialize(ExerciseSeed.morning).id)
        run.finishInterval()
        assertFalse(checkNotNull(run.state.checkpoint.interval).presented)
        run.send(GuidedAction.Present)
        run.send(GuidedAction.Extend(130), 200)
        reopenAndCompare(run)
        run.send(GuidedAction.Pause, 120)
        run.send(GuidedAction.Tick, 220)
        reopenAndCompare(run)
        run.send(GuidedAction.Recover, 900)
        val paused = run.state.checkpoint.suspensionResults.single()
        assertEquals(220L, paused.suspension.accountedPauseMillis)
        assertFalse(paused.fullPauseDurationKnown)
        assertNull(run.state.checkpoint.suspension?.accountedPauseMillis)
        run.send(GuidedAction.Resume)
        run.finishInterval()
        run.send(GuidedAction.Present)
        run.send(GuidedAction.Tick, 210)
        assertEquals(IntervalKind.REST, run.state.checkpoint.interval?.kind)
        reopenAndCompare(run)
        run.send(GuidedAction.Recover, 20_000, epoch = "after-reboot")
        assertEquals(210L, run.state.checkpoint.interval?.accountedMillis)
        run.send(GuidedAction.Resume)
        run.send(GuidedAction.Present)
        run.send(GuidedAction.SkipRest, 10)
        assertEquals(IntervalOutcome.SKIPPED, run.state.checkpoint.results.last().outcome)
        assertEquals(220L, run.state.checkpoint.results.last().interval.accountedMillis)
        run.finishAll()
        reopenAndCompare(run)
        run.send(GuidedAction.Recover)
        assertEquals(AttemptState.REVIEW_READY, run.state.checkpoint.attempt.state)
    }

    @Test fun boundarySuspensionRetainsOutgoingOriginWithAndWithoutStructuralRest() = runBlocking<Unit> {
        listOf(1, 0).forEachIndexed { index, rest ->
            val template = if (index == 0) ExerciseSeed.morning else ExerciseSeed.afternoon
            val occurrence = materialize(template, definition(version = "rest-$rest", rest = rest))
            val run = start(occurrence.id)
            run.finishInterval()
            run.send(GuidedAction.Present)
            run.send(GuidedAction.Interrupt, 1_000)
            val restored = checkNotNull(repository.activeCheckpoint())
            assertEquals(run.state, restored)
            assertEquals(SuspensionReason.LIFECYCLE, restored.checkpoint.suspension?.reason)
            assertEquals(1L, restored.checkpoint.suspension?.intervalId?.ordinal)
            assertEquals(if (rest == 0) 3L else 2L, restored.checkpoint.interval?.id?.ordinal)
            if (rest == 0) assertEquals(IntervalOutcome.ZERO_DURATION, restored.checkpoint.results.last().outcome)
            run.send(GuidedAction.Resume)
            assertFalse(checkNotNull(run.state.checkpoint.interval).presented)
            run.send(GuidedAction.Abandon)
        }
    }

    @Test fun partialExpiryOverrideAndMissPreserveEvidenceWithoutCompletion() = runBlocking<Unit> {
        val morning = materialize(ExerciseSeed.morning)
        val afternoon = materialize(ExerciseSeed.afternoon)
        val run = start(morning.id)
        run.finishInterval()
        run.send(GuidedAction.Present)
        run.send(GuidedAction.Abandon, 320)
        assertEquals(run.state, repository.checkpoint(run.state.checkpoint.attempt.id))
        assertEquals(320L, run.state.checkpoint.interval?.accountedMillis)
        val retry = start(morning.id)
        retry.send(GuidedAction.Present)
        retry.send(GuidedAction.Pause, 130)
        repository.closeOccurrence(morning.id, OccurrenceOutcome.OVERRIDDEN)
        val expired = checkNotNull(repository.checkpoint(retry.state.checkpoint.attempt.id)).checkpoint
        assertEquals(AttemptState.EXPIRED, expired.attempt.state)
        assertEquals(130L, expired.interval?.accountedMillis)
        assertFalse(expired.suspensionResults.single().fullPauseDurationKnown)
        now += dayMillis
        val missed = repository.closeOccurrence(afternoon.id, OccurrenceOutcome.MISSED)
        assertEquals(OccurrenceOutcome.MISSED, missed.outcome)
        assertNull(repository.activeCheckpoint())
        assertNull(db.withTransaction { db.ledger().completionForOccurrence(morning.id.templateId.value, morning.id.serviceDate) })
    }

    @Test fun confirmationIsConcurrentIdempotentAndPersistsReviewEvidence() = runBlocking<Unit> {
        openFile()
        val run = start(materialize(ExerciseSeed.morning).id)
        rejects<IllegalStateException> { run.confirm() }
        run.finishAll()
        val review = run.state
        val confirmed = listOf("first", "second").map { id ->
            async(Dispatchers.Default) { run.confirm(CompletionId(id), effort = if (id == "first") 4 else 7) }
        }.awaitAll()
        assertEquals(confirmed[0], confirmed[1])
        val id = review.checkpoint.attempt.id
        val final = checkNotNull(repository.checkpoint(id))
        assertEquals(review.version + 1, final.version)
        assertEquals(AttemptState.SUBMITTED, final.checkpoint.attempt.state)
        assertEquals(review.checkpoint.results, final.checkpoint.results)
        assertNull(repository.activeCheckpoint())
        openFile()
        now += dayMillis
        assertEquals(confirmed[0], run.confirm(effort = 10))
        assertEquals(final, repository.checkpoint(id))
        rejects<SQLiteConstraintException> {
            db.withTransaction {
                val completion = checkNotNull(db.ledger().completion(id.value))
                db.ledger().insert(completion.copy(id = "direct-duplicate"))
            }
        }
    }

    @Test fun submissionAndExpiryUseCommittedDayAndTerminalAttemptCannotConfirm() = runBlocking<Unit> {
        val occurrence = materialize(ExerciseSeed.morning)
        val abandoned = start(occurrence.id)
        abandoned.send(GuidedAction.Abandon)
        val retry = start(occurrence.id)
        retry.finishAll()
        rejects<IllegalStateException> { abandoned.confirm() }
        now += dayMillis
        rejects<IllegalStateException> { retry.confirm() }
        assertEquals(retry.state, repository.activeCheckpoint())
        repository.closeOccurrence(occurrence.id, OccurrenceOutcome.MISSED)
        assertEquals(AttemptState.EXPIRED, repository.checkpoint(retry.state.checkpoint.attempt.id)?.checkpoint?.attempt?.state)
    }

    @Test fun injectedWriteFailureRollsBackCheckpointOutcomeAndCompletion() = runBlocking<Unit> {
        openFile()
        val occurrence = materialize(ExerciseSeed.morning)
        val run = start(occurrence.id)
        run.finishAll()
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER fail_confirmation AFTER INSERT ON completions
            BEGIN SELECT RAISE(ABORT, 'injected confirmation failure'); END
        """.trimIndent())
        rejects<SQLiteConstraintException> { run.confirm() }
        openFile()
        assertEquals(OccurrenceOutcome.OPEN, repository.occurrence(occurrence.id)?.outcome)
        assertEquals(run.state, repository.activeCheckpoint())
        val attempt = run.state.checkpoint.attempt.id.value
        assertNull(db.withTransaction { db.ledger().completion(attempt) })
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_confirmation")
        assertEquals(occurrence.id, run.confirm().completion.occurrenceId)
    }

    @Test fun invalidPersistedReviewCannotConfirmAndUnknownReminderTimeStaysAbsent() = runBlocking<Unit> {
        val occurrence = materialize(ExerciseSeed.afternoon)
        val reminder = repository.recordReminder("record", occurrence.id, "scheduled", "legacy-record", null)
        assertNull(reminder.observedAtWallMillis)
        assertEquals(listOf(reminder), repository.reminders(occurrence.id))
        assertEquals(reminder, repository.recordReminder("record", occurrence.id, "scheduled", "legacy-record", null))
        rejects<IllegalArgumentException> {
            repository.recordReminder("record", occurrence.id, "delivered", "system-callback", now)
        }
        val run = start(occurrence.id)
        run.finishAll()
        db.openHelper.writableDatabase.execSQL(
            "UPDATE intervals SET accountedMillis = 0 WHERE attemptId = ? AND ordinal = 1",
            arrayOf(run.state.checkpoint.attempt.id.value),
        )
        rejects<InvalidRouteEvidence> { repository.activeCheckpoint() }
        rejects<InvalidRouteEvidence> { run.confirm() }
        assertEquals(OccurrenceOutcome.OPEN, repository.occurrence(occurrence.id)?.outcome)
    }

    @Test fun initialExportOpensAndUnsupportedDowngradePreservesRows() = runBlocking<Unit> {
        schema.createDatabase(file, 1).close()
        openFile()
        val occurrence = materialize(ExerciseSeed.morning)
        db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        db.close()
        val path = context.getDatabasePath(file).absolutePath
        // Mark only the test file as belonging to a future version and force the missing-path check.
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 5 }
        openFile()
        rejects<IllegalStateException> { repository.occurrence(occurrence.id) }
        db.close()
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { sqlite ->
            assertEquals(5, sqlite.version)
            sqlite.rawQuery("SELECT templateId FROM occurrences", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(occurrence.id.templateId.value, it.getString(0))
            }
        }
    }

    @Test fun populatedVersionOneUpgradePreservesActiveAndSubmittedEvidence() = runBlocking<Unit> {
        openFile()
        val morning = materialize(ExerciseSeed.morning).id
        val afternoon = materialize(ExerciseSeed.afternoon).id
        val submitted = start(morning)
        submitted.finishAll()
        val confirmation = submitted.confirm(effort = 7)
        val active = start(afternoon)
        active.finishInterval()
        val reminder = repository.recordReminder("migration-reminder", afternoon, "dispatch", "synthetic", now)
        val expectedMorning = repository.occurrence(morning)
        val expectedAfternoon = repository.occurrence(afternoon)
        val expectedSubmitted = repository.checkpoint(confirmation.completion.attemptId)
        db.close()

        val upgrade = "$file-v1"
        try {
            // Seed the actual v1 export with valid rows produced through the accepted repository.
            schema.createDatabase(upgrade, 1).use { v1 ->
                v1.execSQL("ATTACH DATABASE ? AS seed", arrayOf(context.getDatabasePath(file).absolutePath))
                val tables = listOf("habits", "routines", "exercises", "variants", "variant_versions",
                    "exercise_targets", "occurrence_templates", "prerequisite_bindings", "occurrences",
                    "occurrence_versions", "attempts", "intervals", "checkpoints", "exercise_extensions",
                    "closed_suspensions", "completions", "reminder_evidence")
                for (table in tables) v1.execSQL("INSERT INTO main.$table SELECT * FROM seed.$table")
                v1.execSQL("DETACH DATABASE seed")
                v1.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
            }
            schema.runMigrationsAndValidate(upgrade, 2, true, RouteDatabase.MIGRATION_1_2).close()
            db = Room.databaseBuilder(context, RouteDatabase::class.java, upgrade)
                .addMigrations(RouteDatabase.MIGRATION_1_2, RouteDatabase.MIGRATION_2_3, RouteDatabase.MIGRATION_3_4).build()
            repository = RouteRepository(db) { now }
            assertEquals(expectedMorning?.id, repository.occurrence(morning)?.id)
            assertEquals(expectedMorning?.routine?.variants, repository.occurrence(morning)?.routine?.variants)
            assertEquals(expectedAfternoon?.template, repository.occurrence(afternoon)?.template)
            assertEquals(expectedSubmitted, repository.checkpoint(confirmation.completion.attemptId))
            assertEquals(active.state, repository.activeCheckpoint())
            assertEquals(confirmation, submitted.confirm())
            assertEquals(listOf(reminder), repository.reminders(afternoon))
            val importer = LegacyImporter(db)
            val legacyStart = now - 86_400_000
            val legacyDate = JohannesburgDay.at(legacyStart)
            val entry = Entry(Session(Slot.Afternoon, Variant.Standard, legacyStart,
                listOf(Move("Synthetic v1 upgrade", 1)), 0, index = 1), legacyStart + 1_000, null, null)
            val source = LegacyInventory(mapOf(
                "journal" to Json.encodeToString(Journal(JohannesburgDay.at(now), entries = listOf(entry))),
                "session" to "{malformed upgrade fixture",
            ))
            assertNull(importer.verifyLatest(source))
            val imported = importer.replay(source)
            assertEquals(source.serialized, imported.run.inventory)
            assertEquals(imported.facts, importer.verifyLatest(source)?.facts)
            assertEquals(LegacyDisposition.REJECTED.name,
                imported.observations.single { it.locator == "session" }.disposition)
            assertEquals(OccurrenceOutcome.COMPLETED, importer.history(Slot.Afternoon.occurrence(legacyDate)).outcome)
            assertEquals(active.state, repository.activeCheckpoint())
            val sql = db.openHelper.writableDatabase
            sql.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
            rejects<SQLiteConstraintException> {
                sql.execSQL("""
                    INSERT INTO completions (id, templateId, serviceDate, attemptId, requestedAtWallMillis, confirmedAtWallMillis, effort)
                    SELECT 'duplicate', templateId, serviceDate, attemptId, requestedAtWallMillis, confirmedAtWallMillis, effort
                    FROM completions
                """.trimIndent())
            }
        } finally {
            db.close()
            context.deleteDatabase(upgrade)
        }
    }

    private suspend fun materialize(template: OccurrenceTemplate, plan: RoutineDefinition = routine) =
        repository.materialize(ExerciseSeed.habit, template, plan, now)

    private suspend fun start(occurrence: OccurrenceId): Run {
        val reading = TimerReading(now, MonotonicReading("initial-boot", 1_000))
        return Run(repository.startAttempt(occurrence, ExerciseSeed.standard, reading, countdownSeconds = 1), reading)
    }

    private fun openFile() {
        db.close()
        db = Room.databaseBuilder(context, RouteDatabase::class.java, file)
            .addMigrations(RouteDatabase.MIGRATION_1_2, RouteDatabase.MIGRATION_2_3, RouteDatabase.MIGRATION_3_4).build()
        repository = RouteRepository(db) { now }
    }

    private suspend fun reopenAndCompare(run: Run) {
        openFile()
        assertEquals(run.state, repository.activeCheckpoint())
    }

    private inner class Run(var state: StoredCheckpoint, var reading: TimerReading) {
        suspend fun send(action: GuidedAction, elapsed: Long = 0, epoch: String? = reading.monotonic?.epoch) {
            now += elapsed
            reading = TimerReading(now, epoch?.let { MonotonicReading(it, (reading.monotonic?.millis ?: 0) + elapsed) })
            state = repository.advance(state.version, state.checkpoint.target, action, reading)
        }

        suspend fun finishInterval() {
            send(GuidedAction.Present)
            send(GuidedAction.Tick, checkNotNull(state.checkpoint.interval).remainingMillis)
        }

        suspend fun finishAll() {
            while (state.checkpoint.interval != null) finishInterval()
        }

        suspend fun confirm(id: CompletionId = CompletionId(UUID.randomUUID().toString()), effort: Int? = null) =
            repository.confirm(state.checkpoint.attempt.id, state.version, state.checkpoint.target, reading.wallMillis, effort, id)
    }

    private suspend inline fun <reified T : Throwable> rejects(block: () -> Unit) {
        try {
            block()
            fail("Expected ${T::class.java.simpleName}")
        } catch (ex: Throwable) {
            if (ex !is T) throw ex
        }
    }

    private companion object {
        const val wall = 1_767_261_600_000L
        const val dayMillis = 86_400_000L
        val routine = definition()

        fun definition(version: String = "test-v1", seconds: Int = 1, rest: Int = 1): RoutineDefinition {
            val base = ExerciseSeed.routine
            val targets = base.variants.first().targets.take(2).map { it.copy(seconds = seconds) }
            return RoutineDefinition(base.id, base.habitId, base.name, listOf(
                VariantDefinition(ExerciseSeed.standard, VariantVersionId(version), "Test", targets, rest),
            ))
        }
    }
}
