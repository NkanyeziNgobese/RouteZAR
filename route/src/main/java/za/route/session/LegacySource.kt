package za.route.session

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import za.route.AlarmReceiver
import za.route.data.migration.LegacyInventory

/**
 * The only production code that touches the prototype `route_v1` preferences, and it never writes them.
 * The preferences stay in place after cutover as recovery evidence. Nothing in this module may call an
 * editor on that file; `ProductionWriterAuditTest` enforces that statically.
 */
internal object LegacySource {
    const val PREFERENCES = "route_v1"

    /**
     * Capture the source in one read after a durability barrier. An empty `commit()` is queued behind every
     * earlier `apply()` and returns only when they have reached disk, without rewriting unchanged values.
     */
    @SuppressLint("ApplySharedPref") // The synchronous barrier is the point. It writes no value.
    suspend fun capture(context: Context): LegacyInventory = withContext(Dispatchers.IO) {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        preferences.edit().commit()
        LegacyInventory(preferences.all)
    }
}

/**
 * Retire prototype alarm delivery. The prototype installed one alarm-clock entry and one ongoing
 * notification with these fixed identities. Cancelling both keeps a stale entry from ringing or
 * touching retired storage while delivery is paused until the M2 alarm redesign.
 */
internal object LegacyAlarmRetirement {
    private const val ID = 191
    private const val FIRE = "za.route.ALARM"
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun retire(context: Context) {
        val app = context.applicationContext
        val pending = PendingIntent.getBroadcast(app, ID, Intent(app, AlarmReceiver::class.java).setAction(FIRE), FLAGS)
        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
        pending.cancel()
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID)
    }
}
