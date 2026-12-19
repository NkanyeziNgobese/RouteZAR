package za.route.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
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
import org.junit.Test
import org.junit.runner.RunWith
import za.route.Entry
import za.route.Journal
import za.route.Move
import za.route.Plan
import za.route.Session
import za.route.Slot
import za.route.Variant
import za.route.data.migration.LegacyDisposition
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyInventory
import za.route.data.migration.LegacyKind
import za.route.data.migration.LegacyProgress
import za.route.data.migration.LegacyRecoveryAction
import za.route.data.migration.LegacyReplay
import za.route.data.migration.occurrence
import za.route.domain.ExerciseSeed
import za.route.domain.OccurrenceOutcome
import za.route.domain.RoutineDefinition
import za.route.domain.VariantDefinition
import za.route.domain.VariantVersionId
import za.route.domain.timer.GuidedAction
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.TimerReading

@RunWith(AndroidJUnit4::class)
class LegacyImporterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixture = "legacy-import-test-${UUID.randomUUID()}"
    private var db = open()
    private var importer = LegacyImporter(db)

    @After fun cleanFixture() {
        db.close()
        context.deleteDatabase(fixture)
        context.deleteSharedPreferences(fixture)
    }

    @Test fun freshThenChangedSourceReplayAndReturnToEarlierInventory() = runBlocking<Unit> {
        val empty = LegacyInventory(emptyMap<String, Any>())
        val fresh = importer.replay(empty)
        assertEquals(LegacyReplay.FIRST_IMPORT, fresh.replay)
        assertTrue(fresh.facts.isEmpty())
        assertNull(importer.configuration().routine)
        assertTrue(importer.recovery(start).isEmpty())
        assertEquals(fresh.run, importer.verifyLatest(empty)?.run)

        val first = inventory(Journal(day, entries = listOf(entry(Slot.Morning, start))))
        val second = inventory(Journal(day, plan = Plan(listOf(Move("Latest", 19, true)), alarm = true),
            entries = listOf(entry(Slot.Afternoon, start + 60_000))))
        val a = importer.replay(first)
        val b = importer.replay(second)
        assertEquals(LegacyReplay.SOURCE_CHANGED, b.replay)
        assertEquals(1, importer.history(Slot.Morning.occurrence(day)).legacyClaims.size)
        assertEquals(1, importer.history(Slot.Afternoon.occurrence(day)).legacyClaims.size)
        assertEquals("Latest", importer.configuration().routine?.moves?.single()?.name)
        assertTrue(importer.configuration().schedule?.afternoonEnabled == true)
        assertNull(importer.verifyLatest(first))
        assertEquals(b.observations, importer.verifyLatest(second)?.observations)
        val repeated = importer.replay(second)
        assertEquals(LegacyReplay.VERIFIED_REPLAY, repeated.replay)
        assertEquals(0, repeated.insertedFacts)
        assertEquals(b.run, repeated.run)

        val restored = importer.replay(first)
        assertEquals(LegacyReplay.SOURCE_CHANGED, restored.replay)
        assertEquals(a.run.fingerprint, restored.run.fingerprint)
        assertNotEquals(a.run.sequence, restored.run.sequence)
        assertEquals(0, restored.insertedFacts)
        assertEquals(Plan().moves, importer.configuration().routine?.moves)
        assertEquals(1, importer.history(Slot.Morning.occurrence(day)).legacyClaims.size)
    }

    @Test fun originalPreferencesAndIndependentJournalSurviveCorruptCheckpoint() = runBlocking<Unit> {
        val prefs = context.getSharedPreferences(fixture, Context.MODE_PRIVATE)
        val syntheticContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                assertEquals("route_v1", name)
                return prefs
            }
        }
        val journal = Journal(day, entries = listOf(entry(Slot.Morning, start)),
            overrides = listOf(start + 10_000), syncedDay = day)
        assertTrue(prefs.edit().putString("journal", Json.encodeToString(journal)).putString("session", "{malformed")
            .putLong("next", start + 120_000).putBoolean("daily", true).putInt("minute", 1100)
            .putStringSet("future", setOf("preserved")).commit())
        val before = prefs.all
        val result = importer.importPreferences(syntheticContext)
        assertEquals(before, prefs.all)
        assertEquals(result.run, importer.verifyLatest(importer.readPreferences(syntheticContext))?.run)
        assertEquals(LegacyDisposition.REJECTED.name, result.observations.single { it.locator == "session" }.disposition)
        assertEquals(OccurrenceOutcome.COMPLETED, importer.history(Slot.Morning.occurrence(day)).outcome)
        assertEquals(OccurrenceOutcome.OVERRIDDEN, importer.history(Slot.Afternoon.occurrence(day)).outcome)
        assertEquals(LegacyRecoveryAction.INSPECT_SOURCE, importer.recovery(start).single().action)
        assertTrue(result.facts.any { it.kind == LegacyKind.SYNC_MARKER.name })
        assertNoGuidedRows()
    }

    @Test fun pendingReviewAndPartialProgressArePreservedWithoutSubmittingOrResumingTime() = runBlocking<Unit> {
        val review = entry(Slot.Morning, start).session
        val reviewSource = inventory(Journal(day), review)
        importer.replay(reviewSource)
        val savedReview = importer.recovery(start + 10_000).single()
        assertEquals(LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW, savedReview.action)
        assertEquals(review.moves.size, Json.decodeFromString<LegacyProgress>(savedReview.session!!.payload).completedTargets)
        assertNull(importer.history(Slot.Morning.occurrence(day)).outcome)
        assertEquals(LegacyRecoveryAction.ARCHIVED, importer.recovery(start + 86_400_000).single().action)

        val partial = review.copy(index = 0, elapsed = 978, paused = true, pauses = 1)
        importer.replay(inventory(Journal(day), partial))
        val firstRead = importer.recovery(start + 20_000).single()
        val laterRead = importer.recovery(start + 3_600_000).single()
        assertEquals(firstRead, laterRead)
        assertEquals(LegacyRecoveryAction.RESTART_FROM_BEGINNING, laterRead.action)
        assertEquals(978L, Json.decodeFromString<LegacyProgress>(laterRead.session!!.payload).settledCurrentMillis)
        assertEquals(savedReview.session.attemptId, laterRead.session.attemptId)

        importer.replay(LegacyInventory(mapOf("journal" to Json.encodeToString(Journal(day, active = review)),
            "session" to "{bad checkpoint")))
        val shadow = importer.recovery(start).single { it.session != null }
        assertEquals(LegacyRecoveryAction.INSPECT_SOURCE, shadow.action)
        assertEquals(savedReview.session.id, shadow.session?.id)
        importer.replay(inventory(Journal(day)))
        assertTrue(importer.recovery(start).isEmpty())
        assertNoGuidedRows()
    }

    @Test fun failedWriteRollsBackVersionSourceFactsAndDiagnosticsBeforeReopenRetry() = runBlocking<Unit> {
        val source = inventory(Journal(day, entries = listOf(entry(Slot.Morning, start))))
        val empty = importer.replay(LegacyInventory(emptyMap<String, Any>()))
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL("""
                CREATE TEMP TRIGGER fail_import BEFORE INSERT ON legacy_observations
                WHEN NEW.locator = 'journal.entries[0]'
                BEGIN SELECT RAISE(ABORT, 'injected import failure'); END
            """.trimIndent())
        }
        try {
            importer.replay(source)
            fail("Expected injected write failure")
        } catch (_: SQLiteConstraintException) {
            db.close()
        }
        db = open()
        importer = LegacyImporter(db)
        assertEquals(empty.run, importer.verifyLatest(LegacyInventory(emptyMap<String, Any>()))?.run)
        assertNull(importer.verifyLatest(source))
        assertNull(importer.history(Slot.Morning.occurrence(day)).outcome)
        assertNull(importer.configuration().routine)
        val repaired = importer.replay(source)
        assertEquals(repaired.facts.size, repaired.insertedFacts)
        assertEquals(repaired.facts, importer.verifyLatest(source)?.facts)
        assertNoGuidedRows()
    }

    @Test fun reconciliationRejectsSilentlyAlteredDatabaseWrites() = runBlocking<Unit> {
        val source = inventory(Journal(day, entries = listOf(entry(Slot.Afternoon, start))))
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL("""
                CREATE TEMP TRIGGER alter_import AFTER INSERT ON legacy_facts
                WHEN NEW.kind = 'COMPLETION'
                BEGIN UPDATE legacy_facts SET payload = '{}' WHERE id = NEW.id; END
            """.trimIndent())
        }
        try {
            importer.replay(source)
            fail("Expected read-back mismatch")
        } catch (error: IllegalStateException) {
            assertEquals("Imported legacy evidence did not reconcile", error.message)
        }
        assertNull(importer.verifyLatest(source))
        assertEquals(0, count("legacy_imports"))
        assertEquals(0, count("legacy_facts"))
        assertEquals(0, count("legacy_observations"))
    }

    @Test fun conflictsRemainQueryableAndGuidedCompletionWinsEffectiveHistory() = runBlocking<Unit> {
        val afternoon = Slot.Afternoon.occurrence(day)
        val repo = RouteRepository(db) { start + 200_000 }
        val definition = VariantDefinition(ExerciseSeed.standard, VariantVersionId("test-migration"),
            "Synthetic", ExerciseSeed.routine.variants.first().targets.take(1).map { it.copy(seconds = 1) }, 0)
        val routine = RoutineDefinition(ExerciseSeed.routine.id, ExerciseSeed.habit.id, "Synthetic", listOf(definition))
        repo.materialize(ExerciseSeed.habit, ExerciseSeed.afternoon, routine, start)
        var reading = TimerReading(start, MonotonicReading("test", 1))
        var checkpoint = repo.startAttempt(afternoon, definition.id, reading, countdownSeconds = 1)
        repeat(2) {
            checkpoint = repo.advance(checkpoint.version, checkpoint.checkpoint.target, GuidedAction.Present, reading)
            reading = TimerReading(reading.wallMillis + 1000, MonotonicReading("test", (it + 1) * 1000L + 1))
            checkpoint = repo.advance(checkpoint.version, checkpoint.checkpoint.target, GuidedAction.Tick, reading)
        }
        val guided = repo.confirm(checkpoint.checkpoint.attempt.id, checkpoint.version, checkpoint.checkpoint.target, reading.wallMillis)
        val legacyEntry = entry(Slot.Afternoon, start + 50_000)
        val old = inventory(Journal(day, entries = listOf(legacyEntry), overrides = listOf(start + 51_000)))
        val result = importer.replay(old)
        assertTrue(result.observations.any { it.locator.startsWith("history[") })
        assertTrue(importer.history(afternoon).conflict!!.contains("Override"))
        val changed = inventory(Journal(day, entries = listOf(entry(Slot.Afternoon, start + 60_000))))
        importer.replay(changed)
        val history = importer.history(afternoon)
        assertEquals(3, history.legacyClaims.size)
        assertEquals(OccurrenceOutcome.COMPLETED, history.outcome)
        assertEquals(guided.completion.id.value, history.guidedCompletion?.id)
        assertNull(history.legacyCompletion)
        assertTrue(history.conflict!!.contains("Distinct legacy submissions"))
        assertEquals(1, count("completions"))
        assertEquals(0, count("prerequisite_bindings"))
        assertFalse(db.withTransaction {
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE name LIKE '%receipt%'").use { it.moveToFirst() }
        })
    }

    private fun open() = Room.databaseBuilder(context, RouteDatabase::class.java, fixture)
        .addMigrations(RouteDatabase.MIGRATION_1_2, RouteDatabase.MIGRATION_2_3, RouteDatabase.MIGRATION_3_4).build()

    private suspend fun assertNoGuidedRows() {
        for (table in listOf("occurrences", "attempts", "checkpoints", "intervals", "completions",
            "prerequisite_bindings", "reminder_evidence")) {
            assertEquals(table, 0, count(table))
        }
    }

    private suspend fun count(table: String) = db.withTransaction {
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
    }

    private fun inventory(journal: Journal, session: Session? = null): LegacyInventory {
        val values = mutableMapOf("journal" to Json.encodeToString(journal))
        if (session != null) values["session"] = Json.encodeToString(session)
        return LegacyInventory(values)
    }

    private fun entry(slot: Slot, at: Long) = Entry(
        Session(slot, Variant.Standard, at, listOf(Move("Synthetic squat", 8)), 10, index = 1),
        at + 10_000, null, null,
    )

    private companion object {
        const val day = "2026-12-16"
        const val start = 1797408000000L
    }
}
