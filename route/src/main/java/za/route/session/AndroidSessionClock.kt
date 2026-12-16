package za.route.session

import android.os.SystemClock
import java.util.UUID
import za.route.domain.timer.GuidedClock
import za.route.domain.timer.MonotonicReading
import za.route.domain.timer.TimerReading

/** A composition-root clock for one live owner. Restoration still discards its prior anchor. */
internal class AndroidSessionClock : GuidedClock {
    private val epoch = UUID.randomUUID().toString()

    override fun read() = TimerReading(System.currentTimeMillis(), MonotonicReading(epoch, SystemClock.elapsedRealtime()))
}
