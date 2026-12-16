package za.route.data

import za.route.domain.BindingId
import za.route.domain.ExerciseId
import za.route.domain.ExerciseTarget
import za.route.domain.Habit
import za.route.domain.HabitId
import za.route.domain.JohannesburgDay
import za.route.domain.Occurrence
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.OccurrenceTemplate
import za.route.domain.PrerequisiteBinding
import za.route.domain.RoutineDefinition
import za.route.domain.RoutineId
import za.route.domain.TemplateId
import za.route.domain.VariantDefinition
import za.route.domain.VariantId
import za.route.domain.VariantVersionId

internal class DefinitionStore(private val dao: RouteDao) {
    fun register(habit: Habit, routine: RoutineDefinition) {
        require(habit.id == routine.habitId)
        require(habit.id.value.isNotBlank() && routine.id.value.isNotBlank())
        val habitRow = HabitRow(habit.id.value, habit.name, habit.executionKind)
        val existingHabit = dao.habit(habitRow.id)
        if (existingHabit == null) {
            dao.insert(habitRow)
        } else {
            require(existingHabit.kind == habitRow.kind) { "Habit identity has a different execution kind" }
            if (existingHabit.name != habitRow.name) dao.renameHabit(habitRow.id, habitRow.name)
        }

        val routineRow = RoutineRow(routine.id.value, habit.id.value)
        val existingRoutine = dao.routine(routineRow.id)
        if (existingRoutine == null) dao.insert(routineRow)
        else require(existingRoutine == routineRow) { "Routine identity belongs to another habit" }

        routine.variants.forEach { definition ->
            require(definition.id.value.isNotBlank() && definition.versionId.value.isNotBlank())
            val variant = VariantRow(definition.id.value, routineRow.id)
            val existingVariant = dao.variant(variant.id)
            if (existingVariant == null) dao.insert(variant)
            else require(existingVariant == variant) { "Variant identity belongs to another routine" }

            val version = VariantVersionRow(definition.versionId.value, variant.id, definition.name, definition.restSeconds)
            val existingVersion = dao.version(version.id)
            if (existingVersion == null) {
                val targets = definition.targets.mapIndexed { position, target ->
                    val id = target.exerciseId.value
                    require(id.isNotBlank())
                    if (dao.exercise(id) == null) dao.insert(ExerciseRow(id))
                    ExerciseTargetRow(version.id, position, id, target.name, target.seconds)
                }
                dao.insert(version)
                dao.insertTargets(targets)
            } else {
                require(existingVersion == version && readVersion(version.id) == definition) {
                    "Immutable definition version ${version.id} was reused with different contents"
                }
            }
        }
    }

    fun materialize(habit: Habit, template: OccurrenceTemplate, routine: RoutineDefinition, at: Long): Occurrence {
        val id = OccurrenceId(template.id, JohannesburgDay.at(at))
        Occurrence(id, template, routine) // Check domain relationships before looking up the key.
        require(habit.id == template.habitId && template.id.value.isNotBlank())
        dao.occurrence(id.templateId.value, id.serviceDate)?.let { existing ->
            val snapshot = readOccurrence(existing)
            require(snapshot.routine.id == routine.id && snapshot.routine.habitId == habit.id)
            return snapshot
        }
        register(habit, routine)
        val identity = TemplateRow(template.id.value, routine.id.value)
        val existingTemplate = dao.template(identity.id)
        if (existingTemplate == null) dao.insert(identity)
        else require(existingTemplate == identity) { "Template identity belongs to another routine" }

        val binding = template.binding
        if (binding != null) {
            require(binding.id.value.isNotBlank() && binding.externalKey.isNotBlank())
            val row = BindingRow(binding.id.value, template.id.value, binding.externalKey)
            val existing = dao.binding(row.id)
            if (existing == null) dao.insert(row)
            else require(existing == row) { "Binding identity was reused for a different prerequisite" }
        }
        val row = OccurrenceRow(
            template.id.value, id.serviceDate, template.name, routine.name,
            template.alarmPolicy, template.minuteOfDay, binding?.id?.value, at, OccurrenceOutcome.OPEN, null,
        )
        dao.insert(row)
        dao.insertOccurrenceVersions(routine.variants.mapIndexed { position, definition ->
            OccurrenceVersionRow(row.templateId, row.serviceDate, definition.versionId.value, position)
        })
        return readOccurrence(row)
    }

    fun readOccurrence(row: OccurrenceRow): Occurrence {
        val template = dao.template(row.templateId) ?: throw InvalidRouteEvidence("Missing template ${row.templateId}")
        val routine = dao.routine(template.routineId) ?: throw InvalidRouteEvidence("Missing routine ${template.routineId}")
        val habitId = HabitId(routine.habitId)
        val templateId = TemplateId(row.templateId)
        val routineId = RoutineId(routine.id)
        val binding = row.bindingId?.let { id ->
            val stored = dao.binding(id) ?: throw InvalidRouteEvidence("Missing binding $id")
            evidence(stored.templateId == template.id) { "Binding belongs to another template" }
            PrerequisiteBinding(BindingId(id), stored.externalKey, templateId)
        }
        val variants = dao.occurrenceVersions(row.templateId, row.serviceDate).mapIndexed { position, link ->
            evidence(link.position == position) { "Occurrence definition order has gaps" }
            val definition = readVersion(link.versionId)
            evidence(dao.variant(definition.id.value)?.routineId == routine.id) { "Version belongs to another routine" }
            definition
        }
        val closed = row.closedAtWallMillis
        evidence(row.serviceDate == JohannesburgDay.at(row.materializedAtWallMillis) &&
            (row.outcome == OccurrenceOutcome.OPEN) == (closed == null) &&
            (row.minuteOfDay == null || row.minuteOfDay in 0..1439) &&
            variants.isNotEmpty() && variants.distinctBy { it.id }.size == variants.size
        ) { "Invalid occurrence snapshot" }
        val completion = dao.completionForOccurrence(row.templateId, row.serviceDate)
        evidence((row.outcome == OccurrenceOutcome.COMPLETED) == (completion != null) &&
            (completion == null || completion.confirmedAtWallMillis == closed)
        ) { "Occurrence outcome disagrees with its completion" }
        return Occurrence(
            OccurrenceId(templateId, row.serviceDate),
            OccurrenceTemplate(templateId, habitId, routineId, row.templateName, row.alarmPolicy, row.minuteOfDay, binding),
            RoutineDefinition(routineId, habitId, row.routineName, variants),
            row.outcome,
        )
    }

    private fun readVersion(id: String): VariantDefinition {
        val version = dao.version(id) ?: throw InvalidRouteEvidence("Missing immutable definition $id")
        val targets = dao.targets(id).mapIndexed { position, row ->
            evidence(row.position == position && row.seconds > 0) { "Invalid exercise target in version $id" }
            ExerciseTarget(ExerciseId(row.exerciseId), row.name, row.seconds)
        }
        evidence(targets.isNotEmpty() && version.restSeconds >= 0) { "Invalid definition $id" }
        return VariantDefinition(VariantId(version.variantId), VariantVersionId(id), version.name, targets, version.restSeconds)
    }
}
