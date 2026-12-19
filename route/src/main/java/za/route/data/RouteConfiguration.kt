package za.route.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import java.util.UUID
import kotlinx.serialization.Serializable
import za.route.Plan
import za.route.data.migration.LegacyConfiguration
import za.route.data.migration.LegacySchedule
import za.route.domain.ExerciseId
import za.route.domain.ExerciseSeed
import za.route.domain.ExerciseTarget
import za.route.domain.RoutineDefinition
import za.route.domain.VariantDefinition
import za.route.domain.VariantVersionId

/**
 * Native, editable Route configuration. Each save is one immutable revision. Exercise identities are
 * opaque and are assigned once: at initialization from the verified legacy evidence (or the seed) and
 * when the user adds an exercise. They are never derived from names, positions or serialized content.
 *
 * [routineRevision] advances only when the exercises or shared rest change. Schedule-only edits keep it,
 * so unchanged routines keep their definition version identities.
 */
@Entity(tableName = "configuration_revisions")
internal data class ConfigurationRevisionRow(
    @PrimaryKey val revision: Long,
    val routineRevision: Long,
    val restSeconds: Int,
    val afternoonEnabled: Boolean,
    val afternoonMinute: Int,
    val preparationMinutes: Int,
    val createdAtWallMillis: Long,
    val origin: String,
)

@Entity(
    tableName = "configuration_exercises",
    primaryKeys = ["revision", "position"],
    foreignKeys = [
        ForeignKey(ConfigurationRevisionRow::class, ["revision"], ["revision"]),
        ForeignKey(ExerciseRow::class, ["id"], ["exerciseId"]),
    ],
    indices = [Index("exerciseId")],
)
internal data class ConfigurationExerciseRow(
    val revision: Long,
    val position: Int,
    val exerciseId: String,
    val name: String,
    val seconds: Int,
    val priority: Boolean,
)

@Dao
internal interface RouteConfigurationDao {
    @Query("SELECT * FROM configuration_revisions ORDER BY revision DESC LIMIT 1")
    fun latestRevision(): ConfigurationRevisionRow?

    @Query("SELECT * FROM configuration_revisions WHERE revision = :revision")
    fun revision(revision: Long): ConfigurationRevisionRow?

    @Query("SELECT * FROM configuration_exercises WHERE revision = :revision ORDER BY position")
    fun exercises(revision: Long): List<ConfigurationExerciseRow>

    @Insert fun insert(row: ConfigurationRevisionRow)
    @Insert fun insertExercises(rows: List<ConfigurationExerciseRow>)

    /** Exercise rows are permanent identities. Removing an exercise from the editor never deletes one. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun ensureExercise(row: ExerciseRow): Long

    @Query("SELECT * FROM ownership WHERE id = 1")
    fun ownership(): OwnershipRow?

    @Insert fun insert(row: OwnershipRow)
}

/** Durable, insert-only record that Room, not the prototype journal, owns production state. */
@Entity(tableName = "ownership")
internal data class OwnershipRow(
    @PrimaryKey val id: Int = 1,
    val state: String,
    val sourceFingerprint: String,
    val importSequence: Long,
    val configurationRevision: Long,
    val ownedAtWallMillis: Long,
)

internal const val OWNED_BY_ROOM = "ROOM_OWNED"

internal data class NativeExercise(val id: String, val name: String, val seconds: Int, val priority: Boolean)

internal data class NativeConfiguration(
    val revision: Long,
    val routineRevision: Long,
    val exercises: List<NativeExercise>,
    val restSeconds: Int,
    val afternoonEnabled: Boolean,
    val afternoonMinute: Int,
    val preparationMinutes: Int,
    val origin: String = "",
) {
    val schedule: LegacySchedule get() = LegacySchedule(afternoonEnabled, afternoonMinute, preparationMinutes)

    /** Standard, Short and Priority always keep their variant IDs. Priority is absent when nothing is flagged. */
    fun routineDefinition(): RoutineDefinition {
        fun target(e: NativeExercise, seconds: Int = e.seconds) = ExerciseTarget(ExerciseId(e.id), e.name, seconds)
        fun version(variant: String) = VariantVersionId("native-r$routineRevision:$variant")
        val variants = buildList {
            add(VariantDefinition(ExerciseSeed.standard, version(ExerciseSeed.standard.value), "Standard",
                exercises.map { target(it) }, restSeconds))
            add(VariantDefinition(ExerciseSeed.short, version(ExerciseSeed.short.value), "Short",
                exercises.map { target(it, (it.seconds + 1) / 2) }, restSeconds))
            exercises.filter { it.priority }.takeIf { it.isNotEmpty() }?.let { priority ->
                add(VariantDefinition(ExerciseSeed.priority, version(ExerciseSeed.priority.value), "Priority",
                    priority.map { target(it) }, restSeconds))
            }
        }
        return RoutineDefinition(ExerciseSeed.routine.id, ExerciseSeed.habit.id, ExerciseSeed.routine.name, variants)
    }

    fun draft(): ConfigurationDraft = ConfigurationDraft(
        exercises.map { DraftExercise(it.id, it.name, it.seconds, it.priority) },
        restSeconds, afternoonEnabled, afternoonMinute, preparationMinutes,
    )

    /** The part of the revision that defines a routine version. */
    fun sameRoutineAs(other: ConfigurationDraft) = exercises.map { DraftExercise(it.id, it.name, it.seconds, it.priority) } ==
        other.exercises && restSeconds == other.restSeconds

    companion object {
        /** The importer's saved evidence is trusted as-is. It may exceed editor limits or lack Priority. */
        fun initial(
            legacy: LegacyConfiguration?, at: Long, origin: String,
            newId: () -> String = ::newExerciseId,
        ): NativeConfiguration {
            val routine = legacy?.routine
            val seed = Plan().moves
            val exercises = when {
                routine == null || routine.moves == seed -> ExerciseSeed.configurable.map {
                    NativeExercise(it.id, it.name, it.seconds, it.priority)
                }
                else -> routine.moves.map { NativeExercise(newId(), it.name, it.seconds, it.priority) }
            }
            val schedule = legacy?.schedule ?: Plan().let { LegacySchedule(it.alarm, it.minute, it.buffer) }
            return NativeConfiguration(
                1, 1, exercises, routine?.restSeconds ?: Plan().rest,
                schedule.afternoonEnabled, schedule.afternoonMinute, schedule.preparationMinutes, origin,
            )
        }
    }
}

internal fun newExerciseId() = "ex-" + UUID.randomUUID()

/** Seed exercises with the flags of the first-run routine. Identities are the literal seed IDs. */
internal val ExerciseSeed.configurable: List<NativeExercise>
    get() = Plan().moves.zip(routine.variants.first { it.id == standard }.targets).map { (move, target) ->
        NativeExercise(target.exerciseId.value, target.name, target.seconds, move.priority)
    }

@Serializable
internal data class DraftExercise(val id: String?, val name: String, val seconds: Int, val priority: Boolean)

/**
 * Editor input. An existing exercise carries its identity, a new one carries `null` and is assigned an
 * identity on save. Order is the list order.
 */
@Serializable
internal data class ConfigurationDraft(
    val exercises: List<DraftExercise>,
    val restSeconds: Int,
    val afternoonEnabled: Boolean,
    val afternoonMinute: Int,
    val preparationMinutes: Int,
) {
    /** Editor rules. Stored or imported configurations are accepted by the importer under looser bounds. */
    fun validate() {
        require(exercises.size in 1..12) { "Use between 1 and 12 exercises" }
        require(exercises.all { it.name.isNotBlank() && it.name.length <= 35 && it.seconds in 1..1800 }) {
            "Check exercise names and durations"
        }
        require(exercises.any { it.priority }) { "Keep at least one priority exercise" }
        require(restSeconds in 0..300) { "Rest must be between 0 and 300 seconds" }
        require(afternoonMinute in 0..1439 && preparationMinutes in 1..30) { "Check the reminder time and preparation buffer" }
        val ids = exercises.mapNotNull { it.id }
        require(ids.size == ids.distinct().size) { "Exercise identities must be unique" }
    }
}

internal fun ConfigurationRevisionRow.toNative(exercises: List<ConfigurationExerciseRow>) = NativeConfiguration(
    revision, routineRevision,
    exercises.mapIndexed { index, row ->
        evidence(row.position == index && row.seconds > 0 && row.name.isNotBlank()) { "Invalid stored exercise" }
        NativeExercise(row.exerciseId, row.name, row.seconds, row.priority)
    },
    restSeconds, afternoonEnabled, afternoonMinute, preparationMinutes, origin,
).also {
    evidence(it.exercises.isNotEmpty() && it.exercises.map(NativeExercise::id).distinct().size == it.exercises.size &&
        restSeconds >= 0 && afternoonMinute in 0..1439 && preparationMinutes in 1..30
    ) { "Invalid stored configuration revision $revision" }
}
