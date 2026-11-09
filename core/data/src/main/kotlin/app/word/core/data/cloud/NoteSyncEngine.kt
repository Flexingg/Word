package app.word.core.data.cloud

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps this device's notes and the cloud copy the same, in both directions, while it runs.
 *
 * The rule is "the most recently edited copy wins", per note, by [SyncNote.updated]:
 * - A note from the cloud replaces the local one only if it is newer ([LocalNotes.applyRemote] decides).
 * - A local note is sent only if it is newer than the cloud copy this device last saw or sent.
 *
 * The one thing that must not happen is an out-of-date device overwriting a newer note, so nothing is sent until the
 * cloud's current state has been seen once, and the server refuses a write that is older than what it holds (see the
 * security rules in docs/CLOUD_SETUP.md); a refused write just waits for the newer copy to arrive.
 *
 * Pure Kotlin over [LocalNotes] and [RemoteNotes], so it is tested with fakes.
 */
class NoteSyncEngine(
    private val local: LocalNotes,
    private val remote: RemoteNotes,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val retryAfterMs: Long = RETRY_MS,
) {
    /** For each note, the newest `updated` this device knows the cloud has (seen there or sent there). */
    private val known = HashMap<String, Long>()
    private val lock = Mutex()
    private val seenCloud = CompletableDeferred<Unit>()
    private val retryScheduled = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile private var lastLocal: List<SyncNote> = emptyList()

    // Two independent things can need attention; the status shows whichever is active, so fixing one never hides the other.
    @Volatile private var sizeProblem = false
    @Volatile private var networkProblem = false
    @Volatile private var deniedProblem = false

    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Runs until cancelled. */
    suspend fun run() {
        _status.value = SyncStatus(running = true)
        try {
            // The scope stays open for as long as the two collectors do, so "running" is true until cancelled.
            coroutineScope {
                launch { remote.changes().collect { onRemote(it) } }
                launch { local.all.collect { onLocal(it, this@coroutineScope) } }
            }
        } finally {
            _status.update { it.copy(running = false) }
        }
    }

    private suspend fun onRemote(batch: List<SyncNote>) {
        for (n in batch) {
            lock.withLock { known[n.id] = maxOf(known[n.id] ?: Long.MIN_VALUE, n.updated) }
            // Recorded first, so the local change this causes is not mistaken for an edit that needs sending.
            local.applyRemote(n)
        }
        seenCloud.complete(Unit)
        _status.update { it.copy(lastSyncedAt = now()) }
    }

    private suspend fun onLocal(list: List<SyncNote>, scope: CoroutineScope) {
        lastLocal = list
        seenCloud.await()
        val outgoing = ArrayList<Pair<SyncNote, Long?>>()
        var tooLarge = false
        lock.withLock {
            for (n in list) {
                val seen = known[n.id]
                if (seen != null && n.updated <= seen) continue
                // A note deleted before it ever reached the cloud has nothing to tell it.
                if (n.deleted && seen == null) continue
                if (n.title.length + n.body.length > MAX_CHARS) { tooLarge = true; continue }
                outgoing += n to seen
                known[n.id] = n.updated
            }
        }
        sizeProblem = tooLarge
        publishProblem()
        for ((note, previous) in outgoing) {
            _status.update { it.copy(pending = it.pending + 1) }
            scope.launch { send(note, previous, scope) }
        }
    }

    private suspend fun send(note: SyncNote, previous: Long?, scope: CoroutineScope) {
        val result = remote.push(note)
        when (result) {
            PushResult.OK -> {
                networkProblem = false
                deniedProblem = false
                _status.update { it.copy(lastSyncedAt = now()) }
                publishProblem()
            }
            // The cloud has something newer: it is on its way through remote.changes(), which updates everything.
            PushResult.REJECTED_STALE -> Unit
            PushResult.FAILED, PushResult.DENIED -> {
                lock.withLock {
                    if (known[note.id] == note.updated) {
                        if (previous == null) known.remove(note.id) else known[note.id] = previous
                    }
                }
                if (result == PushResult.DENIED) deniedProblem = true else networkProblem = true
                publishProblem()
                scheduleRetry(scope)
            }
        }
        _status.update { it.copy(pending = (it.pending - 1).coerceAtLeast(0)) }
    }

    private fun publishProblem() {
        val message = when {
            deniedProblem -> "The cloud refused the sync. Check the Firestore rules in the setup guide."
            networkProblem -> "Could not reach the cloud. Will try again."
            sizeProblem -> "A note is too large to sync"
            else -> null
        }
        _status.update { it.copy(problem = message) }
    }

    /** Looks at everything again after a while, so a failed send is not forgotten if nothing else changes. */
    private fun scheduleRetry(scope: CoroutineScope) {
        if (!retryScheduled.compareAndSet(false, true)) return
        scope.launch {
            delay(retryAfterMs)
            retryScheduled.set(false)
            onLocal(lastLocal, scope)
        }
    }

    companion object {
        const val RETRY_MS = 30_000L

        /** Firestore documents hold 1 MiB; this keeps a note comfortably inside it even in a 4-byte script. */
        const val MAX_CHARS = 240_000
    }
}
