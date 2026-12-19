package za.route.data.migration

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import za.route.data.CompletionRow
import za.route.data.RouteDatabase
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.TemplateId
import za.route.session.LegacySource

internal enum class LegacyReplay { FIRST_IMPORT, SOURCE_CHANGED, VERIFIED_REPLAY }

internal data class LegacyImportReport(
    val run: LegacyImportRow,
    val replay: LegacyReplay,
    val observations: List<LegacyObservationRow>,
    val facts: List<LegacyFactRow>,
    val insertedFacts: Int,
)

internal data class LegacyConfiguration(
    val routineId: String?,
    val routine: LegacyRoutine?,
    val schedule: LegacySchedule?,
)

internal enum class LegacyRecoveryAction { INSPECT_SOURCE, INSPECT_UNSUBMITTED_REVIEW, RESTART_FROM_BEGINNING, ARCHIVED }

internal data class LegacyRecovery(
    val observation: LegacyObservationRow,
    val session: LegacyFactRow?,
    val action: LegacyRecoveryAction,
    val canRestart: Boolean,
    /** Variant and planned moves that the imported attempt used, when the source recorded them. */
    val definition: LegacyDefinition? = null,
)

/** The effective history has one outcome per occurrence. All distinct legacy claims remain available. */
internal data class ImportedOccurrenceHistory(
    val outcome: OccurrenceOutcome?,
    val guidedCompletion: CompletionRow?,
    val legacyCompletion: LegacyFactRow?,
    val legacyClaims: List<LegacyFactRow>,
    val conflict: String?,
)

/** Explicit, currently unwired adapter. Creating the prototype Store can mutate the source. */
internal class LegacyImporter(private val database: RouteDatabase) {
    private val dao = database.legacy()
    private val ledger = database.ledger()

    suspend fun importPreferences(context: Context): LegacyImportReport = preferenceImport.withLock {
        replay(readPreferences(context))
    }

    suspend fun readPreferences(context: Context): LegacyInventory = LegacySource.capture(context)

    suspend fun replay(inventory: LegacyInventory): LegacyImportReport {
        val expected = withContext(Dispatchers.Default) { LegacyDecoder(inventory).decode() }
        return database.withTransaction {
            val latest = dao.latest()
            if (latest?.version == VERSION && latest.fingerprint == inventory.fingerprint) {
                return@withTransaction reconcile(latest, inventory, expected, LegacyReplay.VERIFIED_REPLAY, 0)
            }
            val run = LegacyImportRow(version = VERSION, fingerprint = inventory.fingerprint, inventory = inventory.serialized)
            val stored = run.copy(sequence = dao.insert(run))
            var inserted = 0
            for (fact in expected.facts) {
                val existing = dao.fact(fact.id)
                if (existing == null) {
                    dao.insert(fact)
                    inserted++
                } else check(existing == fact) { "Legacy fact identity has different stored evidence" }
            }
            dao.insertObservations(expected.observations.map { it.copy(sequence = stored.sequence) })
            val status = if (latest == null) LegacyReplay.FIRST_IMPORT else LegacyReplay.SOURCE_CHANGED
            reconcile(stored, inventory, expected, status, inserted)
        }
    }

    /** Re-read the persisted evidence for the proposed final inventory without writing. */
    suspend fun verifyLatest(inventory: LegacyInventory): LegacyImportReport? {
        val expected = withContext(Dispatchers.Default) { LegacyDecoder(inventory).decode() }
        return database.withTransaction {
            val latest = dao.latest() ?: return@withTransaction null
            if (latest.version != VERSION || latest.fingerprint != inventory.fingerprint) return@withTransaction null
            reconcile(latest, inventory, expected, LegacyReplay.VERIFIED_REPLAY, 0)
        }
    }

    suspend fun configuration(): LegacyConfiguration = database.withTransaction { configurationInTransaction() }

    internal fun configurationInTransaction(): LegacyConfiguration {
        val routine = dao.latestFact(LegacyKind.CURRENT_ROUTINE.name)
        val schedule = dao.latestFact(LegacyKind.CURRENT_SCHEDULE.name)
        return LegacyConfiguration(routine?.id, routine?.let { Json.decodeFromString(it.payload) },
            schedule?.let { Json.decodeFromString(it.payload) })
    }

    suspend fun history(id: OccurrenceId): ImportedOccurrenceHistory = database.withTransaction { historyInTransaction(id) }

    suspend fun recovery(asOf: Long): List<LegacyRecovery> = database.withTransaction { recoveryInTransaction(asOf) }

    internal fun recoveryInTransaction(asOf: Long): List<LegacyRecovery> {
        val latest = dao.latest() ?: return emptyList()
        return dao.observations(latest.sequence).filter { it.locator == "session" || it.locator == "journal.active" }.map { observation ->
            val session = observation.factId?.let(dao::fact)
            val action = when {
                session == null -> LegacyRecoveryAction.INSPECT_SOURCE
                session.serviceDate != JohannesburgDay.at(asOf) -> LegacyRecoveryAction.ARCHIVED
                observation.disposition == LegacyDisposition.UNRESOLVED.name -> LegacyRecoveryAction.INSPECT_SOURCE
                else -> {
                    val id = OccurrenceId(TemplateId(requireNotNull(session.templateId)), session.serviceDate)
                    val history = historyInTransaction(id)
                    when {
                        history.conflict != null -> LegacyRecoveryAction.INSPECT_SOURCE
                        history.outcome != null && history.outcome != OccurrenceOutcome.OPEN -> LegacyRecoveryAction.ARCHIVED
                        session.kind == LegacyKind.PENDING_REVIEW.name -> LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW
                        ledger.activeAttempts().isNotEmpty() -> LegacyRecoveryAction.INSPECT_SOURCE
                        else -> LegacyRecoveryAction.RESTART_FROM_BEGINNING
                    }
                }
            }
            val canRestart = (action == LegacyRecoveryAction.RESTART_FROM_BEGINNING ||
                action == LegacyRecoveryAction.INSPECT_UNSUBMITTED_REVIEW) && ledger.activeAttempts().isEmpty()
            val definition = session?.definitionId?.let(dao::fact)?.let { Json.decodeFromString<LegacyDefinition>(it.payload) }
            LegacyRecovery(observation, session, action, canRestart, definition)
        }
    }

    internal fun historyInTransaction(id: OccurrenceId): ImportedOccurrenceHistory {
        val template = id.templateId.value
        val day = id.serviceDate
        val claims = dao.outcomes(day, template)
        val guided = ledger.completionForOccurrence(template, day)
        val roomOutcome = ledger.occurrence(template, day)?.outcome?.takeUnless { it == OccurrenceOutcome.OPEN }
        val legacy = claims.singleOrNull { it.kind == LegacyKind.COMPLETION.name }
        val conflict = outcomeConflict(claims) ?: when {
            roomOutcome == null -> null
            legacy != null && roomOutcome != OccurrenceOutcome.COMPLETED ->
                "Legacy submission disagrees with terminal Room outcome"
            legacy == null && claims.isNotEmpty() && roomOutcome != OccurrenceOutcome.OVERRIDDEN ->
                "Legacy override disagrees with terminal Room outcome"
            else -> null
        }
        val outcome = roomOutcome ?: when {
            conflict != null -> null
            legacy != null -> OccurrenceOutcome.COMPLETED
            claims.isNotEmpty() -> OccurrenceOutcome.OVERRIDDEN
            else -> null
        }
        return ImportedOccurrenceHistory(outcome, guided, legacy.takeIf { roomOutcome == null && conflict == null }, claims, conflict)
    }

    private fun reconcile(
        run: LegacyImportRow, inventory: LegacyInventory, expected: DecodedLegacy, replay: LegacyReplay, inserted: Int,
    ): LegacyImportReport {
        check(dao.latest() == run && run.inventory == inventory.serialized && run.fingerprint == inventory.fingerprint) {
            "Legacy source inventory did not reconcile"
        }
        val observations = dao.observations(run.sequence)
        check(observations == expected.observations.map { it.copy(sequence = run.sequence) }) {
            "Legacy source record diagnostics did not reconcile"
        }
        val facts = expected.facts.map { requireNotNull(dao.fact(it.id)) { "Missing imported fact" } }
        check(facts == expected.facts) { "Imported legacy evidence did not reconcile" }
        return LegacyImportReport(run, replay, observations, facts, inserted)
    }

    private companion object {
        const val VERSION = 1
        val preferenceImport = Mutex()
    }
}
