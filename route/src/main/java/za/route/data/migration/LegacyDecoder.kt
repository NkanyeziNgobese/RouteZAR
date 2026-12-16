package za.route.data.migration

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import za.route.Move
import za.route.Plan
import za.route.Signal
import za.route.Slot
import za.route.Variant
import za.route.domain.JohannesburgDay
import za.route.domain.OccurrenceId

internal data class DecodedLegacy(
    val observations: List<LegacyObservationRow>,
    val facts: List<LegacyFactRow>,
)

internal class LegacyDecoder(private val inventory: LegacyInventory) {
    private val observations = mutableListOf<LegacyObservationRow>()
    private val facts = linkedMapOf<String, LegacyFactRow>()

    fun decode(): DecodedLegacy {
        val journal = read("journal") { preference("journal", "string")?.content?.let { parse(it).obj() } }
        val declaredDay = journal?.let { read("journal.day") { date(it.required("day").string()) } }
        if (journal != null) {
            val plan = read("journal.plan") {
                journal["plan"]?.obj() ?: if (declaredDay != null) JsonObject(emptyMap()) else null
            }
            if (plan != null) configuration(plan)
            list(journal, "entries") { path, value -> completion(path, value.obj()) }
            list(journal, "overrides") { path, value ->
                val at = wall(value)
                fact(path, LegacyKind.OVERRIDE, at, Slot.Afternoon.occurrence(JohannesburgDay.at(at)))
            }
            journal.present("prompt")?.let {
                read("journal.prompt") {
                    savePrompt("journal.prompt", it, declaredDay?.let(Slot.Afternoon::occurrence),
                        if (declaredDay == null) "Prompt lacks its journal service date" else null)
                }
            }
            journal.present("syncedDay")?.let {
                read("journal.syncedDay") {
                    val day = date(it.string())
                    fact("journal.syncedDay", LegacyKind.SYNC_MARKER, day,
                        unresolved = if (day != declaredDay) "Sync marker disagrees with journal day" else null)
                }
            }
        }
        val primary = read("session") { preference("session", "string")?.content?.let { parse(it).obj() } }
        if (primary != null) read("session") { pending("session", primary, declaredDay, shadowed = false) }
        journal?.present("active")?.let {
            read("journal.active") {
                pending("journal.active", it.obj(), declaredDay, shadowed = "session" in inventory.preferences)
            }
        }
        alarmHint()
        for (key in inventory.preferences.keys - setOf("journal", "session", "next", "daily", "minute")) {
            note("preferences.unknown[$key]", LegacyDisposition.UNRESOLVED, "Unrecognized preference retained in source inventory")
        }
        for ((id, rows) in facts.values.filter { it.kind in outcomeKinds }.groupBy { it.templateId to it.serviceDate }) {
            val conflict = outcomeConflict(rows) ?: continue
            note("history[${id.first},${id.second}]", LegacyDisposition.UNRESOLVED, conflict)
        }
        return DecodedLegacy(observations.sortedBy { it.locator }, facts.values.toList())
    }

    private fun configuration(plan: JsonObject) {
        val defaults = Plan()
        read("journal.plan.routine") {
            val moves = plan["moves"]?.let(::moves) ?: defaults.moves
            val rest = plan.int("rest", defaults.rest, 0..300)
            fact("journal.plan.routine", LegacyKind.CURRENT_ROUTINE, LegacyRoutine(moves, rest))
            if (moves.none { it.priority }) {
                note("journal.plan.priority", LegacyDisposition.UNRESOLVED, "Priority selection is empty")
            }
        }
        read("journal.plan.schedule") {
            fact("journal.plan.schedule", LegacyKind.CURRENT_SCHEDULE, LegacySchedule(
                plan.bool("alarm", defaults.alarm), plan.int("minute", defaults.minute, 0..1439),
                plan.int("buffer", defaults.buffer, 1..30),
            ))
        }
    }

    private fun completion(path: String, entry: JsonObject) {
        val evidence = read("$path.session") { session("$path.session", entry.required("session").obj()) }
        val end = read("$path.end") { wall(entry.required("end")) }
        val conflict = when {
            evidence == null || end == null -> "Journal entry lacks a usable session or submission timestamp"
            !evidence.review -> "Journal entry lacks a review-ready session"
            end < evidence.progress.startedAt -> "Submission wall time precedes session start"
            JohannesburgDay.at(end) != evidence.occurrence.serviceDate -> "Start and submission have different Johannesburg dates"
            else -> null
        }
        entry.present("prompt")?.let {
            read("$path.prompt") {
                val reason = conflict ?: if (evidence?.slot != Slot.Afternoon) "Morning entry contains an afternoon prompt" else null
                savePrompt("$path.prompt", it, evidence?.occurrence.takeIf { reason == null }, reason, evidence?.attemptId)
            }
        }
        if ("prompt" !in entry) note("$path.prompt", LegacyDisposition.REJECTED, "Missing prompt field")
        val effort = read("$path.effort") { entry.required("effort").takeUnless { it is JsonNull }?.int(1..10) }
        if (conflict != null || evidence == null || end == null) {
            note(path, if (evidence == null || end == null) LegacyDisposition.REJECTED else LegacyDisposition.UNRESOLVED,
                requireNotNull(conflict))
            return
        }
        fact(path, LegacyKind.COMPLETION, LegacyCompletion(evidence.progress, end, effort),
            evidence.occurrence, evidence.attemptId, evidence.definitionId)
    }

    private fun pending(path: String, value: JsonObject, journalDay: String?, shadowed: Boolean) {
        val session = session(path, value)
        val reason = when {
            shadowed -> "Embedded checkpoint is secondary to the session preference"
            journalDay == null -> "Checkpoint has no verified journal day"
            session.occurrence.serviceDate != journalDay -> "Checkpoint start disagrees with journal day"
            !session.review && session.progress.settledCurrentMillis == null -> "Current interval bounds are incomplete"
            else -> null
        }
        fact(path, if (session.review) LegacyKind.PENDING_REVIEW else LegacyKind.PARTIAL_SESSION, session.progress,
            session.occurrence, session.attemptId, session.definitionId, reason)
    }

    private data class SessionEvidence(
        val slot: Slot, val occurrence: OccurrenceId, val attemptId: String, val definitionId: String,
        val review: Boolean, val progress: LegacyProgress,
    )

    private fun session(path: String, json: JsonObject): SessionEvidence {
        val slot = enum<Slot>(json.required("slot"))
        val variant = enum<Variant>(json.required("variant"))
        val start = wall(json.required("start"))
        val occurrence = slot.occurrence(JohannesburgDay.at(start))
        val moves = moves(json.required("moves"))
        if (variant == Variant.Priority && moves.any { !it.priority }) {
            note("$path.priority", LegacyDisposition.UNRESOLVED, "Priority snapshot contains an unflagged move")
        }
        val rest = read("$path.restSeconds") { json.required("restSeconds").int(0..300) }
        val definition = fact("$path.definition", LegacyKind.SELECTED_DEFINITION, LegacyDefinition(variant, moves, rest))
        val index = json.int("index", 0, 0..moves.size)
        val resting = json.bool("resting", false)
        val paused = json.bool("paused", false)
        val review = index == moves.size
        if ((review && (resting || paused || (json["elapsed"]?.long() ?: 0L) != 0L)) ||
            (resting && (index == 0 || rest == 0))) invalid("Inconsistent review or rest state")
        val elapsed = if (review) null else read("$path.elapsed") {
            val stored = json["elapsed"]?.long() ?: 0L
            val target = (if (resting) rest else moves[index].seconds) ?: invalid("Rest target is missing")
            if (stored !in 0L until target * 1000L) invalid("Elapsed time is outside the persisted interval")
            stored
        }
        val rests = read("$path.rests") {
            json["rests"]?.array()?.map { it.long() }?.also { values ->
                val possible = minOf(index, moves.lastIndex) - if (resting) 1 else 0
                if (values.size > possible || values.any { it < 0 || (rest != null && it > rest * 1000L) }) {
                    invalid("Stored rest list disagrees with checkpoint position or target")
                }
            }
        }
        val skips = read("$path.skips") {
            json["skips"]?.int(0..minOf(index, moves.lastIndex))?.also {
                if (rests != null && it > rests.size) invalid("Skip count exceeds the recorded rest samples")
            }
        }
        val pauses = read("$path.pauses") { json["pauses"]?.int(0..Int.MAX_VALUE) }
        val attempt = "route_v1:attempt:" + digest("${slot.name}:$start")
        return SessionEvidence(slot, occurrence, attempt, definition, review,
            LegacyProgress(start, index, resting, paused, elapsed, rests, skips, pauses))
    }

    private fun savePrompt(path: String, value: JsonElement, occurrence: OccurrenceId?, reason: String?, attempt: String? = null) {
        val json = value.obj()
        val prompt = LegacyPrompt(
            enum<Signal>(json.required("signal")).name,
            wall(json.required("at")),
            json["ack"]?.long()?.let { if (it == 0L) null else timestamp(it) },
            json.int("rings", 1, 0..Int.MAX_VALUE),
        )
        val ack = prompt.acknowledgedAt
        val diagnostic = reason ?: when {
            ack != null && ack > prompt.nextDeadline -> "Acknowledgement wall time is after the scheduled deadline"
            ack != null && occurrence != null && JohannesburgDay.at(ack) != occurrence.serviceDate ->
                "Acknowledgement date disagrees with the prompt's service date"
            else -> null
        }
        fact(path, LegacyKind.PROMPT, prompt, occurrence, attempt = attempt, unresolved = diagnostic)
    }

    private fun alarmHint() {
        val next = read("next") { preference("next", "long")?.let { wall(it) } }
        val daily = read("daily") { preference("daily", "boolean")?.boolean() }
        val minute = read("minute") { preference("minute", "int")?.int(0..1439) }
        if (next != null || daily != null || minute != null) {
            fact("alarm", LegacyKind.ALARM_HINT, LegacyAlarmHint(next, daily, minute),
                unresolved = if (next == null || daily == null || minute == null) "Incomplete or stale alarm reconciliation hints" else null)
        }
    }

    private fun list(journal: JsonObject, key: String, decode: (String, JsonElement) -> Unit) {
        val items = read("journal.$key") { journal[key]?.array() } ?: return
        items.forEachIndexed { index, value ->
            val path = "journal.$key[$index]"
            read(path) { decode(path, value) }
        }
    }

    private fun preference(key: String, type: String): JsonPrimitive? = inventory.preferences[key]?.let {
        if (it.type != type) invalid("Expected $type preference, found ${it.type}")
        it.value.primitive()
    }

    private inline fun <T> read(path: String, decode: () -> T): T? = try {
        decode()
    } catch (e: InvalidLegacy) {
        note(path, LegacyDisposition.REJECTED, e.message ?: "Malformed value")
        null
    }

    private fun note(path: String, disposition: LegacyDisposition, diagnostic: String) {
        observations += LegacyObservationRow(locator = path, disposition = disposition.name, factId = null, diagnostic = diagnostic)
    }

    private inline fun <reified T> fact(
        path: String, kind: LegacyKind, value: T, occurrence: OccurrenceId? = null, attempt: String? = null,
        definition: String? = null, unresolved: String? = null,
    ): String {
        val payload = Json.encodeToString(value)
        val identity = Json.encodeToString(listOf(kind.name, occurrence?.templateId?.value, occurrence?.serviceDate,
            attempt, definition, payload))
        val id = "route_v1:${kind.name.lowercase(Locale.ROOT)}:" + digest(identity)
        val row = LegacyFactRow(id, kind.name, occurrence?.templateId?.value, occurrence?.serviceDate, attempt, definition, payload)
        val previous = facts.putIfAbsent(id, row)
        check(previous == null || previous == row)
        val disposition = when {
            unresolved != null -> LegacyDisposition.UNRESOLVED
            previous != null -> LegacyDisposition.DUPLICATE
            else -> LegacyDisposition.IMPORTED
        }
        observations += LegacyObservationRow(locator = path, disposition = disposition.name, factId = id, diagnostic = unresolved)
        return id
    }
}

private val outcomeKinds = setOf(LegacyKind.COMPLETION.name, LegacyKind.OVERRIDE.name)

internal fun outcomeConflict(rows: List<LegacyFactRow>): String? {
    val completions = rows.filter { it.kind == LegacyKind.COMPLETION.name }
    if (completions.size > 1) return "Distinct legacy submissions claim the same occurrence"
    val completed = completions.singleOrNull()?.let { Json.decodeFromString<LegacyCompletion>(it.payload) } ?: return null
    return if (rows.any { it.kind == LegacyKind.OVERRIDE.name &&
            Json.decodeFromString<Long>(it.payload) >= completed.progress.startedAt }) {
        "Override is concurrent with or later than the submitted attempt's start"
    } else null
}

private class InvalidLegacy(message: String) : IllegalArgumentException(message)
private fun invalid(message: String): Nothing = throw InvalidLegacy(message)
private fun parse(value: String): JsonElement = try {
    Json.parseToJsonElement(value)
} catch (_: SerializationException) {
    invalid("Invalid JSON")
}

private fun moves(value: JsonElement): List<Move> = value.array().map { item ->
    val move = item.obj()
    val name = move.required("name").string()
    if (name.isBlank()) invalid("Exercise name is blank")
    Move(name, move.required("seconds").int(1..3599), move.bool("priority", false))
}.ifEmpty { invalid("Exercise snapshot is empty") }

private fun JsonElement.obj() = this as? JsonObject ?: invalid("Expected JSON object")
private fun JsonElement.array() = this as? JsonArray ?: invalid("Expected JSON array")
private fun JsonElement.primitive() = this as? JsonPrimitive ?: invalid("Expected JSON primitive")
private fun JsonElement.string() = primitive().takeIf { it.isString }?.content ?: invalid("Expected string")
private fun JsonElement.long() = primitive().takeUnless { it.isString }?.content?.toLongOrNull()
    ?: invalid("Expected integer")
private fun JsonElement.int(range: IntRange): Int = long().takeIf { it in range.first.toLong()..range.last.toLong() }?.toInt()
    ?: invalid("Integer outside ${range.first}..${range.last}")
private fun JsonElement.boolean() = when (primitive().takeUnless { it.isString }?.content) {
    "true" -> true
    "false" -> false
    else -> invalid("Expected boolean")
}
private fun JsonObject.required(key: String) = this[key] ?: invalid("Missing $key")
private fun JsonObject.present(key: String) = this[key]?.takeUnless { it is JsonNull }
private fun JsonObject.int(key: String, default: Int, range: IntRange) = this[key]?.int(range) ?: default
private fun JsonObject.bool(key: String, default: Boolean) = this[key]?.boolean() ?: default
private inline fun <reified T : Enum<T>> enum(value: JsonElement): T =
    value.string().let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: invalid("Unknown enum value")
private fun wall(value: JsonElement) = timestamp(value.long())
private fun timestamp(value: Long): Long {
    if (value !in 1..253402286399999L) invalid("Invalid wall timestamp")
    return value
}
private fun date(value: String): String {
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("Africa/Johannesburg")
    }
    if (!value.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) ||
        runCatching { format.parse(value) }.getOrNull() == null) invalid("Invalid service date")
    return value
}
