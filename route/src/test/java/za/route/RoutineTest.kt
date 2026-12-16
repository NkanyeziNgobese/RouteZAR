package za.route

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class RoutineTest {
    private val now = 1704103200000L
    private val day = localDate(now)
    private val j = Journal(day)
    private fun start(slot: Slot = Slot.Morning) = j.begin(slot, Variant.Standard, now)
    @Test fun elapsedIntervalsAndBreaks() {
        val a = start().active!!
        assertEquals(a, a.skipRest())
        val b = a.advance(61000)
        assertTrue(b.resting)
        assertEquals(9, b.remaining)
        assertEquals(60000L, b.workDone)
        val c = b.skipRest()
        assertEquals(listOf(1000L), c.rests)
        assertEquals(1, c.skips)
        assertEquals(60, c.remaining)
        assertEquals(c.pause(), c.pause().advance(500000))
        assertEquals(70, c.extend().remaining)
        assertFalse(a.advance(324999).review)
        assertTrue(a.advance(325000).review)
        assertEquals(285000L, a.advance(999999).workDone)
    }
    @Test fun noPrematureSubmissionOrDuplicate() {
        val a = start()
        assertEquals(a, a.submit(now, 8))
        val review = a.copy(active = a.active!!.advance(325000))
        assertNull(review.receipt)
        val saved = review.submit(now + 325000, 8)
        assertNotNull(saved.receipt)
        assertEquals(saved, saved.submit(now + 350000, 4))
        assertEquals(saved, saved.begin(Slot.Morning, Variant.Short, now + 365000))
        assertNull(saved.today(localDate(now + 86400000)).receipt)
    }
    @Test fun afternoonNeverCountsForPractice() {
        val a = start(Slot.Afternoon)
        val saved = a.copy(active = a.active!!.advance(325000)).submit(now + 325000, null)
        assertTrue(saved.handled)
        assertNull(saved.receipt)
        assertFalse(saved.done(Slot.Morning))
        assertNull(j.copy(overrides = listOf(now)).receipt)
    }
    @Test fun plansAndCheckpoints() {
        assertEquals(143, j.plan.select(Variant.Short).sumOf { it.seconds })
        assertEquals(2, j.plan.select(Variant.Priority).size)
        val a = start().copy(active = start().active!!.advance(68500).pause())
        assertEquals(a, Json.decodeFromString<Journal>(Json.encodeToString(a)))
        assertNull(a.today(localDate(now + 86400000)).active)
        assertTrue(j.plan.nextAlarm(now, true) > j.plan.nextAlarm(now, false))
    }
}
