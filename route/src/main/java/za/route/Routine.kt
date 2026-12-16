package za.route

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.*

fun localDate(time: Long, pattern: String = "yyyy-MM-dd") =
    SimpleDateFormat(pattern, Locale.ENGLISH).apply {
        timeZone = TimeZone.getTimeZone("Africa/Johannesburg")
    }.format(Date(time))

fun clock(seconds: Int) = "%02d:%02d".format(Locale.US, seconds / 60, seconds % 60)

enum class Slot { Morning, Afternoon }
enum class Variant { Standard, Short, Priority }
enum class Signal { Due, Prepare, Start, Finish }

@Serializable
data class Move(val name: String, val seconds: Int, val priority: Boolean = false)

@Serializable
data class Plan(
    val moves: List<Move> = listOf(
        Move("Jumping jacks", 60, true), Move("Push-ups", 60),
        Move("Squats", 60, true), Move("Plank", 45), Move("High knees", 60)
    ),
    val rest: Int = 10,
    val alarm: Boolean = false,
    val minute: Int = 18 * 60,
    val buffer: Int = 10
) {
    fun select(variant: Variant): List<Move> = when (variant) {
        Variant.Standard -> moves
        Variant.Short -> moves.map { it.copy(seconds = (it.seconds + 1) / 2) }
        Variant.Priority -> moves.filter { it.priority }
    }

    fun nextAlarm(now: Long, handledToday: Boolean): Long {
        val local = Calendar.getInstance(TimeZone.getTimeZone("Africa/Johannesburg"))
        local.timeInMillis = now
        local.set(Calendar.HOUR_OF_DAY, minute / 60)
        local.set(Calendar.MINUTE, minute % 60)
        local.set(Calendar.SECOND, 0)
        local.set(Calendar.MILLISECOND, 0)
        if (handledToday || local.timeInMillis <= now) local.add(Calendar.DATE, 1)
        return local.timeInMillis
    }
}

@Serializable
data class Prompt(val signal: Signal, val at: Long, val ack: Long = 0, val rings: Int = 1)

@Serializable
data class Session(
    val slot: Slot, val variant: Variant, val start: Long,
    val moves: List<Move>, val restSeconds: Int,
    val index: Int = 0, val resting: Boolean = false,
    val elapsed: Long = 0, val paused: Boolean = false,
    val rests: List<Long> = emptyList(), val skips: Int = 0,
    val pauses: Int = 0
) {
    val review get() = index == moves.size
    val target get() = if (review) 0L else 1000L * (if (resting) restSeconds else moves[index].seconds)
    val remaining get() = ((target - elapsed + 999) / 1000).toInt()
    val total get() = moves.sumOf { it.seconds }
    val workDone get() = moves.take(index).sumOf { it.seconds } * 1000L + if (resting) 0L else elapsed

    // Supply monotonic foreground deltas only. Keep fractional overrun at transitions.
    fun advance(ms: Long): Session {
        if (ms <= 0 || review || paused) return this
        var current = this
        var left = ms
        while (left > 0 && !current.review) {
            val used = minOf(left, current.target - current.elapsed)
            left -= used
            current = current.copy(elapsed = current.elapsed + used)
            if (current.elapsed == current.target) {
                current = if (current.resting) current.endRest(false)
                else current.copy(index = current.index + 1, elapsed = 0,
                    resting = current.index + 1 < moves.size && restSeconds > 0)
            }
        }
        return current
    }

    private fun endRest(skip: Boolean) = copy(resting = false, elapsed = 0,
        rests = rests + elapsed, skips = skips + if (skip) 1 else 0)

    fun skipRest() = if (resting && !paused) endRest(true) else this
    fun pause() = if (review || paused) this else copy(paused = true, pauses = pauses + 1)
    fun extend(): Session {
        if (review || resting || moves[index].seconds >= 3590) return this
        return copy(moves = moves.mapIndexed { i, m -> if (i == index) m.copy(seconds = m.seconds + 10) else m })
    }
}

@Serializable
data class Entry(val session: Session, val end: Long, val effort: Int?, val prompt: Prompt?) {
    val eligible get() = session.slot == Slot.Morning && session.review && session.moves.isNotEmpty()
            && session.workDone == session.total * 1000L && localDate(session.start) == localDate(end)
}

@Serializable
data class Journal(
    val day: String, val plan: Plan = Plan(), val active: Session? = null,
    val prompt: Prompt? = null, val entries: List<Entry> = emptyList(),
    val overrides: List<Long> = emptyList(), val syncedDay: String? = null
) {
    fun today(date: String) = if (date == day) this else
        copy(day = date, active = null, prompt = null, syncedDay = null)

    fun done(slot: Slot) = entries.any { it.session.slot == slot && localDate(it.end) == day }
    val handled get() = done(Slot.Afternoon) || overrides.lastOrNull()?.let { localDate(it) == day } == true
    val receipt get() = entries.firstOrNull { it.eligible && localDate(it.end) == day }

    fun begin(slot: Slot, variant: Variant, now: Long): Journal {
        if (active != null || done(slot) || localDate(now) != day) return this
        if (slot == Slot.Morning && prompt != null) return this
        if (slot == Slot.Afternoon && prompt?.signal == Signal.Due) return this
        val selected = plan.select(variant)
        if (selected.isEmpty()) return this
        return copy(active = Session(slot, variant, now, selected, plan.rest),
            prompt = if (slot == Slot.Afternoon && plan.alarm && !handled)
                Prompt(Signal.Finish, now + (selected.sumOf { it.seconds } +
                    (selected.size - 1) * plan.rest + 60) * 1000L,
                    prompt?.ack ?: 0, prompt?.rings ?: 0) else null)
    }

    fun submit(now: Long, effort: Int?): Journal {
        val s = active ?: return this
        if (!s.review || day != localDate(now) || localDate(s.start) != day ||
            done(s.slot) || (effort != null && effort !in 1..10)) return this
        val entry = Entry(s, now, effort, if (s.slot == Slot.Afternoon) prompt else null)
        return copy(active = null, entries = (listOf(entry) + entries).take(730),
            prompt = if (s.slot == Slot.Afternoon) null else prompt)
    }
}
