package za.route

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import za.route.session.LegacyAlarmRetirement

/**
 * Retired prototype alarm entry point.
 *
 * Until the M2 alarm redesign (RZ-ROUTE-016 to 019) Route installs no alarm and plays no sound. This receiver
 * stays registered only so that a stale platform callback, boot or package broadcast lands somewhere safe.
 * It reads and writes no Route state, never starts a service, never posts a notification, cannot acknowledge
 * or complete anything, and removes any alarm entry or notification left by the prototype.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        LegacyAlarmRetirement.retire(context)
    }
}
