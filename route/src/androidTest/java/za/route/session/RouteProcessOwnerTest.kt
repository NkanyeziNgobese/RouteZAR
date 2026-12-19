package za.route.session

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import za.route.AlarmReceiver
import za.route.Entry
import za.route.Journal
import za.route.Move
import za.route.Plan
import za.route.Session
import za.route.Slot
import za.route.Variant
import za.route.data.RouteDatabase
import za.route.data.migration.LegacyInventory
import za.route.domain.OccurrenceOutcome

@RunWith(AndroidJUnit4::class)
class RouteProcessOwnerTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "owner-${UUID.randomUUID()}.db"
    private val scopes = mutableListOf<CoroutineScope>()
    private val databases = mutableListOf<RouteDatabase>()

    @After fun tearDown() {
        scopes.forEach { it.cancel() }
        databases.forEach { it.close() }
        context.deleteDatabase(file)
    }

    private fun database() = Room.databaseBuilder(context, RouteDatabase::class.java, file).build().also { databases += it }

    private fun owner(
        db: RouteDatabase = database(),
        source: suspend () -> LegacyInventory = { LegacyInventory(emptyMap<String, Any>()) },
        fence: () -> Unit = {},
        beforeStep: (OwnershipStep) -> Unit = {},
    ): RouteProcessOwner {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return RouteProcessOwner(db, source, fence, scope = scope, beforeStep = beforeStep,
            interfaceScope = { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scopes += it } })
    }

    private suspend fun RouteProcessOwner.settle(): OwnershipState {
        start()
        return withTimeout(20_000) { state.first { it !is OwnershipState.Preparing } }
    }

    private fun legacy(): LegacyInventory {
        val plan = Plan(moves = listOf(Move("Legacy squat", 30, true), Move("Legacy plank", 20)), rest = 12, alarm = true, minute = 1_000, buffer = 6)
        val session = Session(Slot.Morning, Variant.Standard, START, plan.moves, plan.rest, index = plan.moves.size)
        val journal = Journal(DAY, plan = plan, entries = listOf(Entry(session, START + 60_000, 7, null)),
            overrides = listOf(START + 3_000_000))
        return LegacyInventory(mapOf("journal" to Json.encodeToString(journal)))
    }

    /** Seed `route_v1` for one test and restore whatever the install already held, so test installs keep their data. */
    private inline fun <T> withLegacyPreferences(seed: android.content.SharedPreferences.Editor.() -> Unit, block: (android.content.SharedPreferences) -> T): T {
        val preferences = context.getSharedPreferences("route_v1", Context.MODE_PRIVATE)
        val backup = preferences.all.toMap()
        preferences.edit().clear().apply(seed).commit()
        try {
            return block(preferences)
        } finally {
            val editor = preferences.edit().clear()
            backup.forEach { (key, value) ->
                when (value) {
                    is String -> editor.putString(key, value)
                    is Long -> editor.putLong(key, value)
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value.map { it as String }.toSet())
                }
            }
            editor.commit()
        }
    }

    private fun count(db: RouteDatabase, table: String) =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test fun freshInstallationTakesOwnershipWithSeedConfigurationAndExposesCommandsOnlyAfterwards() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        val owner = owner(source = { gate.await(); LegacyInventory(emptyMap<String, Any>()) })
        owner.start()
        // Not ready: no session, and therefore no coordinator or controller exists to receive a command.
        assertTrue(owner.state.value is OwnershipState.Preparing)
        gate.complete(Unit)
        val ready = owner.settle() as OwnershipState.Ready
        assertEquals("ROOM_OWNED", ready.session.repository.ownership()?.state)
        assertEquals(listOf("jumping-jacks", "push-ups", "squats", "plank", "high-knees"),
            ready.session.repository.configuration()?.exercises?.map { it.id })
    }

    @Test fun populatedLegacyUpgradeImportsHistoryAndInitializesNativeConfiguration() = runBlocking<Unit> {
        val ready = owner(source = { legacy() }).settle() as OwnershipState.Ready
        val repository = ready.session.repository
        val config = checkNotNull(repository.configuration())
        assertEquals(listOf("Legacy squat", "Legacy plank"), config.exercises.map { it.name })
        assertEquals(12, config.restSeconds)
        assertTrue(config.afternoonEnabled)
        assertEquals(1_000, config.afternoonMinute)
        assertEquals("LEGACY_EVIDENCE", config.origin)
        val history = repository.history()
        assertEquals(setOf(OccurrenceOutcome.COMPLETED, OccurrenceOutcome.OVERRIDDEN), history.mapNotNull { it.outcome }.toSet())
        assertTrue(history.all { it.provenance == za.route.data.Provenance.IMPORTED })
        assertEquals(7, history.first { it.outcome == OccurrenceOutcome.COMPLETED }.effort)
        assertNull(history.first { it.outcome == OccurrenceOutcome.COMPLETED }.exerciseMillis)
    }

    @Test fun everyTransitionStepFailsSafelyAndRetryCompletesWithoutDuplicatingImports() = runBlocking<Unit> {
        for (step in OwnershipStep.entries) {
            context.deleteDatabase(file)
            val db = database()
            val failures = AtomicInteger()
            val owner = owner(db, { legacy() }, beforeStep = { if (it == step && failures.getAndIncrement() == 0) error("injected $step") })
            val failed = owner.settle() as OwnershipState.Failed
            assertEquals(step, failed.step)
            assertNull("$step: no ownership marker", db.configuration().ownership())
            assertNull("$step: no native configuration", db.configuration().latestRevision())
            owner.retry()
            val ready = withTimeout(20_000) { owner.state.first { it is OwnershipState.Ready } } as OwnershipState.Ready
            assertNotNull(ready.session.repository.ownership())
            assertEquals("$step: one import run", 1, count(db, "legacy_imports"))
            db.close()
        }
    }

    @Test fun restartAfterAFailureBeforeCutoverAndAfterCutoverUsesDurableState() = runBlocking<Unit> {
        // First process dies after the import but before the marker.
        val first = owner(database(), { legacy() }, beforeStep = { if (it == OwnershipStep.COMMIT) error("process died") })
        assertTrue(first.settle() is OwnershipState.Failed)
        databases.forEach { it.close() }
        databases.clear()
        // A new process finds the verified import, replays it idempotently and commits ownership.
        val second = owner(database(), { legacy() }).settle() as OwnershipState.Ready
        assertEquals(1, count(databases.last(), "legacy_imports"))
        val owned = checkNotNull(second.session.repository.ownership())
        databases.forEach { it.close() }
        databases.clear()
        // After cutover the source is never consulted again, and a changed source cannot change ownership.
        val calls = AtomicInteger()
        val third = owner(database(), { calls.incrementAndGet(); LegacyInventory(mapOf("journal" to "{}")) }).settle() as OwnershipState.Ready
        assertEquals(0, calls.get())
        assertEquals(owned, third.session.repository.ownership())
        assertEquals(listOf("Legacy squat", "Legacy plank"), third.session.repository.configuration()?.exercises?.map { it.name })
    }

    @Test fun aSourceThatChangesDuringCaptureIsRecapturedAndCommitsOnlyAStableInventory() = runBlocking<Unit> {
        val calls = AtomicInteger()
        val stable = legacy()
        val ready = owner(source = {
            when (calls.incrementAndGet()) { 1 -> LegacyInventory(mapOf("journal" to "{}")); else -> stable }
        }).settle() as OwnershipState.Ready
        assertEquals(stable.fingerprint, ready.session.repository.ownership()?.sourceFingerprint)
        assertEquals(4, calls.get()) // capture, mismatching check, recapture, matching check
    }

    @Test fun aSourceThatNeverSettlesLeavesRoomUnownedAndExposesNothing() = runBlocking<Unit> {
        val db = database()
        val calls = AtomicInteger()
        val failed = owner(db, { LegacyInventory(mapOf("journal" to "{\"n\":${calls.incrementAndGet()}}")) }).settle() as OwnershipState.Failed
        assertEquals(OwnershipStep.SOURCE_CHECK, failed.step)
        assertNull(db.configuration().ownership())
    }

    @Test fun theFenceRunsBeforeEveryCaptureAndTheLegacyPreferencesAreLeftByteIdentical() = runBlocking<Unit> {
        withLegacyPreferences({
            putString("journal", Json.encodeToString(Journal(DAY, plan = Plan(moves = listOf(Move("On disk", 9, true))))))
        }) { preferences ->
            val xml = File(context.dataDir, "shared_prefs/route_v1.xml")
            val before = xml.readBytes()
            val allBefore = preferences.all.toMap()
            val fences = AtomicInteger()
            val ready = owner(source = { LegacySource.capture(context) }, fence = { fences.incrementAndGet() }).settle() as OwnershipState.Ready
            assertEquals(listOf("On disk"), ready.session.repository.configuration()?.exercises?.map { it.name })
            assertTrue(fences.get() >= 1)
            assertEquals(allBefore, preferences.all)
            assertTrue(before.contentEquals(xml.readBytes()))
        }
    }

    @Test fun retiredLegacyEntryPointsCannotMutateStorageRingOrCompleteAnything() = runBlocking<Unit> {
        withLegacyPreferences({
            putString("journal", Json.encodeToString(Journal(DAY)))
            putLong("next", START)
        }) {
            val xml = File(context.dataDir, "shared_prefs/route_v1.xml")
            val db = database()
            val ready = owner(db, { legacy() }).settle() as OwnershipState.Ready
            val bytes = xml.readBytes()
            val tables = listOf("completions", "attempts", "occurrences", "reminder_evidence", "legacy_imports", "ownership")
            val rows = tables.map { count(db, it) }
            // The morning outcome is terminal. Every legacy callback must leave it and the source alone.
            for (action in listOf("za.route.ALARM", Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")) {
                AlarmReceiver().onReceive(context, Intent(action))
            }
            assertTrue(bytes.contentEquals(xml.readBytes()))
            assertEquals(rows, tables.map { count(db, it) })
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            assertTrue(manager.activeNotifications.none { it.id == 191 })
            assertEquals(OccurrenceOutcome.COMPLETED, ready.session.repository.history().first { it.label == "Morning" }.outcome)
        }
    }

    private companion object {
        const val DAY = "2026-12-16"
        const val START = 1_797_408_000_000L
    }
}
