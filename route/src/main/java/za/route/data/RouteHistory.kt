package za.route.data

import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome

internal enum class Provenance { NATIVE, IMPORTED }

/**
 * One dated obligation as the History screen presents it. Unknown measurements are null, never zero.
 * [outcome] is the effective outcome. It is null for an open obligation and for an unresolved conflict.
 */
internal data class HistoryEntry(
    val id: OccurrenceId,
    val label: String,
    val outcome: OccurrenceOutcome?,
    val provenance: Provenance?,
    val variantName: String?,
    val plannedSeconds: Int?,
    val exerciseMillis: Long?,
    val effort: Int?,
    val settledAtWallMillis: Long?,
    val abandonedAttempts: Int,
    val expiredAttempts: Int,
    val conflict: String?,
)
