package za.route.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import za.route.MainActivity
import za.route.data.ConfigurationDraft
import za.route.data.DraftExercise
import za.route.data.RouteDatabase
import za.route.data.migration.LegacyInventory
import za.route.domain.AttemptState
import za.route.session.OwnershipState
import za.route.session.RouteProcessOwner
import za.route.session.RouteSession

/** Drives the production Activity and Compose surface against an isolated Room database. */
@RunWith(AndroidJUnit4::class)
class RouteActivityJourneyTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "activity-${UUID.randomUUID()}.db"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: RouteDatabase
    private lateinit var session: RouteSession
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule val compose = createEmptyComposeRule()

    @Before fun install() = runBlocking {
        db = Room.databaseBuilder(context, RouteDatabase::class.java, file).build()
        val owner = RouteProcessOwner(db, { LegacyInventory(emptyMap<String, Any>()) }, scope = scope,
            interfaceScope = { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) })
        RouteProcessOwner.install(owner)
        owner.start()
        session = (withTimeout(20_000) { owner.state.first { it is OwnershipState.Ready } } as OwnershipState.Ready).session
        // Short exercises keep the real-time journey brisk. They are ordinary editor-valid values.
        session.repository.saveConfiguration(ConfigurationDraft(
            listOf(DraftExercise(null, "Quick one", 1, true), DraftExercise(null, "Quick two", 1, false)), 0, false, 1_080, 10))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Today")
    }

    @After fun tearDown() {
        scenario?.close()
        RouteProcessOwner.install(null)
        scope.cancel()
        db.close()
        context.deleteDatabase(file)
    }

    private fun waitFor(text: String, timeout: Long = 30_000, substring: Boolean = false) =
        compose.waitUntil(timeout) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    private fun click(text: String) { waitFor(text); compose.onNodeWithText(text).performScrollTo().performClick() }

    @Test fun editorDraftSurvivesActivityRecreationAndPersistsThroughRoomWithAnExplicitEffectiveNote() {
        click("Edit routine & alarm")
        waitFor("Edit routine")
        compose.onNodeWithText("Saved changes apply", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("exercise-name-0").performScrollTo().performTextReplacement("Burpees")
        compose.onNodeWithTag("alarm-switch").performScrollTo().performClick()
        scenario!!.recreate()
        waitFor("Edit routine")
        compose.onNodeWithTag("exercise-name-0").assertTextContains("Burpees")
        click("Save changes")
        waitFor("Saved. The change applies", timeout = 15_000, substring = true)
        val saved = runBlocking { session.repository.configuration()!! }
        assertEquals("Burpees", saved.exercises.first().name)
        assertTrue(saved.afternoonEnabled)
        // The reminder opt-in is stored by Room, and the in-app status says the delivery is paused.
        compose.onNodeWithTag("alarm-status").assertTextContains("paused", substring = true)
    }

    @Test fun todayToEveryVariantThroughReviewSavedAndHistory() {
        // Standard (morning) and Short (afternoon) through the full interface. Priority is an editor variant too.
        for ((slot, variant) in listOf("exercise-morning" to "standard", "exercise-afternoon" to "short")) {
            compose.onNodeWithTag("tile-$slot").performClick()
            waitFor("Start routine")
            compose.onNodeWithTag("variant-$variant").performScrollTo().performClick()
            click("Start routine")
            waitFor("Confirm & save", 40_000)
            click("Confirm & save")
            waitFor("Routine saved")
            waitFor("Recorded in Route")
            click("Done")
            waitFor("Today")
        }
        waitFor("2 of 2 sessions complete")
        click("History")
        waitFor("Completed")
        compose.onAllNodesWithText("Completed").fetchSemanticsNodes().size.let { assertEquals(2, it) }
        compose.onNodeWithText("Variant  /  Short").assertExists()
        assertEquals(2, runBlocking { session.repository.history() }.size)
    }

    @Test fun leavingAndRecreatingDuringAnExerciseStopsCreditAndRequiresExplicitResume() {
        compose.onNodeWithTag("tile-exercise-morning").performClick()
        click("Start routine")
        waitFor("Get ready")
        scenario!!.moveToState(Lifecycle.State.CREATED) // onStop: the surface left the screen
        val interrupted = runBlocking { withTimeout(10_000) {
            var s = session.repository.activeCheckpoint()
            while (s?.checkpoint?.attempt?.state != AttemptState.INTERRUPTED) { kotlinx.coroutines.delay(20); s = session.repository.activeCheckpoint() }
            s
        } }!!
        val credited = interrupted.checkpoint.interval?.accountedMillis
        Thread.sleep(1_500)
        assertEquals(credited, runBlocking { session.repository.activeCheckpoint() }!!.checkpoint.interval?.accountedMillis)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        waitFor("Resume")
        assertEquals(credited, runBlocking { session.repository.activeCheckpoint() }!!.checkpoint.interval?.accountedMillis)
        click("Resume")
        waitFor("Confirm & save", 40_000)
        click("Confirm & save")
        waitFor("Routine saved")
        assertNotNull(runBlocking { session.repository.history() }.firstOrNull())
        assertNull(runBlocking { session.repository.activeCheckpoint() })
    }
}
