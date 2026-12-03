package app.word.core.sync

import app.word.core.database.user.SyncCollections
import app.word.core.database.user.UserDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CloudSyncFactory @Inject constructor(
    private val db: UserDatabase,
    private val settings: SettingsSync,
) {
    fun create(uid: String, remote: RemoteStore, scope: CoroutineScope, onStatus: (SyncStatus) -> Unit, onOffline: () -> Unit): CloudSyncSession {
        val store = DocStore(db)
        return CloudSyncSession(uid, db, store, SyncEngine(store, remote), remote, settings, scope, onStatus, onOffline)
    }
}

/**
 * Everything that happens while one account is signed in: sync now, debounced push of local changes, snapshot
 * listeners while the app is in the foreground. All work runs on [scope] (a background dispatcher).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CloudSyncSession(
    private val uid: String,
    private val db: UserDatabase,
    private val store: DocStore,
    val engine: SyncEngine,
    private val remote: RemoteStore,
    private val settings: SettingsSync,
    private val scope: CoroutineScope,
    private val onStatus: (SyncStatus) -> Unit,
    /** A sync could not finish (typically offline): ask for a retry once the network is back. */
    private val onOffline: () -> Unit,
    private val pushDebounceMs: Long = 3_000,
) {
    private val syncLock = Mutex()
    private var live: Job? = null
    private val listeners = ArrayList<AutoCloseable>()
    @Volatile private var lastRemoteSettings: Map<String, Any?>? = null
    @Volatile private var status = SyncStatus(lastSyncedAt = engine.lastSyncedAt(), pending = engine.pendingCount())

    private fun publish(update: (SyncStatus) -> SyncStatus) {
        status = update(status).copy(pending = runCatching { engine.pendingCount() }.getOrDefault(status.pending))
        onStatus(status)
    }

    /** Pull everything newer, push everything local, reconcile settings. */
    suspend fun syncNow() = syncLock.withLock {
        publish { it.copy(syncing = true, error = null) }
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                engine.sync(uid)
                reconcileSettings()
            }
            publish { it.copy(syncing = false, lastSyncedAt = engine.lastSyncedAt(), error = null) }
        } catch (t: Throwable) {
            publish { it.copy(syncing = false, error = t.message ?: t.javaClass.simpleName) }
            onOffline()
        }
    }

    private suspend fun reconcileSettings(fresh: Map<String, Any?>? = null) {
        val raw = fresh ?: remote.readSettings()
        lastRemoteSettings = raw
        val push = settings.reconcile(raw, store)
        if (push != null) remote.mergeSettings(push)
    }

    private suspend fun pushPending() = syncLock.withLock {
        if (engine.pendingCount() == 0) return@withLock
        publish { it.copy(syncing = true) }
        try {
            withTimeout(SYNC_TIMEOUT_MS) { engine.push() }
            publish { it.copy(syncing = false, lastSyncedAt = System.currentTimeMillis(), error = null) }
        } catch (t: Throwable) {
            publish { it.copy(syncing = false, error = t.message ?: t.javaClass.simpleName) }
            onOffline()
        }
    }

    /** Starts debounced push and the snapshot listeners (call when the app comes to the foreground). */
    fun startLive() {
        if (live != null) return
        val job = scope.launch {
            db.invalidationTracker.createFlow("sync_outbox", emitInitialState = false)
                .debounce(pushDebounceMs).onEach { pushPending() }.launchIn(this)
            settings.localChanges.debounce(pushDebounceMs).onEach {
                runCatching { syncLock.withLock { reconcileSettings(lastRemoteSettings ?: remote.readSettings()) } }
            }.launchIn(this)
        }
        live = job
        if (!engine.isInitialDone(uid)) return // the first full sync starts listeners' base; they would only duplicate it
        for (c in SyncCollections.ALL) {
            listeners += remote.listen(
                c, engine.listenSince(c),
                onDocs = { docs -> if (docs.isNotEmpty()) scope.launch { runCatching { engine.onRemoteDocs(c, docs); publish { it } } } },
                onError = { },
            )
        }
        listeners += remote.listenSettings(
            onChange = { raw -> scope.launch { runCatching { syncLock.withLock { reconcileSettings(raw) } } } },
            onError = { },
        )
    }

    fun stopLive() {
        live?.cancel(); live = null
        listeners.forEach { runCatching { it.close() } }
        listeners.clear()
    }

    fun stop() = stopLive()

    /** Sign-out: stop, forget the bookkeeping (local data stays). */
    fun reset() {
        stop()
        engine.reset()
    }

    companion object {
        const val SYNC_TIMEOUT_MS = 120_000L
    }
}
