package za.route.session

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Static audit of the production sources: there is exactly one authority (Room through the process owner)
 * and no remaining prototype writer, alarm player or Firebase publisher.
 */
class ProductionWriterAuditTest {
    private val root = listOf(File("src/main/java"), File("route/src/main/java")).first { it.isDirectory }
    private val sources = root.walkTopDown().filter { it.extension == "kt" }
        .associate { it.relativeTo(root).path.replace('\\', '/') to it.readText() }

    private fun filesContaining(text: String) = sources.filterValues { text in it }.keys.sorted()

    @Test fun onlyTheReadOnlySourceCaptureTouchesTheLegacyPreferences() {
        assertEquals(listOf("za/route/session/LegacySource.kt"), filesContaining("getSharedPreferences("))
        assertFalse("route_v1" in sources.getValue("za/route/MainActivity.kt"))
        // The sole editor use is the empty durability barrier. Nothing puts, removes or clears a value.
        val editors = sources.filterValues { Regex("""\.edit\(\)""").containsMatchIn(it) }.keys
        assertEquals(setOf("za/route/session/LegacySource.kt"), editors)
        val legacy = sources.getValue("za/route/session/LegacySource.kt")
        for (mutation in listOf("putString", "putLong", "putInt", "putBoolean", "remove(", "clear()", ".apply()")) {
            assertFalse("LegacySource must not call $mutation", mutation in legacy)
        }
    }

    @Test fun thePrototypeStoreAndItsTimerCallbacksAreGone() {
        assertTrue(sources.filterValues { Regex("""\bclass Store\b""").containsMatchIn(it) }.isEmpty())
        assertTrue(filesContaining("Store.get(").isEmpty())
        assertTrue(filesContaining("RingService").filterNot { it.endsWith("Reminders.kt") || it.endsWith("LegacySource.kt") }.isEmpty())
        for (forbidden in listOf("MediaPlayer", "ToneGenerator", "startForegroundService", "setAlarmClock",
            "setExactAndAllowWhileIdle", "setExact(", "NotificationCompat.Builder", "notify(")) {
            assertTrue("$forbidden must not be used in production", filesContaining(forbidden).isEmpty())
        }
    }

    @Test fun theAlarmReceiverIsInertAndReachesNoRouteState() {
        val receiver = sources.getValue("za/route/Reminders.kt")
        for (touched in listOf("RouteRepository", "RouteDatabase", "RouteProcessOwner", "Coordinator", "Journal", "getSharedPreferences")) {
            assertFalse("The receiver must not reference $touched", touched in receiver)
        }
    }

    @Test fun theFirebasePublisherIsRetired() {
        for (forbidden in listOf("FirebaseDatabase", "FirebaseAuth", "FirebaseApp", "setValue(", "signInAnonymously")) {
            assertTrue("$forbidden must not be used in production", filesContaining(forbidden).isEmpty())
        }
    }

    @Test fun onlyTheProcessOwnerBuildsTheDatabaseRepositoryAndCoordinator() {
        for (construction in listOf("RouteDatabase.open(", "RouteSessionCoordinator(")) {
            assertEquals(construction, listOf("za/route/session/RouteProcessOwner.kt"),
                filesContaining(construction).filterNot { it.endsWith("RouteDatabase.kt") || it.endsWith("RouteSessionCoordinator.kt") })
        }
        assertEquals(listOf("za/route/session/RouteProcessOwner.kt"), filesContaining("RouteRepository(")
            .filterNot { it.endsWith("RouteRepository.kt") })
        val activity = sources.getValue("za/route/MainActivity.kt")
        for (touched in listOf("RouteRepository", "RouteDatabase", "RouteSessionCoordinator")) {
            assertFalse("The Activity must not reference $touched", touched in activity)
        }
    }
}
