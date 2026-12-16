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
import za.route.data.migration.LegacyFactRow
import za.route.data.migration.LegacyImportDao
import za.route.data.migration.LegacyImportRow
import za.route.data.migration.LegacyObservationRow
import za.route.domain.AttemptState
import za.route.domain.OccurrenceOutcome

@Database(
    entities = [
        HabitRow::class, RoutineRow::class, ExerciseRow::class, VariantRow::class,
        VariantVersionRow::class, ExerciseTargetRow::class, TemplateRow::class, BindingRow::class,
        OccurrenceRow::class, OccurrenceVersionRow::class, AttemptRow::class, CheckpointRow::class,
        IntervalRow::class, ExtensionRow::class, SuspensionRow::class, CompletionRow::class,
        ReminderRow::class, LegacyImportRow::class, LegacyFactRow::class, LegacyObservationRow::class,
    ],
    version = 2,
    exportSchema = true,
)
internal abstract class RouteDatabase : RoomDatabase() {
    abstract fun ledger(): RouteDao
    abstract fun legacy(): LegacyImportDao

    companion object {
        fun open(context: Context): RouteDatabase =
            Room.databaseBuilder(context.applicationContext, RouteDatabase::class.java, "route.db")
                .addMigrations(MIGRATION_1_2).build()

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
