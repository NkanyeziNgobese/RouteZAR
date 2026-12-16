package za.route.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import za.route.domain.AlarmPolicy
import za.route.domain.ExecutionKind
import za.route.domain.OccurrenceOutcome

@Entity(tableName = "habits")
internal data class HabitRow(@PrimaryKey val id: String, val name: String, val kind: ExecutionKind)

@Entity(
    tableName = "routines",
    foreignKeys = [ForeignKey(HabitRow::class, ["id"], ["habitId"])],
    indices = [Index("habitId")],
)
internal data class RoutineRow(@PrimaryKey val id: String, val habitId: String)

@Entity(tableName = "exercises")
internal data class ExerciseRow(@PrimaryKey val id: String)

@Entity(
    tableName = "variants",
    foreignKeys = [ForeignKey(RoutineRow::class, ["id"], ["routineId"])],
    indices = [Index("routineId")],
)
internal data class VariantRow(@PrimaryKey val id: String, val routineId: String)

@Entity(
    tableName = "variant_versions",
    foreignKeys = [ForeignKey(VariantRow::class, ["id"], ["variantId"])],
    indices = [Index("variantId")],
)
internal data class VariantVersionRow(
    @PrimaryKey val id: String,
    val variantId: String,
    val name: String,
    val restSeconds: Int,
)

@Entity(
    tableName = "exercise_targets",
    primaryKeys = ["versionId", "position"],
    foreignKeys = [
        ForeignKey(VariantVersionRow::class, ["id"], ["versionId"]),
        ForeignKey(ExerciseRow::class, ["id"], ["exerciseId"]),
    ],
    indices = [Index("exerciseId")],
)
internal data class ExerciseTargetRow(
    val versionId: String,
    val position: Int,
    val exerciseId: String,
    val name: String,
    val seconds: Int,
)

@Entity(
    tableName = "occurrence_templates",
    foreignKeys = [ForeignKey(RoutineRow::class, ["id"], ["routineId"])],
    indices = [Index("routineId")],
)
internal data class TemplateRow(@PrimaryKey val id: String, val routineId: String)

@Entity(
    tableName = "prerequisite_bindings",
    foreignKeys = [ForeignKey(TemplateRow::class, ["id"], ["templateId"])],
    indices = [Index(value = ["templateId", "id"], unique = true)],
)
internal data class BindingRow(@PrimaryKey val id: String, val templateId: String, val externalKey: String)

@Entity(
    tableName = "occurrences",
    primaryKeys = ["templateId", "serviceDate"],
    foreignKeys = [
        ForeignKey(TemplateRow::class, ["id"], ["templateId"]),
        ForeignKey(BindingRow::class, ["templateId", "id"], ["templateId", "bindingId"]),
    ],
    indices = [Index("templateId", "bindingId"), Index("serviceDate", "outcome")],
)
internal data class OccurrenceRow(
    val templateId: String,
    val serviceDate: String,
    val templateName: String,
    val routineName: String,
    val alarmPolicy: AlarmPolicy,
    val minuteOfDay: Int?,
    val bindingId: String?,
    val materializedAtWallMillis: Long,
    val outcome: OccurrenceOutcome,
    val closedAtWallMillis: Long?,
)

@Entity(
    tableName = "occurrence_versions",
    primaryKeys = ["templateId", "serviceDate", "versionId"],
    foreignKeys = [
        ForeignKey(OccurrenceRow::class, ["templateId", "serviceDate"], ["templateId", "serviceDate"]),
        ForeignKey(VariantVersionRow::class, ["id"], ["versionId"]),
    ],
    indices = [Index("versionId"), Index(value = ["templateId", "serviceDate", "position"], unique = true)],
)
internal data class OccurrenceVersionRow(
    val templateId: String,
    val serviceDate: String,
    val versionId: String,
    val position: Int,
)
