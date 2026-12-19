package za.route.session

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import za.route.data.OwnershipRejected
import za.route.data.RouteDatabase
import za.route.data.RouteRepository
import za.route.data.migration.LegacyImporter
import za.route.data.migration.LegacyInventory
import za.route.domain.timer.GuidedClock
import za.route.ui.RouteController

/** The steps of the final-source fence and ownership transition, in execution order. */
internal enum class OwnershipStep { FENCE, CAPTURE, IMPORT, READ_BACK, SOURCE_CHECK, COMMIT }

internal sealed interface OwnershipState {
    /** Nothing operational is exposed. The Activity shows a neutral preparing surface. */
    data object Preparing : OwnershipState

    /** Room is the only owner. [session] exists only in this state. */
    data class Ready(val session: RouteSession) : OwnershipState

    /** The transition stopped before the durable marker. Nothing was activated and retry is safe. */
    data class Failed(val step: OwnershipStep?, val detail: String) : OwnershipState
}

/** Everything an adapter may use. It cannot be constructed before ownership is durable. */
internal class RouteSession(
    val repository: RouteRepository,
    val coordinator: RouteSessionCoordinator,
    val controller: RouteController,
)

/**
 * The single process-scoped owner of the database, repository, coordinator, clock and coroutine scope.
 *
 * Cutover protocol, retried safely from the top after any failure or process death:
 * 1. Fence: retire every prototype writer path (alarm entry, notification). No production code writes `route_v1`.
 * 2. Barrier: the capture waits for pending SharedPreferences writes to reach disk.
 * 3. Capture the final `route_v1` inventory.
 * 4. Replay it transactionally into Room.
 * 5. Read the persisted evidence back.
 * 6. Capture again and require an identical fingerprint. A change restarts from step 3.
 * 7-8. In one Room transaction, re-verify the evidence, initialize native configuration from it and
 *      insert the ownership marker.
 * 9. Only then create the coordinator and expose commands.
 *
 * A committed marker is never reversed. A later launch skips straight to step 9 and never consults the
 * prototype source, which remains untouched as recovery evidence.
 */
internal class RouteProcessOwner(
    private val database: RouteDatabase,
    private val source: suspend () -> LegacyInventory,
    private val fence: () -> Unit = {},
    private val clock: GuidedClock = AndroidSessionClock(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val interfaceScope: () -> CoroutineScope = { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) },
    /** Test seam for deliberate failures. Production never sets it. */
    private val beforeStep: (OwnershipStep) -> Unit = {},
) {
    private val mutableState = MutableStateFlow<OwnershipState>(OwnershipState.Preparing)
    val state: StateFlow<OwnershipState> = mutableState.asStateFlow()
    private val repository = RouteRepository(database, nowMillis)
    private val importer = LegacyImporter(database)
    private var transition: Job? = null
    private var foreground = false

    /** Idempotent. Call from every entry point that needs Route state. */
    @Synchronized
    fun start() {
        if (mutableState.value is OwnershipState.Ready || transition?.isActive == true) return
        mutableState.value = OwnershipState.Preparing
        transition = scope.launch { run() }
    }

    fun retry() = start()

    /**
     * Main-thread lifecycle events from the Activity. A departure is forwarded synchronously. A visible surface
     * that appears before ownership is ready is replayed when the session becomes available.
     */
    fun setForeground(visible: Boolean) {
        foreground = visible
        val session = (mutableState.value as? OwnershipState.Ready)?.session ?: return
        if (visible) session.controller.onForeground() else session.controller.onBackground()
    }

    private suspend fun run() {
        var step: OwnershipStep? = null
        try {
            if (repository.ownership() == null) {
                var committed = false
                repeat(MAX_CAPTURES) { attempt ->
                    if (committed) return@repeat
                    step = OwnershipStep.FENCE; beforeStep(OwnershipStep.FENCE); fence()
                    step = OwnershipStep.CAPTURE; beforeStep(OwnershipStep.CAPTURE)
                    val captured = source()
                    step = OwnershipStep.IMPORT; beforeStep(OwnershipStep.IMPORT)
                    importer.replay(captured)
                    step = OwnershipStep.READ_BACK; beforeStep(OwnershipStep.READ_BACK)
                    checkNotNull(importer.verifyLatest(captured)) { "Imported evidence failed read-back" }
                    step = OwnershipStep.SOURCE_CHECK; beforeStep(OwnershipStep.SOURCE_CHECK)
                    if (source().fingerprint != captured.fingerprint) return@repeat
                    step = OwnershipStep.COMMIT; beforeStep(OwnershipStep.COMMIT)
                    repository.commitOwnership(captured)
                    committed = true
                }
                if (!committed) {
                    fail(OwnershipStep.SOURCE_CHECK,
                        "The earlier Route data kept changing while it was being read. Close other Route windows and retry.")
                    return
                }
            }
            val ready = session()
            withContext(Dispatchers.Main.immediate) {
                mutableState.value = OwnershipState.Ready(ready)
                if (foreground) ready.controller.onForeground()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val detail = when (failure) {
                is OwnershipRejected -> failure.message
                else -> failure.message ?: failure::class.java.simpleName
            }
            fail(step, "Route could not take over its saved data. $detail")
        }
    }

    /** Release the transition before publishing, so an immediate retry from the UI is never ignored. */
    private fun fail(step: OwnershipStep?, detail: String) {
        synchronized(this) { transition = null }
        mutableState.value = OwnershipState.Failed(step, detail)
    }

    private fun session(): RouteSession {
        val coordinator = RouteSessionCoordinator(repository, clock, scope)
        return RouteSession(repository, coordinator, RouteController(repository, coordinator, interfaceScope(), clock))
    }

    companion object {
        private const val MAX_CAPTURES = 3
        @Volatile private var instance: RouteProcessOwner? = null

        /** Test seam: lets an instrumented test host the production Activity on an isolated database. */
        internal fun install(owner: RouteProcessOwner?) { synchronized(this) { instance = owner } }

        fun get(context: Context): RouteProcessOwner = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                RouteProcessOwner(RouteDatabase.open(app), { LegacySource.capture(app) }, { LegacyAlarmRetirement.retire(app) })
                    .also { instance = it }
            }
        }
    }
}
