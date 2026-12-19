package za.route.data.migration

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "legacy_imports")
internal data class LegacyImportRow(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val version: Int,
    val fingerprint: String,
    val inventory: String,
)

/** Every row in this table has route_v1 provenance. Payload shapes are selected by kind. */
@Entity(
    tableName = "legacy_facts",
    indices = [Index("serviceDate", "templateId"), Index("definitionId")],
    foreignKeys = [ForeignKey(
        entity = LegacyFactRow::class, parentColumns = ["id"], childColumns = ["definitionId"],
    )],
)
internal data class LegacyFactRow(
    @PrimaryKey val id: String,
    val kind: String,
    val templateId: String?,
    val serviceDate: String?,
    val attemptId: String?,
    val definitionId: String?,
    val payload: String,
)

@Entity(
    tableName = "legacy_observations",
    primaryKeys = ["sequence", "locator"],
    indices = [Index("factId")],
    foreignKeys = [
        ForeignKey(entity = LegacyImportRow::class, parentColumns = ["sequence"], childColumns = ["sequence"]),
        ForeignKey(entity = LegacyFactRow::class, parentColumns = ["id"], childColumns = ["factId"]),
    ],
)
internal data class LegacyObservationRow(
    val sequence: Long = 0,
    val locator: String,
    val disposition: String,
    val factId: String?,
    val diagnostic: String?,
)

@Dao
internal interface LegacyImportDao {
    @Insert fun insert(run: LegacyImportRow): Long
    @Insert fun insert(fact: LegacyFactRow)
    @Insert fun insertObservations(rows: List<LegacyObservationRow>)

    @Query("SELECT * FROM legacy_imports ORDER BY sequence DESC LIMIT 1")
    fun latest(): LegacyImportRow?

    @Query("SELECT * FROM legacy_observations WHERE sequence = :sequence ORDER BY locator")
    fun observations(sequence: Long): List<LegacyObservationRow>

    @Query("SELECT * FROM legacy_facts WHERE id = :id")
    fun fact(id: String): LegacyFactRow?

    @Query("""
        SELECT f.* FROM legacy_facts f JOIN legacy_observations o ON o.factId = f.id
        WHERE f.kind = :kind ORDER BY o.sequence DESC, o.locator LIMIT 1
    """)
    fun latestFact(kind: String): LegacyFactRow?

    @Query("""
        SELECT * FROM legacy_facts WHERE serviceDate = :day AND templateId = :template
        AND kind IN ('COMPLETION', 'OVERRIDE') ORDER BY id
    """)
    fun outcomes(day: String, template: String): List<LegacyFactRow>

    @Query("""
        SELECT DISTINCT serviceDate, templateId FROM legacy_facts
        WHERE kind IN ('COMPLETION', 'OVERRIDE') AND serviceDate IS NOT NULL AND templateId IS NOT NULL
        ORDER BY serviceDate DESC, templateId LIMIT :limit
    """)
    fun outcomeKeys(limit: Int): List<OutcomeKey>
}

internal data class OutcomeKey(val serviceDate: String, val templateId: String)
