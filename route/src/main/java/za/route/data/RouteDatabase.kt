package za.route.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import za.route.Plan
import za.route.data.migration.LegacyFactRow
import za.route.data.migration.LegacyImportDao
import za.route.data.migration.LegacyImportRow
import za.route.data.migration.LegacyObservationRow
import za.route.data.migration.LegacyRoutine
import za.route.data.migration.digest
import za.route.domain.AttemptState
import za.route.domain.OccurrenceOutcome

@Database(
    entities = [
        HabitRow::class, RoutineRow::class, ExerciseRow::class, VariantRow::class,
        VariantVersionRow::class, ExerciseTargetRow::class, TemplateRow::class, BindingRow::class,
        OccurrenceRow::class, OccurrenceVersionRow::class, AttemptRow::class, CheckpointRow::class,
        IntervalRow::class, ExtensionRow::class, SuspensionRow::class, CompletionRow::class,
        ReminderRow::class, LegacyImportRow::class, LegacyFactRow::class, LegacyObservationRow::class,
        ConfigurationRevisionRow::class, ConfigurationExerciseRow::class, OwnershipRow::class,
    ],
    version = 4,
    exportSchema = true,
)
internal abstract class RouteDatabase : RoomDatabase() {
    abstract fun ledger(): RouteDao
    abstract fun legacy(): LegacyImportDao
    abstract fun configuration(): RouteConfigurationDao

    companion object {
        fun open(context: Context): RouteDatabase =
            Room.databaseBuilder(context.applicationContext, RouteDatabase::class.java, "route.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build()

        /** Staged configuration table. Version 4 replaces it with identified, revisioned configuration. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS route_configuration (id INTEGER NOT NULL PRIMARY KEY, plan TEXT NOT NULL)")
            }
        }

        /**
         * Adds stable-identity configuration revisions and the durable ownership marker. A staged v3 plan is
         * copied into revision 1 before its table is dropped. Its exercises keep the identifiers that its
         * materialized occurrences already reference, so no recorded progression is split.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE configuration_revisions (
                        revision INTEGER NOT NULL PRIMARY KEY, routineRevision INTEGER NOT NULL,
                        restSeconds INTEGER NOT NULL, afternoonEnabled INTEGER NOT NULL,
                        afternoonMinute INTEGER NOT NULL, preparationMinutes INTEGER NOT NULL,
                        createdAtWallMillis INTEGER NOT NULL, origin TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE configuration_exercises (
                        revision INTEGER NOT NULL, position INTEGER NOT NULL, exerciseId TEXT NOT NULL,
                        name TEXT NOT NULL, seconds INTEGER NOT NULL, priority INTEGER NOT NULL,
                        PRIMARY KEY(revision, position),
                        FOREIGN KEY(revision) REFERENCES configuration_revisions(revision) ON UPDATE NO ACTION ON DELETE NO ACTION,
                        FOREIGN KEY(exerciseId) REFERENCES exercises(id) ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX index_configuration_exercises_exerciseId ON configuration_exercises(exerciseId)")
                db.execSQL("""
                    CREATE TABLE ownership (
                        id INTEGER NOT NULL PRIMARY KEY, state TEXT NOT NULL, sourceFingerprint TEXT NOT NULL,
                        importSequence INTEGER NOT NULL, configurationRevision INTEGER NOT NULL,
                        ownedAtWallMillis INTEGER NOT NULL
                    )
                """.trimIndent())
                val staged = db.query("SELECT plan FROM route_configuration WHERE id = 1").use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                if (staged != null) copyStagedPlan(db, staged)
                db.execSQL("DROP TABLE route_configuration")
            }

            private fun copyStagedPlan(db: SupportSQLiteDatabase, serialized: String) {
                val plan = Json.decodeFromString<Plan>(serialized)
                val identity = "editable:" + digest(Json.encodeToString(LegacyRoutine(plan.moves, plan.rest)))
                db.execSQL("INSERT INTO configuration_revisions VALUES (1, 1, ?, ?, ?, ?, ?, 'STAGED_V3')",
                    arrayOf<Any>(plan.rest, if (plan.alarm) 1 else 0, plan.minute, plan.buffer, 0L))
                plan.moves.forEachIndexed { index, move ->
                    val id = "$identity:exercise:$index"
                    db.execSQL("INSERT OR IGNORE INTO exercises(id) VALUES (?)", arrayOf<Any>(id))
                    db.execSQL("INSERT INTO configuration_exercises VALUES (1, ?, ?, ?, ?, ?)",
                        arrayOf<Any>(index, id, move.name, move.seconds, if (move.priority) 1 else 0))
                }
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE legacy_imports (
                        sequence INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        version INTEGER NOT NULL, fingerprint TEXT NOT NULL, inventory TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE legacy_facts (
                        id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, templateId TEXT, serviceDate TEXT,
                        attemptId TEXT, definitionId TEXT, payload TEXT NOT NULL,
                        FOREIGN KEY(definitionId) REFERENCES legacy_facts(id) ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX index_legacy_facts_serviceDate_templateId ON legacy_facts(serviceDate, templateId)")
                db.execSQL("CREATE INDEX index_legacy_facts_definitionId ON legacy_facts(definitionId)")
                db.execSQL("""
                    CREATE TABLE legacy_observations (
                        sequence INTEGER NOT NULL, locator TEXT NOT NULL, disposition TEXT NOT NULL,
                        factId TEXT, diagnostic TEXT, PRIMARY KEY(sequence, locator),
                        FOREIGN KEY(sequence) REFERENCES legacy_imports(sequence) ON UPDATE NO ACTION ON DELETE NO ACTION,
                        FOREIGN KEY(factId) REFERENCES legacy_facts(id) ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX index_legacy_observations_factId ON legacy_observations(factId)")
            }
        }
    }
}

/** Used inside repository transactions. Historical records have insert-only entry points. */
@Dao
internal interface RouteDao {
    @Insert fun insert(row: HabitRow)
    @Insert fun insert(row: RoutineRow)
    @Insert fun insert(row: ExerciseRow)
    @Insert fun insert(row: VariantRow)
    @Insert fun insert(row: VariantVersionRow)
    @Insert fun insertTargets(rows: List<ExerciseTargetRow>)
    @Insert fun insert(row: TemplateRow)
    @Insert fun insert(row: BindingRow)
    @Insert fun insert(row: OccurrenceRow)
    @Insert fun insertOccurrenceVersions(rows: List<OccurrenceVersionRow>)
    @Insert fun insert(row: AttemptRow)
    @Insert fun insert(row: CheckpointRow)
    @Insert fun insert(row: IntervalRow)
    @Insert fun insertExtensions(rows: List<ExtensionRow>)
    @Insert fun insertSuspensions(rows: List<SuspensionRow>)
    @Insert fun insert(row: CompletionRow)
    @Insert fun insert(row: ReminderRow)

    @Query("SELECT * FROM habits WHERE id = :id")
    fun habit(id: String): HabitRow?

    @Query("SELECT * FROM routines WHERE id = :id")
    fun routine(id: String): RoutineRow?

    @Query("SELECT * FROM exercises WHERE id = :id")
    fun exercise(id: String): ExerciseRow?

    @Query("SELECT * FROM variants WHERE id = :id")
    fun variant(id: String): VariantRow?

    @Query("SELECT * FROM variant_versions WHERE id = :id")
    fun version(id: String): VariantVersionRow?

    @Query("SELECT * FROM exercise_targets WHERE versionId = :version ORDER BY position")
    fun targets(version: String): List<ExerciseTargetRow>

    @Query("SELECT * FROM occurrence_templates WHERE id = :id")
    fun template(id: String): TemplateRow?

    @Query("SELECT * FROM prerequisite_bindings WHERE id = :id")
    fun binding(id: String): BindingRow?

    @Query("SELECT * FROM occurrences WHERE templateId = :template AND serviceDate = :day")
    fun occurrence(template: String, day: String): OccurrenceRow?

    @Query("SELECT * FROM occurrences WHERE serviceDate = :day ORDER BY templateId")
    fun occurrences(day: String): List<OccurrenceRow>

    @Query("SELECT * FROM occurrences ORDER BY serviceDate DESC, templateId LIMIT :limit")
    fun newestOccurrences(limit: Int): List<OccurrenceRow>

    @Query("SELECT * FROM occurrences WHERE outcome = 'OPEN' AND serviceDate < :day ORDER BY serviceDate, templateId")
    fun openOccurrencesBefore(day: String): List<OccurrenceRow>

    @Query("SELECT MAX(serviceDate) FROM occurrences")
    fun latestMaterializedDay(): String?

    @Query("SELECT MAX(closedAtWallMillis) FROM occurrences")
    fun latestClosure(): Long?

    @Query("SELECT * FROM occurrence_versions WHERE templateId = :template AND serviceDate = :day ORDER BY position")
    fun occurrenceVersions(template: String, day: String): List<OccurrenceVersionRow>

    @Query("SELECT * FROM attempts WHERE id = :id")
    fun attempt(id: String): AttemptRow?

    @Query("SELECT * FROM attempts WHERE templateId = :template AND serviceDate = :day ORDER BY id")
    fun attempts(template: String, day: String): List<AttemptRow>

    @Query("SELECT * FROM attempts WHERE activeSlot IS NOT NULL OR state NOT IN ('SUBMITTED', 'ABANDONED', 'EXPIRED')")
    fun activeAttempts(): List<AttemptRow>

    @Query("SELECT * FROM checkpoints WHERE attemptId = :id")
    fun checkpoint(id: String): CheckpointRow?

    @Query("SELECT * FROM intervals WHERE attemptId = :id ORDER BY ordinal")
    fun intervals(id: String): List<IntervalRow>

    @Query("SELECT * FROM exercise_extensions WHERE attemptId = :id ORDER BY ordinal, position")
    fun extensions(id: String): List<ExtensionRow>

    @Query("SELECT * FROM closed_suspensions WHERE attemptId = :id ORDER BY position")
    fun suspensions(id: String): List<SuspensionRow>

    @Query("SELECT * FROM completions WHERE attemptId = :id")
    fun completion(id: String): CompletionRow?

    @Query("SELECT * FROM completions WHERE templateId = :template AND serviceDate = :day")
    fun completionForOccurrence(template: String, day: String): CompletionRow?

    @Query("SELECT * FROM reminder_evidence WHERE id = :id")
    fun reminder(id: String): ReminderRow?

    @Query("""
        SELECT * FROM reminder_evidence WHERE templateId = :template AND serviceDate = :day
        ORDER BY recordedAtWallMillis, id
    """)
    fun reminders(template: String, day: String): List<ReminderRow>

    @Query("UPDATE habits SET name = :name WHERE id = :id")
    fun renameHabit(id: String, name: String)

    @Query("""
        UPDATE occurrences SET outcome = :outcome, closedAtWallMillis = :at
        WHERE templateId = :template AND serviceDate = :day AND outcome = 'OPEN'
    """)
    fun closeOccurrence(template: String, day: String, outcome: OccurrenceOutcome, at: Long): Int

    @Query("UPDATE attempts SET state = :state, activeSlot = :activeSlot WHERE id = :id")
    fun setAttemptState(id: String, state: AttemptState, activeSlot: Int?): Int

    @Query("""
        UPDATE checkpoints SET storageVersion = storageVersion + 1
        WHERE attemptId = :id AND storageVersion = :expected AND storageVersion < 9223372036854775807
    """)
    fun claimCheckpointVersion(id: String, expected: Long): Int

    @Update fun updateCheckpoint(row: CheckpointRow): Int
    @Update fun updateInterval(row: IntervalRow): Int
}
