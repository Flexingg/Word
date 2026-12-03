package app.word.core.sync

import app.word.core.database.user.SyncCollections
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Two-way sync between Room and Firestore over a [RemoteStore]. Pure logic: no Android or Firebase types, tested with
 * a fake store.
 *
 * Conflict rules (last-write-wins per document, on the `updated` time):
 *  - A local row's time is the moment of its last local change (`sync_outbox.ts`, set by triggers). A remote
 *    document's time is its server `updated`.
 *  - Remote newer than a pending local change: the remote version wins. Local newer or equal: the local version is
 *    pushed and overwrites the remote one.
 *  - Tombstones (`deleted: true`) are ordinary versions, so a delete beats an older edit and a newer edit
 *    resurrects the document (the web's `put` also clears `deleted`).
 *  - Notes are soft-deleted locally (so the vault file can be removed); every other synced row is removed.
 *  - First sync of an account (never wipe): every local row is treated as changed, remote documents are downloaded,
 *    same-document conflicts follow the rules above, except chapterProgress and plan subscriptions, which are
 *    unioned (newest times, highest counts, every completed day) so months of history from either side survive.
 *  - Later pulls ask only for `updated > lastPulled - 2 min` (one field, no composite index); re-seen versions are skipped.
 */
class SyncEngine(
    private val store: DocStore,
    private val remote: RemoteStore,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Called after documents from the cloud were applied to Room (vault export, widgets...). */
    private val onApplied: () -> Unit = {},
) {
    private val mutex = Mutex()

    /** Full cycle: pull every collection, then push local changes. */
    suspend fun sync(uid: String) = mutex.withLock {
        val known = store.meta(META_UID)
        if (known != null && known != uid) store.resetBookkeeping()
        store.setMeta(META_UID, uid)
        val initial = store.meta(metaInitial(uid)) == null
        if (initial) seedOutbox()
        for (c in SyncCollections.ALL) pullLocked(c, initial)
        if (initial) store.setMeta(metaInitial(uid), "1")
        pushLocked()
        store.setMeta(META_LAST_SYNCED, clock().toString())
    }

    /** Pushes pending local changes only. */
    suspend fun push() = mutex.withLock { pushLocked() }

    /** Applies documents delivered by a snapshot listener. */
    suspend fun onRemoteDocs(collection: String, docs: List<RemoteDoc>) = mutex.withLock {
        applyDocs(collection, docs, initial = false)
        val max = docs.maxOfOrNull { it.updated }
        if (max != null && max > (store.metaLong(metaPulled(collection)) ?: 0L)) store.setMeta(metaPulled(collection), max.toString())
    }

    /** Where a listener for [collection] should start from. */
    fun listenSince(collection: String): Long = ((store.metaLong(metaPulled(collection)) ?: 0L) - OVERLAP_MS).coerceAtLeast(0L)

    fun isInitialDone(uid: String): Boolean = store.meta(metaInitial(uid)) != null
    fun lastSyncedAt(): Long? = store.metaLong(META_LAST_SYNCED)
    fun pendingCount(): Int = store.outboxCount()
    fun reset() = store.resetBookkeeping()

    // ----- pull ---------------------------------------------------------------------------------------------------

    private fun seedOutbox() {
        store.transaction {
            for (c in SyncCollections.ALL) for ((id, ts) in store.localIds(c)) store.markDirty(c, id, ts)
        }
    }

    private suspend fun pullLocked(collection: String, initial: Boolean) {
        val since = if (initial) 0L else listenSince(collection)
        val docs = remote.fetchChanged(collection, since)
        applyDocs(collection, docs, initial)
        val max = docs.maxOfOrNull { it.updated } ?: return
        if (max > (store.metaLong(metaPulled(collection)) ?: 0L)) store.setMeta(metaPulled(collection), max.toString())
    }

    private fun applyDocs(collection: String, docs: List<RemoteDoc>, initial: Boolean) {
        var changed = false
        for (d in docs.sortedBy { it.updated }) {
            if (applyOne(collection, d, initial)) changed = true
        }
        if (changed) onApplied()
    }

    /** Returns true when Room changed. */
    private fun applyOne(collection: String, d: RemoteDoc, initial: Boolean): Boolean {
        val dirty = store.outboxEntry(collection, d.id)
        val known = store.remoteState(collection, d.id)
        if (dirty == null && known != null && known.updated != 0L && d.updated <= known.updated) return false

        if (dirty != null) {
            val union = if (initial && !d.deleted) store.mergeInitial(collection, d.id, d.fields) else null
            if (union != null) {
                store.applying {
                    store.apply(collection, d.id, union, d.created, d.updated)
                    store.putRemoteState(collection, d.id, d.updated, false)
                    store.clearDirty(collection, d.id, dirty.ts)
                    store.markDirty(collection, d.id, clock()) // the union is new: push it back
                }
                return true
            }
            if (d.updated <= dirty.ts) { // local wins; it will overwrite the cloud copy on push
                store.putRemoteState(collection, d.id, d.updated, d.deleted)
                return false
            }
        } else {
            // Our own write coming back (or an identical copy): nothing to change.
            val local = store.build(collection, d.id)
            if (local != null && !d.deleted && !local.deleted && sameFields(local.fields, d.fields)) {
                store.putRemoteState(collection, d.id, d.updated, false)
                return false
            }
            if (d.deleted && (local == null || local.deleted)) {
                store.putRemoteState(collection, d.id, d.updated, true)
                return false
            }
        }
        var stored = true
        store.applying {
            if (d.deleted) {
                store.deleteLocal(collection, d.id)
            } else {
                stored = store.apply(collection, d.id, d.fields, d.created, d.updated)
            }
            if (stored) {
                store.putRemoteState(collection, d.id, d.updated, d.deleted)
                if (dirty != null) store.clearDirty(collection, d.id, dirty.ts)
            }
        }
        return stored
    }

    // ----- push ---------------------------------------------------------------------------------------------------

    private suspend fun pushLocked() {
        val entries = store.outbox()
        if (entries.isEmpty()) return
        val writes = ArrayList<RemoteWrite>()
        val sent = ArrayList<Pair<DocStore.OutboxEntry, Boolean>>() // entry, tombstone
        for (e in entries) {
            val state = store.remoteState(e.collection, e.docId)
            val built = store.build(e.collection, e.docId)
            if (built == null) {
                if (state == null || state.deleted) { // nothing in the cloud to delete
                    store.clearDirty(e.collection, e.docId, e.ts)
                    continue
                }
                writes += RemoteWrite(e.collection, e.docId, emptyMap(), deleted = true, created = null)
                sent += e to true
            } else {
                // `created` only for documents the cloud does not have yet, like the web's put().
                writes += RemoteWrite(e.collection, e.docId, built.fields, built.deleted, if (state == null) (built.created ?: e.ts) else null)
                sent += e to built.deleted
            }
        }
        if (writes.isEmpty()) return
        remote.write(writes)
        store.transaction {
            for ((e, tomb) in sent) {
                store.clearDirty(e.collection, e.docId, e.ts)
                // updated = 0: the server time is unknown until the echo arrives, which then compares equal and is skipped.
                store.putRemoteState(e.collection, e.docId, 0L, tomb)
            }
        }
    }

    companion object {
        const val OVERLAP_MS = 2 * 60_000L
        const val META_UID = "uid"
        const val META_LAST_SYNCED = "lastSynced"
        fun metaInitial(uid: String) = "initial:$uid"
        fun metaPulled(collection: String) = "pulled:$collection"
    }
}
