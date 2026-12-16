package za.route.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import za.route.domain.AttemptState
import za.route.domain.timer.IntervalKind
import za.route.domain.timer.IntervalOutcome
import za.route.domain.timer.SuspensionEnd
import za.route.domain.timer.SuspensionReason

@Entity(
    tableName = "attempts",
    foreignKeys = [
        ForeignKey(
            OccurrenceVersionRow::class,
            ["templateId", "serviceDate", "versionId"],
            ["templateId", "serviceDate", "versionId"],
        ),
    ],
    indices = [
        Index("templateId", "serviceDate", "versionId"),
        Index(value = ["templateId", "serviceDate", "id"], unique = true),
        Index(value = ["activeSlot"], unique = true),
    ],
)
internal data class AttemptRow(
    @PrimaryKey val id: String,
    val templateId: String,
    val serviceDate: String,
    val versionId: String,
    val state: AttemptState,
    val activeSlot: Int?,
)

@Entity(
    tableName = "intervals",
    primaryKeys = ["attemptId", "ordinal"],
    foreignKeys = [ForeignKey(AttemptRow::class, ["id"], ["attemptId"])],
)
internal data class IntervalRow(
    val attemptId: String,
    val ordinal: Long,
    val kind: IntervalKind,
    val plannedMillis: Long,
    val accountedMillis: Long,
    val presented: Boolean,
    val firstPresentedAtWallMillis: Long?,
    val outcome: IntervalOutcome?,
    val observedEndAtWallMillis: Long?,
)

@Entity(
    tableName = "exercise_extensions",
    primaryKeys = ["attemptId", "ordinal", "position"],
    foreignKeys = [ForeignKey(IntervalRow::class, ["attemptId", "ordinal"], ["attemptId", "ordinal"])],
)
internal data class ExtensionRow(
    val attemptId: String,
    val ordinal: Long,
    val position: Int,
    val millis: Long,
    val requestedAtWallMillis: Long,
)

internal data class SuspensionFields(
    val originOrdinal: Long,
    val reason: SuspensionReason,
    val startedAtWallMillis: Long,
    val accountedPauseMillis: Long?,
)

@Entity(
    tableName = "checkpoints",
    foreignKeys = [
        ForeignKey(AttemptRow::class, ["id"], ["attemptId"]),
        ForeignKey(IntervalRow::class, ["attemptId", "ordinal"], ["attemptId", "currentOrdinal"]),
        ForeignKey(IntervalRow::class, ["attemptId", "ordinal"], ["attemptId", "open_originOrdinal"]),
    ],
    indices = [Index("attemptId", "currentOrdinal"), Index("attemptId", "open_originOrdinal")],
)
internal data class CheckpointRow(
    @PrimaryKey val attemptId: String,
    val storageVersion: Long,
    val revision: Long,
    val startedAtWallMillis: Long,
    val lastWallMillis: Long,
    val monotonicEpoch: String?,
    val monotonicMillis: Long?,
    val currentOrdinal: Long?,
    @Embedded(prefix = "open_") val openSuspension: SuspensionFields?,
)

@Entity(
    tableName = "closed_suspensions",
    primaryKeys = ["attemptId", "position"],
    foreignKeys = [
        ForeignKey(IntervalRow::class, ["attemptId", "ordinal"], ["attemptId", "originOrdinal"]),
    ],
    indices = [Index("attemptId", "originOrdinal")],
)
internal data class SuspensionRow(
    val attemptId: String,
    val position: Int,
    @Embedded val origin: SuspensionFields,
    val end: SuspensionEnd,
    val endedAtWallMillis: Long,
    val fullPauseDurationKnown: Boolean,
)

@Entity(
    tableName = "completions",
    foreignKeys = [
        ForeignKey(AttemptRow::class, ["templateId", "serviceDate", "id"], ["templateId", "serviceDate", "attemptId"]),
        ForeignKey(CheckpointRow::class, ["attemptId"], ["attemptId"]),
    ],
    indices = [
        Index(value = ["templateId", "serviceDate"], unique = true),
        Index("templateId", "serviceDate", "attemptId"),
        Index(value = ["attemptId"], unique = true),
    ],
)
internal data class CompletionRow(
    @PrimaryKey val id: String,
    val templateId: String,
    val serviceDate: String,
    val attemptId: String,
    val requestedAtWallMillis: Long,
    val confirmedAtWallMillis: Long,
    val effort: Int?,
)

@Entity(
    tableName = "reminder_evidence",
    foreignKeys = [
        ForeignKey(OccurrenceRow::class, ["templateId", "serviceDate"], ["templateId", "serviceDate"]),
    ],
    indices = [Index("templateId", "serviceDate", "observedAtWallMillis")],
)
internal data class ReminderRow(
    @PrimaryKey val id: String,
    val templateId: String,
    val serviceDate: String,
    val event: String,
    val provenance: String,
    val observedAtWallMillis: Long?,
    val recordedAtWallMillis: Long,
)
