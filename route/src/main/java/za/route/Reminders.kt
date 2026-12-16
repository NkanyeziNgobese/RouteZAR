package za.route

import android.app.*
import android.content.*
import android.media.*
import android.os.*
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val CHANNEL = "route_alarm"
private const val FIRE = "za.route.ALARM"
private const val ID = 191
private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
private fun now() = System.currentTimeMillis()
private fun Context.openRoute() = PendingIntent.getActivity(this, ID,
    Intent(this, MainActivity::class.java), FLAGS)

class Store private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences("route_v1", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val saved = prefs.getString("journal", null)?.let { json.decodeFromString<Journal>(it) }
    private val checkpoint = prefs.getString("session", null)?.let { json.decodeFromString<Session>(it) }
    var data by mutableStateOf((saved ?: Journal(localDate(now()))).let {
        it.copy(active = (checkpoint ?: it.active)?.pause()).today(localDate(now()))
    })
        private set
    private val manager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val notifications = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val pending get() = PendingIntent.getBroadcast(app, ID,
        Intent(app, AlarmReceiver::class.java).setAction(FIRE), FLAGS)

    init {
        if (saved?.day != data.day) {
            prefs.edit().remove("session").putString("journal", json.encodeToString(data)).apply()
        }
        if (Build.VERSION.SDK_INT >= 26) notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Afternoon routine", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) })
    }

    fun permissions() = NotificationManagerCompat.from(app).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 26 || notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE) &&
        (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())

    fun save(next: Journal, reschedule: Boolean = true) {
        val previous = data
        data = next
        val edit = prefs.edit()
        // Keep history out of the hot timer path. Both keys commit in one edit on submit.
        val changed = previous.copy(active = null) != next.copy(active = null)
        if (changed || !prefs.contains("journal")) {
            edit.putString("journal", json.encodeToString(next.copy(active = null)))
        }
        val a = previous.active
        val b = next.active
        if (!reschedule && !changed && a != null && b != null && !b.paused && !b.review &&
            a.index == b.index && a.resting == b.resting && a.elapsed / 5000 == b.elapsed / 5000) return
        if (b == null) edit.remove("session") else edit.putString("session", json.encodeToString(b))
        edit.apply()
        if (reschedule) schedule()
    }

    fun refresh() {
        val updated = data.today(localDate(now()))
        if (updated != data) {
            quiet()
            save(updated)
        } else schedule()
    }

    private fun schedule() {
        if (!data.plan.alarm) prefs.edit().remove("next").apply()
        if (!data.plan.alarm || !permissions()) {
            manager.cancel(pending)
            quiet()
            return
        }
        val time = now()
        val due = data.prompt?.at ?: data.plan.nextAlarm(time, data.handled)
        // A pending daily alarm must survive opening Route just after its due time.
        val existing = prefs.getLong("next", 0)
        val keep = existing > 0 && existing <= time && localDate(existing) == data.day &&
            data.prompt == null && !data.handled && prefs.getBoolean("daily", false) &&
            prefs.getInt("minute", -1) == data.plan.minute
        val at = if (keep) time + 1000 else maxOf(due, time + 1000)
        val alarm = AlarmManager.AlarmClockInfo(at, app.openRoute())
        try {
            manager.setAlarmClock(alarm, pending)
            prefs.edit().putLong("next", at).putBoolean("daily", data.prompt == null)
                .putInt("minute", data.plan.minute).apply()
        } catch (_: SecurityException) {
            quiet()
        }
    }

    fun fire() {
        val time = now()
        val next = prefs.getLong("next", 0)
        if (next == 0L || next > time + 500L || !data.plan.alarm || !permissions()) return
        prefs.edit().remove("next").apply()
        val j = data.today(localDate(time))
        if (j.handled || localDate(next) != j.day) {
            save(j)
            return
        }
        if (j.active?.slot == Slot.Afternoon && !j.active.paused && !j.active.review &&
            j.prompt != null) {
            save(j.copy(prompt = j.prompt.copy(at = time + 60000)))
            return
        }
        if (j.active?.slot == Slot.Morning) {
            // A morning session can run late. Never replace it with an afternoon session.
            save(j.copy(prompt = Prompt(Signal.Due, time + 120000, rings = 0)))
            return
        }
        val old = j.prompt
        val type = when {
            j.active != null -> Signal.Finish
            old?.signal == Signal.Prepare || old?.signal == Signal.Start -> Signal.Start
            else -> Signal.Due
        }
        save(j.copy(prompt = Prompt(type, time + 120000, old?.ack ?: 0, (old?.rings ?: 0) + 1)))
        try {
            ContextCompat.startForegroundService(app, Intent(app, RingService::class.java))
        } catch (_: IllegalStateException) {
            runCatching { notifications.notify(ID, reminder(app)) }
        }
    }

    fun quiet() {
        app.stopService(Intent(app, RingService::class.java))
        notifications.cancel(ID)
    }

    fun acknowledge() {
        val p = data.prompt ?: return
        if (p.signal != Signal.Due) return
        quiet()
        val time = now()
        save(data.copy(prompt = p.copy(signal = Signal.Prepare,
            ack = time, at = time + data.plan.buffer * 60000L)))
    }

    fun overrideToday() {
        quiet()
        save(data.copy(active = data.active?.takeIf { it.slot == Slot.Morning },
            overrides = (data.overrides + now()).takeLast(365), prompt = null))
    }

    companion object {
        private var instance: Store? = null
        // All callers run on the process main thread, including AlarmReceiver.
        fun get(context: Context) = instance ?: Store(context.applicationContext).also { instance = it }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store.get(context)
        if (intent.action == FIRE) store.fire() else store.refresh()
    }
}

private fun reminder(context: Context): Notification {
    val text = when (Store.get(context).data.prompt?.signal) {
        Signal.Start -> "Preparation time is up. Start your routine."
        Signal.Finish -> "Finish your routine and submit your log."
        else -> "Open Route to acknowledge your routine."
    }
    return NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.notification).setContentTitle("Afternoon routine")
        .setContentText(text).setContentIntent(context.openRoute())
        .setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_ALARM)
        .setOngoing(true).setOnlyAlertOnce(true).build()
}

class RingService : Service() {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(ID, reminder(this))
        val j = Store.get(this).data
        val p = j.prompt
        if (p == null || p.signal == Signal.Prepare || !j.plan.alarm || j.handled ||
            j.day != localDate(now()) || p.at > now() + 121000) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (player == null) {
            val media = MediaPlayer()
            player = media
            runCatching {
                media.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                media.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                media.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                media.isLooping = true
                media.setOnPreparedListener { if (it === player) it.start() }
                media.prepareAsync()
            }.onFailure { media.release(); player = null }
        }
        // A watchdog bounds orphan playback if permissions change or the next alarm fails.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopSelf() }, 150000)
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onDestroy()
    }
}
