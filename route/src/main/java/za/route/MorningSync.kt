package za.route

import android.content.Context
import androidx.compose.runtime.*
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class MorningSync {
    var status by mutableStateOf("Local only · AlgoRecall is not connected")
        private set
    var enabled by mutableStateOf(false)
        private set
    private var busy = false

    fun connect(context: Context, store: Store) {
        val app = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME } ?: return
        enabled = true
        if (busy) return
        val auth = FirebaseAuth.getInstance(app)
        val user = auth.currentUser
        if (user == null) {
            busy = true
            status = "Connecting to Firebase…"
            auth.signInAnonymously().addOnCompleteListener {
                busy = false
                if (it.isSuccessful) connect(context, store)
                else status = "Sign-in unavailable. Saved locally."
            }
            return
        }
        val j = store.data
        val entry = j.receipt
        if (entry == null) {
            status = "Phone ID for pairing · " + user.uid
            return
        }
        if (j.syncedDay == j.day) {
            status = "Morning receipt synced"
            return
        }
        if (app.options.databaseUrl == null) {
            status = "Database URL missing. Saved locally."
            return
        }
        busy = true
        status = "Morning receipt pending · Saved locally"
        val payload = mapOf("slot" to "morning", "date" to j.day, "complete" to true,
            "seconds" to entry.session.total, "variant" to entry.session.variant.name)
        FirebaseDatabase.getInstance(app).getReference("route_v1/morning/${j.day}")
            .setValue(payload).addOnCompleteListener {
                busy = false
                val current = store.data
                if (current.day != j.day) {
                    connect(context, store)
                } else if (it.isSuccessful) {
                    store.save(current.copy(syncedDay = j.day), false)
                    status = "Morning receipt synced"
                } else status = "Sync failed. Check rules for phone ID " + user.uid
            }
    }
}
