package za.route.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import za.route.Journal
import za.route.Move
import za.route.Plan
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyInventory
import za.route.data.migration.LegacyRoutine
import za.route.data.migration.digest
import za.route.domain.ExerciseSeed
import za.route.domain.timer.TimerReading

@RunWith(AndroidJUnit4::class)
class RouteConfigurationIdentityTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "identity-${UUID.randomUUID()}.db"
    private var now = NOON
    private var db = open()
    private var repository = RouteRepository(db) { now }

    @get:Rule val schema = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RouteDatabase::class.java)

    @After fun tearDown() {
        db.close()
        context.deleteDatabase(file)
        context.deleteDatabase("$file-v3")
    }

    private fun open() = Room.databaseBuilder(context, RouteDatabase::class.java, file)
        .addMigrations(RouteDatabase.MIGRATION_1_2, RouteDatabase.MIGRATION_2_3, RouteDatabase.MIGRATION_3_4).build()

    private suspend fun own(journal: Journal? = null): NativeConfiguration {
        val inventory = LegacyInventory(if (journal == null) emptyMap<String, Any>() else mapOf("journal" to Json.encodeToString(journal)))
        LegacyImporter(db).replay(inventory)
        repository.commitOwnership(inventory)
        return checkNotNull(repository.configuration())
    }

    private fun NativeConfiguration.byId() = exercises.associateBy { it.id }

    @Test fun exerciseIdentitiesSurviveEditsReorderingAndSharedRestChanges() = runBlocking<Unit> {
        val base = own()
        val ids = base.exercises.map { it.id }
        // Rename, change duration, flip priority and reorder in one revision.
        val edited = base.draft().let { d ->
            val list = d.exercises.toMutableList()
            list[0] = list[0].copy(name = "Star jumps", seconds = 75, priority = false)
            list[3] = list[3].copy(priority = true)
            list.add(1, list.removeAt(2)) // squats now second
            d.copy(exercises = list)
        }
        val second = repository.saveConfiguration(edited)
        assertEquals(base.revision + 1, second.revision)
        assertEquals(base.routineRevision + 1, second.routineRevision)
        assertEquals(ids.toSet(), second.exercises.map { it.id }.toSet())
        assertEquals(listOf(ids[0], ids[2], ids[1], ids[3], ids[4]), second.exercises.map { it.id })
        assertEquals("Star jumps", second.byId().getValue(ids[0]).name)
        assertEquals(75, second.byId().getValue(ids[0]).seconds)

        // A shared rest change replaces no exercise identity.
        val third = repository.saveConfiguration(second.draft().copy(restSeconds = 20))
        assertEquals(second.exercises.map { it.id }, third.exercises.map { it.id })
        assertEquals(second.routineRevision + 1, third.routineRevision)

        // A schedule-only change keeps both identities and the routine version.
        val fourth = repository.saveConfiguration(third.draft().copy(afternoonEnabled = true, afternoonMinute = 1_000, preparationMinutes = 5))
        assertEquals(third.exercises, fourth.exercises)
        assertEquals(third.routineRevision, fourth.routineRevision)
        assertEquals(fourth.revision, third.revision + 1)

        // Saving the same content writes no new revision.
        assertEquals(fourth.revision, repository.saveConfiguration(fourth.draft()).revision)
        assertEquals(fourth, repository.configuration())
    }

    @Test fun insertedExercisesGetNewIdentitiesAndRemovedOnesStayIdentifiable() = runBlocking<Unit> {
        val base = own()
        val morning = repository.materializeToday(ExerciseSeed.morning.id, TimerReading(now, null)).snapshot!!
        val removed = base.exercises[4].id
        val draft = base.draft().let { d ->
            d.copy(exercises = d.exercises.dropLast(1) + DraftExercise(null, "Burpees", 20, false))
        }
        val saved = repository.saveConfiguration(draft)
        val inserted = saved.exercises.last()
        assertTrue(inserted.id !in base.exercises.map { it.id })
        assertTrue(inserted.id.startsWith("ex-"))
        assertFalse(saved.exercises.any { it.id == removed })
        // The removed identity remains a permanent row and stays in the immutable historical definition.
        assertEquals(removed, db.openHelper.readableDatabase.query("SELECT id FROM exercises WHERE id = '$removed'").use {
            it.moveToFirst(); it.getString(0)
        })
        assertTrue(repository.occurrence(morning.id)!!.routine.variants.first().targets.any { it.exerciseId.value == removed })
        // The same pair cannot be re-added under an unknown identity.
        try {
            repository.saveConfiguration(saved.draft().copy(exercises = saved.draft().exercises + DraftExercise("ex-unknown", "Ghost", 5, false)))
            fail("An unknown identity must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun variantIdentitiesStayStableAndDefinitionVersionsAreImmutable() = runBlocking<Unit> {
        val base = own()
        val first = repository.materializeToday(ExerciseSeed.morning.id, TimerReading(now, null)).snapshot!!
        val before = first.routine.variants
        assertEquals(listOf("standard", "short", "priority"), before.map { it.id.value })
        repository.saveConfiguration(base.draft().copy(restSeconds = 30, exercises = base.draft().exercises.map { it.copy(seconds = it.seconds + 5) }))
        // The dated snapshot is untouched, and the stored version rows still equal what it recorded.
        assertEquals(before, repository.occurrence(first.id)!!.routine.variants)
        now += DAY
        val next = repository.materializeToday(ExerciseSeed.morning.id, TimerReading(now, null)).snapshot!!
        assertEquals(before.map { it.id }, next.routine.variants.map { it.id })
        assertNotEquals(before.map { it.versionId }, next.routine.variants.map { it.versionId })
        assertEquals(before.first().targets.map { it.exerciseId }, next.routine.variants.first().targets.map { it.exerciseId })
        assertEquals(before, repository.occurrence(first.id)!!.routine.variants)
    }

    @Test fun identitiesSurviveDatabaseReopenAndAreUsedByNewOccurrences() = runBlocking<Unit> {
        val base = own()
        val saved = repository.saveConfiguration(base.draft().copy(exercises = base.draft().exercises + DraftExercise(null, "Extra", 15, true)))
        db.close()
        db = open()
        repository = RouteRepository(db) { now }
        assertEquals(saved, repository.configuration())
        assertEquals(saved.exercises.map { it.id }, repository.overview().routine.variants.first().targets.map { it.exerciseId.value })
        val snapshot = repository.materializeToday(ExerciseSeed.afternoon.id, TimerReading(now, null)).snapshot!!
        assertEquals(saved.exercises.map { it.id }, snapshot.routine.variants.first().targets.map { it.exerciseId.value })
        assertEquals(saved.exercises.filter { it.priority }.map { it.id }, snapshot.routine.variants.last().targets.map { it.exerciseId.value })
    }

    @Test fun importedConfigurationIsPreservedIncludingOnesWithoutAPriorityVariant() = runBlocking<Unit> {
        val moves = List(14) { Move("Imported $it", 3_000 + it) }
        val config = own(Journal(DAY_KEY, plan = Plan(moves = moves, rest = 45, alarm = true, minute = 1_234, buffer = 12)))
        assertEquals(moves.map { it.name }, config.exercises.map { it.name })
        assertEquals(14, config.exercises.map { it.id }.distinct().size)
        assertTrue(config.exercises.none { it.id.startsWith("editable:") })
        assertEquals(listOf("standard", "short"), repository.overview().routine.variants.map { it.id.value })
        assertEquals(true, config.afternoonEnabled)
        assertEquals(1_234, config.afternoonMinute)
        assertEquals(12, config.preparationMinutes)
        assertEquals(45, config.restSeconds)
        val snapshot = repository.materializeToday(ExerciseSeed.morning.id, TimerReading(now, null)).snapshot!!
        assertEquals(2, snapshot.routine.variants.size)
        assertNull(snapshot.routine.variants.firstOrNull { it.id == ExerciseSeed.priority })
        // The editor still demands a priority exercise before it saves a revision.
        try { repository.saveConfiguration(config.draft()); fail("Draft has no priority") } catch (_: IllegalArgumentException) { }
    }

    @Test fun afterOwnershipARemovedConfigurationDoesNotFallBackToTheLegacySource() = runBlocking<Unit> {
        own(Journal(DAY_KEY, plan = Plan(moves = listOf(Move("Legacy only", 10, true)))))
        db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = OFF")
        db.openHelper.writableDatabase.execSQL("DELETE FROM configuration_exercises")
        db.openHelper.writableDatabase.execSQL("DELETE FROM configuration_revisions")
        try { repository.overview(); fail("Ownership without configuration must be inspected, not served from legacy data") }
        catch (_: InvalidRouteEvidence) { }
    }

    @Test fun ownershipCommitRequiresVerifiedEvidenceAndIsIdempotent() = runBlocking<Unit> {
        val inventory = LegacyInventory(emptyMap<String, Any>())
        try { repository.commitOwnership(inventory); fail("Nothing was imported") } catch (_: OwnershipRejected) { }
        assertNull(repository.ownership())
        assertNull(repository.configuration())
        LegacyImporter(db).replay(inventory)
        val first = repository.commitOwnership(inventory)
        assertEquals(first, repository.commitOwnership(LegacyInventory(mapOf("journal" to "{}"))))
        assertEquals(OWNED_BY_ROOM, first.state)
        assertEquals(inventory.fingerprint, first.sourceFingerprint)
    }

    @Test fun stagedVersion3DatabaseUpgradesNonDestructivelyAndKeepsItsIdentities() = runBlocking<Unit> {
        val plan = Plan(moves = listOf(Move("Staged", 33, true), Move("Second", 44)), rest = 15, alarm = true, minute = 950, buffer = 4)
        val staged = "$file-v3"
        schema.createDatabase(staged, 3).apply {
            execSQL("INSERT INTO route_configuration(id, plan) VALUES (1, '${Json.encodeToString(plan).replace("'", "''")}')")
            close()
        }
        schema.runMigrationsAndValidate(staged, 4, true, RouteDatabase.MIGRATION_3_4).close()
        val upgraded = Room.databaseBuilder(context, RouteDatabase::class.java, staged)
            .addMigrations(RouteDatabase.MIGRATION_1_2, RouteDatabase.MIGRATION_2_3, RouteDatabase.MIGRATION_3_4).build()
        try {
            val config = checkNotNull(RouteRepository(upgraded) { now }.configuration())
            val identity = "editable:" + digest(Json.encodeToString(LegacyRoutine(plan.moves, plan.rest)))
            assertEquals(listOf("$identity:exercise:0", "$identity:exercise:1"), config.exercises.map { it.id })
            assertEquals(listOf("Staged", "Second"), config.exercises.map { it.name })
            assertEquals(15, config.restSeconds)
            assertEquals(true, config.afternoonEnabled)
            assertEquals(950, config.afternoonMinute)
            assertEquals(4, config.preparationMinutes)
            assertEquals("STAGED_V3", config.origin)
            assertFalse(upgraded.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE name = 'route_configuration'").use { it.moveToFirst() })
            assertEquals(0, upgraded.openHelper.readableDatabase.query("SELECT COUNT(*) FROM ownership").use { it.moveToFirst(); it.getInt(0) })
        } finally {
            upgraded.close()
        }
    }

    @Test fun versionOneAndTwoDatabasesChainToTheCurrentSchema() {
        for (from in listOf(1, 2)) {
            val name = "$file-v3"
            context.deleteDatabase(name)
            schema.createDatabase(name, from).close()
            val chain = listOf(RouteDatabase.MIGRATION_1_2, RouteDatabase.MIGRATION_2_3, RouteDatabase.MIGRATION_3_4).drop(from - 1)
            schema.runMigrationsAndValidate(name, 4, true, *chain.toTypedArray()).close()
        }
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
        const val NOON = 1_797_408_000_000L + 2 * 60 * 60 * 1000 // 2026-12-16 12:00 SAST
        const val DAY_KEY = "2026-12-16"
    }
}
