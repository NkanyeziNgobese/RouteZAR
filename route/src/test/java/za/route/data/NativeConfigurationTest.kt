package za.route.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import za.route.Move
import za.route.Plan
import za.route.data.migration.LegacyConfiguration
import za.route.data.migration.LegacyRoutine
import za.route.data.migration.LegacySchedule
import za.route.domain.ExerciseSeed

class NativeConfigurationTest {
    private fun legacy(vararg moves: Move, rest: Int = 10) =
        LegacyConfiguration("legacy-fact", LegacyRoutine(moves.toList(), rest), LegacySchedule(true, 1_000, 7))

    @Test fun freshInstallUsesTheLiteralSeedIdentitiesAndSeedVariants() {
        val initial = NativeConfiguration.initial(null, 0, "SEED")
        assertEquals(listOf("jumping-jacks", "push-ups", "squats", "plank", "high-knees"), initial.exercises.map { it.id })
        val variants = initial.routineDefinition().variants
        assertEquals(listOf("standard", "short", "priority"), variants.map { it.id.value })
        assertEquals(listOf("jumping-jacks", "squats"), variants.last().targets.map { it.exerciseId.value })
        assertEquals(30, variants[1].targets.first().seconds)
        assertEquals(23, variants[1].targets[3].seconds)
    }

    @Test fun legacyEvidenceReceivesNewOpaqueIdentitiesNotContentDerivedOnes() {
        val moves = arrayOf(Move("Burpees", 30, true), Move("Lunges", 40))
        val ids = generateSequence(0) { it + 1 }.map { "ex-$it" }.iterator()
        val first = NativeConfiguration.initial(legacy(*moves), 0, "L") { ids.next() }
        val second = NativeConfiguration.initial(legacy(*moves), 0, "L")
        assertEquals(listOf("ex-0", "ex-1"), first.exercises.map { it.id })
        // The same content initialized twice does not repeat an identity: nothing is derived from content.
        assertTrue(second.exercises.map { it.id }.none { it in first.exercises.map { e -> e.id } })
        assertTrue(second.exercises.all { it.id.startsWith("ex-") && !it.id.contains("editable") && !it.id.contains("Burpees") })
        assertEquals(7, second.preparationMinutes)
        assertTrue(second.afternoonEnabled)
    }

    @Test fun anUnchangedPrototypeRoutineKeepsTheSeedIdentities() {
        val initial = NativeConfiguration.initial(legacy(*Plan().moves.toTypedArray()), 0, "L")
        assertEquals(NativeConfiguration.initial(null, 0, "S").exercises.map { it.id }, initial.exercises.map { it.id })
    }

    @Test fun importedConfigurationWithoutPriorityOrWithinImporterBoundsIsPreserved() {
        val imported = NativeConfiguration.initial(legacy(*Array(14) { Move("Move $it", 3_599) }), 0, "L")
        assertEquals(14, imported.exercises.size)
        assertEquals(3_599, imported.exercises.first().seconds)
        val variants = imported.routineDefinition().variants
        assertEquals(listOf("standard", "short"), variants.map { it.id.value })
        assertNull(variants.firstOrNull { it.id == ExerciseSeed.priority })
    }

    @Test fun versionIdentitiesFollowTheRoutineRevisionOnly() {
        val base = NativeConfiguration.initial(null, 0, "S")
        val later = base.copy(revision = 2, afternoonMinute = 900)
        assertEquals(base.routineDefinition().variants.map { it.versionId }, later.routineDefinition().variants.map { it.versionId })
        val edited = base.copy(revision = 3, routineRevision = 2)
        assertNotEquals(base.routineDefinition().variants.first().versionId, edited.routineDefinition().variants.first().versionId)
        assertEquals(base.routineDefinition().variants.map { it.id }, edited.routineDefinition().variants.map { it.id })
    }

    @Test fun editorValidationRejectsUnsafeDrafts() {
        val ok = NativeConfiguration.initial(null, 0, "S").draft()
        ok.validate()
        listOf(
            ok.copy(exercises = emptyList()),
            ok.copy(exercises = ok.exercises.map { it.copy(priority = false) }),
            ok.copy(exercises = ok.exercises.mapIndexed { i, e -> if (i == 0) e.copy(name = " ") else e }),
            ok.copy(exercises = ok.exercises.mapIndexed { i, e -> if (i == 0) e.copy(seconds = 0) else e }),
            ok.copy(exercises = ok.exercises.map { it.copy(id = "same") }),
            ok.copy(restSeconds = 301),
            ok.copy(preparationMinutes = 0),
        ).forEach {
            try { it.validate(); fail("Draft should be rejected") } catch (_: IllegalArgumentException) { }
        }
        assertFalse(ok.exercises.any { it.id == null })
    }
}
