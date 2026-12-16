package za.route.data.migration

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.route.Entry
import za.route.Journal
import za.route.Move
import za.route.Plan
import za.route.Prompt
import za.route.Session
import za.route.Signal
import za.route.Slot
import za.route.Variant
import za.route.domain.ExerciseSeed

class LegacyDecoderTest {
    @Test fun emptyInventoryCreatesNoFactsOrObservations() {
        val result = decode(emptyMap<String, Any>())
        assertTrue(result.facts.isEmpty())
        assertTrue(result.observations.isEmpty())
    }

    @Test fun realSerializerDefaultsAndEditableConfigurationStaySeparateFromHistory() {
        val morning = reviewed(Slot.Morning, start).copy(moves = listOf(Move("Historical extension", 17)))
        val afternoon = reviewed(Slot.Afternoon, start + 4000)
        val prompt = Prompt(Signal.Finish, start + 20_000, start + 2_000, 3)
        val plan = Plan(listOf(Move("Edited", 21, true), Move("Second", 10)), 15, true, 1040, 12)
        val journal = Journal(day, plan, entries = listOf(
            Entry(morning, start + 3000, null, null), Entry(afternoon, start + 8000, 7, prompt),
        ), overrides = listOf(start + 3500), syncedDay = day)
        val decoded = decode(mapOf("journal" to Json.encodeToString(journal), "next" to start + 20_000,
            "daily" to false, "minute" to 1040, "unrecognized" to setOf("b", "a")))
        val routine = decoded.ofKind(LegacyKind.CURRENT_ROUTINE).single()
        val definition = Json.decodeFromString<LegacyRoutine>(routine.payload).editableDefinition(routine.id)
        assertEquals(listOf("Edited", "Second"), definition.variants[0].targets.map { it.name })
        assertEquals(listOf(11, 5), definition.variants[1].targets.map { it.seconds })
        assertEquals(listOf(21), definition.variants[2].targets.map { it.seconds })
        assertEquals(definition.variants[0].targets[0].exerciseId, definition.variants[2].targets.single().exerciseId)
        assertEquals(15, definition.variants[0].restSeconds)
        assertEquals(LegacySchedule(true, 1040, 12),
            Json.decodeFromString<LegacySchedule>(decoded.ofKind(LegacyKind.CURRENT_SCHEDULE).single().payload))
        val completions = decoded.ofKind(LegacyKind.COMPLETION)
        assertEquals(setOf(ExerciseSeed.morning.id.value, ExerciseSeed.afternoon.id.value), completions.map { it.templateId }.toSet())
        assertEquals(setOf(day), completions.map { it.serviceDate }.toSet())
        val selected = decoded.facts.single { it.id == completions.first().definitionId }
        assertEquals(Move("Historical extension", 17), Json.decodeFromString<LegacyDefinition>(selected.payload).selectedMoves.single())
        assertEquals(prompt.at, Json.decodeFromString<LegacyPrompt>(decoded.ofKind(LegacyKind.PROMPT).single().payload).nextDeadline)
        assertEquals(1, decoded.ofKind(LegacyKind.SYNC_MARKER).size)
        assertEquals(1, decoded.ofKind(LegacyKind.ALARM_HINT).size)
        assertNull(outcomeConflict(completions.takeLast(1) + decoded.ofKind(LegacyKind.OVERRIDE)))
        assertTrue(decoded.observations.any { it.locator == "preferences.unknown[unrecognized]" })
        val defaults = decode(mapOf("journal" to Json.encodeToString(Journal(day))))
        assertEquals(Plan().moves, Json.decodeFromString<LegacyRoutine>(defaults.ofKind(LegacyKind.CURRENT_ROUTINE).single().payload).moves)
    }

    @Test fun independentRecordsSurviveMalformedSessionAndJournalItems() {
        val entry = Json.encodeToString(Entry(reviewed(Slot.Morning, start), start + 10_000, null, null))
        val journal = """{"day":"2026-02-30","plan":{"rest":-1,"minute":1100},"entries":[null,$entry,$entry,
            {"session":{"slot":"Unknown"},"end":$start},{"session":{},"end":"$start"}],
            "overrides":[0,${start + 20000}],"syncedDay":"2026-02-31"}"""
        val decoded = decode(mapOf("journal" to journal, "session" to "{invalid", "next" to 2))
        assertEquals(1, decoded.ofKind(LegacyKind.COMPLETION).size)
        assertEquals(1, decoded.ofKind(LegacyKind.OVERRIDE).size)
        assertTrue(decoded.ofKind(LegacyKind.CURRENT_ROUTINE).isEmpty())
        assertEquals(1, decoded.ofKind(LegacyKind.CURRENT_SCHEDULE).size)
        for (locator in listOf("session", "journal.day", "journal.entries[0]", "journal.entries[3].session",
            "journal.entries[4].end", "journal.overrides[0]", "journal.syncedDay", "next")) {
            assertEquals(locator, LegacyDisposition.REJECTED.name, decoded.observations.single { it.locator == locator }.disposition)
        }
        assertEquals(LegacyDisposition.DUPLICATE.name,
            decoded.observations.single { it.locator == "journal.entries[2]" }.disposition)
    }

    @Test fun explicitWallClockContradictionsNeverCreateHistoryOutcomes() {
        // UTC 22:00 starts the next Johannesburg service date.
        val beforeMidnight = 1797458399000L
        val first = Entry(reviewed(Slot.Afternoon, beforeMidnight), beforeMidnight + 1000, null, null)
        val backwards = Entry(reviewed(Slot.Morning, start), start - 1, null, null)
        val unsupported = Entry(reviewed(Slot.Morning, start).copy(index = 0), start + 3000, null, null)
        val decoded = decode(mapOf("journal" to Json.encodeToString(Journal(day, entries = listOf(first, backwards, unsupported)))))
        assertTrue(decoded.ofKind(LegacyKind.COMPLETION).isEmpty())
        for (index in 0..2) {
            assertEquals(LegacyDisposition.UNRESOLVED.name,
                decoded.observations.single { it.locator == "journal.entries[$index]" }.disposition)
        }
    }

    @Test fun snapshotIdsAreStableAndMissingMeasurementsStayAbsent() {
        val pending = reviewed(Slot.Morning, start)
        val journal = Json.encodeToString(Journal(day, entries = listOf(
            Entry(reviewed(Slot.Afternoon, start), start + 9000, null, null),
        )))
        val source = mapOf("session" to Json.encodeToString(pending), "journal" to journal, "x" to setOf("b", "a"))
        val reordered = mapOf("x" to setOf("a", "b"), "journal" to journal, "session" to Json.encodeToString(pending))
        assertEquals(LegacyInventory(source).fingerprint, LegacyInventory(reordered).fingerprint)
        assertNotEquals(LegacyInventory(mapOf("minute" to 10)).fingerprint, LegacyInventory(mapOf("minute" to 10L)).fingerprint)
        val decoded = decode(source)
        assertEquals(decoded, decode(reordered))
        val review = decoded.ofKind(LegacyKind.PENDING_REVIEW).single()
        val committed = decoded.ofKind(LegacyKind.COMPLETION).single()
        assertEquals(review.definitionId, committed.definitionId)
        assertNotEquals(review.attemptId, committed.attemptId)
        val progress = Json.decodeFromString<LegacyProgress>(review.payload)
        assertEquals(1, progress.completedTargets)
        assertNull(progress.settledCurrentMillis)
        assertNull(progress.recordedRestMillis)
        assertNull(progress.skipCount)
        assertFalse(review.payload.contains("present", ignoreCase = true))
        assertFalse(review.payload.contains("countdown", ignoreCase = true))
    }

    @Test fun snapshotsReportBadRestEvidenceAndRetainKnownPartialProgress() {
        val partial = reviewed(Slot.Morning, start).copy(index = 0, elapsed = 1250, paused = true,
            rests = listOf(5), skips = 1, pauses = 2)
        val decoded = decode(mapOf("journal" to Json.encodeToString(Journal(day)), "session" to Json.encodeToString(partial)))
        val progress = Json.decodeFromString<LegacyProgress>(decoded.ofKind(LegacyKind.PARTIAL_SESSION).single().payload)
        assertEquals(1250L, progress.settledCurrentMillis)
        assertEquals(2, progress.pauseCount)
        assertNull(progress.recordedRestMillis)
        assertNull(progress.skipCount)
        assertTrue(decoded.observations.any { it.locator == "session.rests" && it.disposition == LegacyDisposition.REJECTED.name })
    }

    private fun decode(values: Map<String, *>) = LegacyDecoder(LegacyInventory(values)).decode()
    private fun DecodedLegacy.ofKind(kind: LegacyKind) = facts.filter { it.kind == kind.name }

    private fun reviewed(slot: Slot, at: Long) =
        Session(slot, Variant.Standard, at, listOf(Move("Synthetic squat", 8)), 10, index = 1)

    private companion object {
        const val day = "2026-12-16"
        const val start = 1797408000000L
    }
}
