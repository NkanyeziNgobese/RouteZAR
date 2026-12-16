package za.route.domain

import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class DomainTest {
    private val now = 1765836000000L // 2025-12-16 02:00 Johannesburg
    private val seed = ExerciseSeed
    private fun ledger() = Ledger().materialize(seed.morning, seed.routine, now)
    private fun id(t: OccurrenceTemplate = seed.morning) = OccurrenceId(t.id, JohannesburgDay.at(now))
    private fun attempt(n: String) = AttemptId(n)
    private fun rejects(block: () -> Unit) { try { block(); fail("expected rejection") } catch (_: IllegalArgumentException) {} }

    @Test fun reconstructionAndSeedVariants() {
        assertEquals(OccurrenceId(TemplateId("exercise-morning"), JohannesburgDay.at(now)), id())
        assertEquals(ledger().occurrences.keys, ledger().occurrences.keys)
        assertEquals(listOf("Standard", "Short", "Priority"), seed.routine.variants.map { it.name })
        assertEquals(listOf(30, 30, 30, 23, 30), seed.routine.variants[1].targets.map { it.seconds })
        assertEquals(listOf("Jumping jacks", "Squats"), seed.routine.variants[2].targets.map { it.name })
        assertNull(seed.habit.binding); assertNull(seed.morning.binding); assertNull(seed.afternoon.binding)
    }
    @Test fun johannesburgBoundaryIgnoresDeviceZone() {
        val original = TimeZone.getDefault()
        try {
            val before = 1765835999999L
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"))
            val day = JohannesburgDay.at(before)
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            assertEquals(day, JohannesburgDay.at(before))
            assertEquals("2025-12-15", day)
            assertEquals("2025-12-16", JohannesburgDay.at(before + 1))
        } finally { TimeZone.setDefault(original) }
    }
    @Test fun duplicateAndEditsPreserveSnapshots() {
        val mutable = mutableListOf(ExerciseTarget(ExerciseId("x"), "Old", 20))
        val old = VariantDefinition(VariantId("v"), VariantVersionId("v1"), "Old", mutable, 10)
        val routine = RoutineDefinition(seed.routine.id, seed.habit.id, "Old routine", listOf(old))
        val original = Ledger().materialize(seed.morning, routine, now).start(id(), old.id, now, attempt("a"))
        mutable[0] = mutable[0].copy(name = "Changed")
        val new = VariantDefinition(old.id, VariantVersionId("v2"), "New", mutable, 5)
        val edited = RoutineDefinition(routine.id, routine.habitId, "New routine", listOf(new))
        val result = original.materialize(seed.morning.copy(name = "Edited", minuteOfDay = 500), edited, now)
        assertSame(original, result)
        assertEquals("Old", result.attempts.getValue(attempt("a")).definition.targets.single().name)
        assertEquals(VariantVersionId("v1"), result.occurrences.getValue(id()).routine.variants.single().versionId)
        val tomorrow = result.materialize(seed.morning.copy(name = "Edited", minuteOfDay = 500), edited, now + 86400000)
        assertEquals(2, tomorrow.occurrences.size)
        assertEquals("New", tomorrow.occurrences.getValue(OccurrenceId(id().templateId, JohannesburgDay.at(now + 86400000))).routine.variants.single().name)
    }
    @Test fun outstandingRetryAndSingleActiveAttempt() {
        val other = seed.morning.copy(id = TemplateId("other"), name = "Other")
        var l = ledger().materialize(seed.afternoon, seed.routine, now).materialize(other, seed.routine, now)
        assertEquals(3, l.occurrences.size)
        l = l.start(id(), seed.standard, now, attempt("first"))
        rejects { l.start(id(seed.afternoon), seed.standard, now, attempt("second")) }
        l = l.transition(attempt("first"), AttemptState.ABANDONED).start(id(), seed.short, now, attempt("second"))
        assertEquals(id(), l.attempts.getValue(attempt("second")).occurrenceId)
        assertEquals(AttemptState.ABANDONED, l.attempts.getValue(attempt("first")).state)
        assertEquals(OccurrenceOutcome.OPEN, l.occurrences.getValue(id(seed.afternoon)).outcome)
        rejects { l.start(id(), seed.standard, now, attempt("first")) }
    }
    @Test fun completionRequiresReviewOpenAndSameDay() {
        var l = ledger().start(id(), seed.standard, now, attempt("a"))
        rejects { l.submit(attempt("a"), now) }
        l = l.transition(attempt("a"), AttemptState.REVIEW_READY)
        rejects { l.submit(attempt("a"), now + 86400000) }
        val completed = l.submit(attempt("a"), now, CompletionId("c"))
        assertEquals(OccurrenceOutcome.COMPLETED, completed.occurrences.getValue(id()).outcome)
        rejects { completed.submit(attempt("a"), now) }
        val overridden = l.close(id(), OccurrenceOutcome.OVERRIDDEN)
        assertTrue(overridden.completions.isEmpty())
        rejects { overridden.submit(attempt("a"), now) }
        val expired = l.transition(attempt("a"), AttemptState.EXPIRED)
        rejects { expired.submit(attempt("a"), now) }
        val abandoned = l.transition(attempt("a"), AttemptState.ABANDONED)
        rejects { abandoned.submit(attempt("a"), now) }
        assertTrue(l.close(id(), OccurrenceOutcome.MISSED).completions.isEmpty())
    }
    @Test fun onlyExplicitBoundOccurrenceCanSatisfyPrerequisite() {
        val binding = PrerequisiteBinding(BindingId("practice"), "practice", seed.morning.id)
        rejects { seed.afternoon.copy(binding = binding) }
        val morning = seed.morning.copy(binding = binding)
        var l = Ledger().materialize(morning, seed.routine, now).materialize(seed.afternoon, seed.routine, now)
        l = l.start(id(seed.afternoon), seed.priority, now, attempt("pm"))
            .transition(attempt("pm"), AttemptState.REVIEW_READY).submit(attempt("pm"), now)
        assertFalse(l.satisfies(binding.id, id(seed.afternoon)))
        assertFalse(l.satisfies(binding.id, id(morning)))
        l = l.start(id(morning), seed.standard, now, attempt("am"))
            .transition(attempt("am"), AttemptState.REVIEW_READY).submit(attempt("am"), now)
        assertTrue(l.satisfies(binding.id, id(morning)))
        assertFalse(l.satisfies(BindingId("other"), id(morning)))
    }
}

