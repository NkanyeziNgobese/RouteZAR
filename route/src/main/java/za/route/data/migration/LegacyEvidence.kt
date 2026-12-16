package za.route.data.migration

import kotlinx.serialization.Serializable
import za.route.Move
import za.route.Plan
import za.route.Slot
import za.route.Variant
import za.route.domain.ExerciseId
import za.route.domain.ExerciseSeed
import za.route.domain.ExerciseTarget
import za.route.domain.OccurrenceId
import za.route.domain.RoutineDefinition
import za.route.domain.VariantDefinition
import za.route.domain.VariantVersionId

@Serializable
internal data class LegacyRoutine(val moves: List<Move>, val restSeconds: Int) {
    /** The prototype has no movement IDs. Scope them to an exact recovered configuration. */
    fun editableDefinition(configurationId: String): RoutineDefinition {
        val plan = Plan(moves = moves, rest = restSeconds)
        val exerciseIds = moves.indices.map { ExerciseId("$configurationId:exercise:$it") }
        val variants = Variant.entries.mapNotNull { variant ->
            val id = when (variant) {
                Variant.Standard -> ExerciseSeed.standard
                Variant.Short -> ExerciseSeed.short
                Variant.Priority -> ExerciseSeed.priority
            }
            val indices = moves.indices.filter { variant != Variant.Priority || moves[it].priority }
            val targets = indices.zip(plan.select(variant)).map { (index, move) ->
                ExerciseTarget(exerciseIds[index], move.name, move.seconds)
            }
            if (targets.isEmpty()) null else VariantDefinition(
                id, VariantVersionId("$configurationId:${id.value}"), variant.name, targets, restSeconds,
            )
        }
        return RoutineDefinition(ExerciseSeed.routine.id, ExerciseSeed.habit.id, ExerciseSeed.routine.name, variants)
    }
}

@Serializable
internal data class LegacySchedule(val afternoonEnabled: Boolean, val afternoonMinute: Int, val preparationMinutes: Int)

@Serializable
internal data class LegacyDefinition(val variant: Variant, val selectedMoves: List<Move>, val restSeconds: Int?)

@Serializable
internal data class LegacyProgress(
    val startedAt: Long,
    val completedTargets: Int,
    val resting: Boolean,
    val paused: Boolean,
    val settledCurrentMillis: Long?,
    val recordedRestMillis: List<Long>?,
    val skipCount: Int?,
    val pauseCount: Int?,
)

@Serializable
internal data class LegacyCompletion(val progress: LegacyProgress, val submittedAt: Long, val effort: Int?)

@Serializable
internal data class LegacyPrompt(val signal: String, val nextDeadline: Long, val acknowledgedAt: Long?, val dispatchCount: Int)

@Serializable
internal data class LegacyAlarmHint(val installedFor: Long?, val daily: Boolean?, val configuredMinuteAtInstall: Int?)

internal enum class LegacyKind {
    CURRENT_ROUTINE, CURRENT_SCHEDULE, SELECTED_DEFINITION, COMPLETION, OVERRIDE,
    PENDING_REVIEW, PARTIAL_SESSION, PROMPT, ALARM_HINT, SYNC_MARKER,
}

internal enum class LegacyDisposition { IMPORTED, DUPLICATE, UNRESOLVED, REJECTED }

internal fun Slot.occurrence(date: String) =
    OccurrenceId(if (this == Slot.Morning) ExerciseSeed.morning.id else ExerciseSeed.afternoon.id, date)
