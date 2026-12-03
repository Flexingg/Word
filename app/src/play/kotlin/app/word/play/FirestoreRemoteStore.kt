package app.word.play

import app.word.core.sync.Profile
import app.word.core.sync.RemoteDoc
import app.word.core.sync.RemoteStore
import app.word.core.sync.RemoteWrite
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.Date

/**
 * The cloud side over Firestore: `users/{uid}/apps/word/{collection}/{docId}`, exactly the shape the web writes
 * (web/src/data/collection.ts): a merge `set` with `mergeFields`, `updated = serverTimestamp()`, `deleted` tombstones,
 * `created` only when the document is new. Queries use `updated > since` ordered by `updated` (a single field: no
 * composite index).
 */
internal class FirestoreRemoteStore(private val fs: FirebaseFirestore, private val uid: String) : RemoteStore {
    private val userDoc get() = fs.collection("users").document(uid)
    private val appDoc get() = userDoc.collection("apps").document("word")
    private fun collection(name: String) = appDoc.collection(name)

    private fun since(ms: Long) = Timestamp(Date(ms))

    private fun changedQuery(collection: String, sinceMs: Long): Query =
        collection(collection).whereGreaterThan("updated", since(sinceMs)).orderBy("updated")

    private fun DocumentSnapshot.toRemoteDoc(): RemoteDoc? {
        val data = data ?: return null
        if (metadata.hasPendingWrites()) return null // our own write not yet acknowledged: `updated` is not the server's
        val updated = (data["updated"] as? Timestamp)?.toDate()?.time ?: return null
        return RemoteDoc(
            id = id,
            fields = data - "created" - "updated" - "deleted",
            created = (data["created"] as? Timestamp)?.toDate()?.time,
            updated = updated,
            deleted = data["deleted"] == true,
        )
    }

    override suspend fun fetchChanged(collection: String, sinceMs: Long): List<RemoteDoc> =
        withTimeout(TIMEOUT_MS) { changedQuery(collection, sinceMs).get().await() }.documents.mapNotNull { it.toRemoteDoc() }

    override suspend fun write(writes: List<RemoteWrite>) {
        for (chunk in writes.chunked(400)) {
            val batch = fs.batch()
            for (w in chunk) {
                val payload = HashMap<String, Any?>()
                for ((k, v) in w.fields) payload[k] = v ?: FieldValue.delete()
                payload["updated"] = FieldValue.serverTimestamp()
                payload["deleted"] = w.deleted
                w.created?.let { payload["created"] = Timestamp(Date(it)) }
                batch.set(collection(w.collection).document(w.id), payload, SetOptions.mergeFields(payload.keys.toList()))
            }
            withTimeout(TIMEOUT_MS) { batch.commit().await() }
        }
    }

    override fun listen(collection: String, sinceMs: Long, onDocs: (List<RemoteDoc>) -> Unit, onError: (Throwable) -> Unit): AutoCloseable {
        val reg = changedQuery(collection, sinceMs).addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null || snap == null) { if (err != null) onError(err); return@addSnapshotListener }
            val docs = snap.documentChanges.filter { it.type != DocumentChange.Type.REMOVED }.mapNotNull { it.document.toRemoteDoc() }
            if (docs.isNotEmpty()) onDocs(docs)
        }
        return AutoCloseable { reg.remove() }
    }

    override suspend fun readSettings(): Map<String, Any?>? {
        val snap = withTimeout(TIMEOUT_MS) { appDoc.get().await() }
        return if (snap.exists()) snap.data else null
    }

    override fun listenSettings(onChange: (Map<String, Any?>) -> Unit, onError: (Throwable) -> Unit): AutoCloseable {
        val reg = appDoc.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) { onError(err); return@addSnapshotListener }
            if (snap != null && !snap.metadata.hasPendingWrites()) onChange(snap.data ?: emptyMap())
        }
        return AutoCloseable { reg.remove() }
    }

    override suspend fun mergeSettings(fields: Map<String, Any?>) {
        // A merge set deep-merges nested maps and leaves every other field (theme, unknown future fields) alone.
        withTimeout(TIMEOUT_MS) { appDoc.set(fields, SetOptions.merge()).await() }
    }

    override suspend fun ensureProfile(profile: Profile) {
        val ref = userDoc
        val snap = withTimeout(TIMEOUT_MS) { ref.get().await() }
        val fields = mapOf(
            "displayName" to (profile.displayName ?: ""),
            "email" to (profile.email ?: ""),
            "photoURL" to (profile.photoUrl ?: ""),
        )
        if (!snap.exists()) {
            withTimeout(TIMEOUT_MS) {
                ref.set(fields + mapOf("createdAt" to FieldValue.serverTimestamp(), "lastSeenAt" to FieldValue.serverTimestamp(), "apps" to mapOf("word" to true))).await()
            }
        } else {
            withTimeout(TIMEOUT_MS) {
                ref.set(fields + mapOf("lastSeenAt" to FieldValue.serverTimestamp(), "apps" to mapOf("word" to true)), SetOptions.merge()).await()
            }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 60_000L
    }
}
