package za.route.domain

import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

// Opaque, persisted identifiers: names and mutable definitions are never identity inputs.
data class HabitId(val value: String)
data class RoutineId(val value: String)
data class ExerciseId(val value: String)
data class VariantId(val value: String)
data class VariantVersionId(val value: String)
data class TemplateId(val value: String)
data class AttemptId(val value: String)
data class CompletionId(val value: String)
data class BindingId(val value: String)
data class OccurrenceId(val templateId: TemplateId, val serviceDate: String)

object JohannesburgDay {
    fun at(epochMillis: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Africa/Johannesburg")
    }.format(Date(epochMillis))
}

enum class ExecutionKind { GUIDED_EXERCISE }
enum class AlarmPolicy { NONE, PERSISTENT_WHEN_ENABLED }
enum class OccurrenceOutcome { OPEN, COMPLETED, MISSED, OVERRIDDEN }
enum class AttemptState { RUNNING_WORK, RUNNING_REST, PAUSED, INTERRUPTED, REVIEW_READY, SUBMITTED, ABANDONED, EXPIRED }

data class PrerequisiteBinding(val id: BindingId, val externalKey: String, val templateId: TemplateId)
data class Habit(val id: HabitId, val name: String, val executionKind: ExecutionKind, val binding: PrerequisiteBinding? = null)
data class ExerciseTarget(val exerciseId: ExerciseId, val name: String, val seconds: Int) {
    init { require(seconds > 0) }
}

/** Immutable definition: copy the supplied collection so later editor changes cannot rewrite history. */
class VariantDefinition(val id: VariantId, val versionId: VariantVersionId, val name: String,
                        targets: List<ExerciseTarget>, val restSeconds: Int) {
    val targets: List<ExerciseTarget> = Collections.unmodifiableList(ArrayList(targets))
    init { require(this.targets.isNotEmpty() && restSeconds >= 0) }
    override fun equals(other: Any?) = other is VariantDefinition && id == other.id && versionId == other.versionId && name == other.name && targets == other.targets && restSeconds == other.restSeconds
    override fun hashCode() = listOf(id, versionId, name, targets, restSeconds).hashCode()
}
class RoutineDefinition(val id: RoutineId, val habitId: HabitId, val name: String, variants: List<VariantDefinition>) {
    val variants: List<VariantDefinition> = Collections.unmodifiableList(ArrayList(variants))
    init { require(this.variants.isNotEmpty() && this.variants.map { it.id }.distinct().size == this.variants.size) }
}
data class OccurrenceTemplate(val id: TemplateId, val habitId: HabitId, val routineId: RoutineId,
                              val name: String, val alarmPolicy: AlarmPolicy, val minuteOfDay: Int?,
                              val binding: PrerequisiteBinding? = null) {
    init { require((minuteOfDay == null || minuteOfDay in 0..1439) && (binding == null || binding.templateId == id)) }
}
/** Captures the schedule and routine definition at materialisation, independently of later edits. */
data class Occurrence(val id: OccurrenceId, val template: OccurrenceTemplate, val routine: RoutineDefinition,
                      val outcome: OccurrenceOutcome = OccurrenceOutcome.OPEN) {
    init { require(id.templateId == template.id && template.routineId == routine.id && template.habitId == routine.habitId) }
}
data class Attempt(val id: AttemptId, val occurrenceId: OccurrenceId, val definition: VariantDefinition,
                   val state: AttemptState)
data class Completion(val id: CompletionId, val occurrenceId: OccurrenceId, val attemptId: AttemptId)

/** Pure in-memory model. Persistence and transactional concurrency belong to the later repository task. */
class Ledger private constructor(
    occurrences: Map<OccurrenceId, Occurrence>, attempts: Map<AttemptId, Attempt>, completions: Map<OccurrenceId, Completion>
) {
    val occurrences: Map<OccurrenceId, Occurrence> = Collections.unmodifiableMap(LinkedHashMap(occurrences))
    val attempts: Map<AttemptId, Attempt> = Collections.unmodifiableMap(LinkedHashMap(attempts))
    val completions: Map<OccurrenceId, Completion> = Collections.unmodifiableMap(LinkedHashMap(completions))
    constructor() : this(emptyMap(), emptyMap(), emptyMap())

    fun materialize(template: OccurrenceTemplate, routine: RoutineDefinition, now: Long): Ledger {
        val id = OccurrenceId(template.id, JohannesburgDay.at(now))
        if (id in occurrences) return this
        return Ledger(occurrences + (id to Occurrence(id, template, routine)), attempts, completions)
    }
    fun start(id: OccurrenceId, variant: VariantId, now: Long, attemptId: AttemptId = AttemptId(UUID.randomUUID().toString())): Ledger {
        val occurrence = requireNotNull(occurrences[id])
        require(occurrence.outcome == OccurrenceOutcome.OPEN && id.serviceDate == JohannesburgDay.at(now))
        require(attemptId !in attempts && attempts.values.none { it.state in activeStates })
        val definition = occurrence.routine.variants.single { it.id == variant }
        return Ledger(occurrences, attempts + (attemptId to Attempt(attemptId, id, definition, AttemptState.RUNNING_WORK)), completions)
    }
    /** State changes describe lifecycle only; the future guided engine must establish review readiness. */
    fun transition(id: AttemptId, next: AttemptState): Ledger {
        val attempt = requireNotNull(attempts[id])
        require(next in allowedNext(attempt.state))
        require(occurrences.getValue(attempt.occurrenceId).outcome == OccurrenceOutcome.OPEN)
        return Ledger(occurrences, attempts + (id to attempt.copy(state = next)), completions)
    }
    fun submit(id: AttemptId, now: Long, completionId: CompletionId = CompletionId(UUID.randomUUID().toString())): Ledger {
        val attempt = requireNotNull(attempts[id])
        val occurrence = occurrences.getValue(attempt.occurrenceId)
        require(attempt.state == AttemptState.REVIEW_READY && occurrence.outcome == OccurrenceOutcome.OPEN &&
            occurrence.id.serviceDate == JohannesburgDay.at(now) && occurrence.id !in completions &&
            completions.values.none { it.id == completionId })
        return Ledger(occurrences + (occurrence.id to occurrence.copy(outcome = OccurrenceOutcome.COMPLETED)),
            attempts + (id to attempt.copy(state = AttemptState.SUBMITTED)),
            completions + (occurrence.id to Completion(completionId, occurrence.id, id)))
    }
    fun close(id: OccurrenceId, outcome: OccurrenceOutcome): Ledger {
        require(outcome == OccurrenceOutcome.MISSED || outcome == OccurrenceOutcome.OVERRIDDEN)
        val occurrence = occurrences.getValue(id)
        require(occurrence.outcome == OccurrenceOutcome.OPEN)
        val updated = attempts.mapValues { (_, a) ->
            if (a.occurrenceId == id && a.state in activeStates) a.copy(state = AttemptState.EXPIRED) else a
        }
        return Ledger(occurrences + (id to occurrence.copy(outcome = outcome)), updated, completions)
    }
    fun satisfies(binding: BindingId, id: OccurrenceId): Boolean =
        occurrences[id]?.template?.binding?.id == binding && completions.containsKey(id)

    companion object {
        private val activeStates = setOf(AttemptState.RUNNING_WORK, AttemptState.RUNNING_REST, AttemptState.PAUSED, AttemptState.INTERRUPTED, AttemptState.REVIEW_READY)
        private fun allowedNext(state: AttemptState): Set<AttemptState> = when (state) {
            AttemptState.RUNNING_WORK -> setOf(AttemptState.RUNNING_REST, AttemptState.PAUSED, AttemptState.INTERRUPTED, AttemptState.REVIEW_READY, AttemptState.ABANDONED, AttemptState.EXPIRED)
            AttemptState.RUNNING_REST -> setOf(AttemptState.RUNNING_WORK, AttemptState.PAUSED, AttemptState.INTERRUPTED, AttemptState.ABANDONED, AttemptState.EXPIRED)
            AttemptState.PAUSED, AttemptState.INTERRUPTED -> setOf(AttemptState.RUNNING_WORK, AttemptState.RUNNING_REST, AttemptState.ABANDONED, AttemptState.EXPIRED)
            AttemptState.REVIEW_READY -> setOf(AttemptState.ABANDONED, AttemptState.EXPIRED)
            else -> emptySet()
        }
    }
}

/** Stable seed IDs are literals, not generated when the app reconstructs the definitions. */
object ExerciseSeed {
    val habit = Habit(HabitId("exercise"), "Exercise", ExecutionKind.GUIDED_EXERCISE)
    private val targets = listOf(ExerciseTarget(ExerciseId("jumping-jacks"), "Jumping jacks", 60),
        ExerciseTarget(ExerciseId("push-ups"), "Push-ups", 60), ExerciseTarget(ExerciseId("squats"), "Squats", 60),
        ExerciseTarget(ExerciseId("plank"), "Plank", 45), ExerciseTarget(ExerciseId("high-knees"), "High knees", 60))
    val standard = VariantId("standard")
    val short = VariantId("short")
    val priority = VariantId("priority")
    val routine = RoutineDefinition(RoutineId("exercise-routine"), habit.id, "Exercise routine", listOf(
        VariantDefinition(standard, VariantVersionId("standard-v1"), "Standard", targets, 10),
        VariantDefinition(short, VariantVersionId("short-v1"), "Short", targets.map { it.copy(seconds = (it.seconds + 1) / 2) }, 10),
        VariantDefinition(priority, VariantVersionId("priority-v1"), "Priority", listOf(targets[0], targets[2]), 10)))
    val morning = OccurrenceTemplate(TemplateId("exercise-morning"), habit.id, routine.id, "Morning", AlarmPolicy.NONE, null)
    val afternoon = OccurrenceTemplate(TemplateId("exercise-afternoon"), habit.id, routine.id, "Afternoon", AlarmPolicy.PERSISTENT_WHEN_ENABLED, 18 * 60)
}

