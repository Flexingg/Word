package app.word.core.cloud

import app.word.core.data.cloud.PushResult
import app.word.core.data.cloud.RemoteNotes
import app.word.core.data.cloud.RemoteNotesFactory
import app.word.core.data.cloud.SyncNote
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirestoreRemoteNotesFactory @Inject constructor() : RemoteNotesFactory {
    override fun create(uid: String): RemoteNotes = FirestoreRemoteNotes(FirebaseFirestore.getInstance(), uid)
}

/**
 * One document per note at `users/{uid}/notes/{noteId}`. Firestore keeps a local cache, so the first snapshot is quick
 * and works offline; later snapshots deliver only what changed.
 */
class FirestoreRemoteNotes(private val db: FirebaseFirestore, private val uid: String) : RemoteNotes {
    private val notes: CollectionReference get() = db.collection("users").document(uid).collection("notes")

    override fun changes(): Flow<List<SyncNote>> = callbackFlow {
        val registration = notes.addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot == null) return@addSnapshotListener
            val batch = snapshot.documentChanges
                .filter { it.type != DocumentChange.Type.REMOVED }
                // A document with pending writes is this device's own edit that the server has not confirmed yet.
                .filterNot { it.document.metadata.hasPendingWrites() }
                .mapNotNull { NoteDocs.fromMap(it.document.data, it.document.id) }
            // Always sent, even when empty: the first snapshot tells the engine it has now seen the cloud.
            trySend(batch)
        }
        awaitClose { registration.remove() }
    }

    /**
     * Writes the note unless the cloud already holds a newer one, checked and written in one transaction. A transaction
     * needs a connection, so offline this fails and is retried; the note is safe in the local database meanwhile.
     */
    override suspend fun push(note: SyncNote): PushResult = try {
        val ref = notes.document(note.id)
        val stale = db.runTransaction(
            Transaction.Function { tx ->
                val current = tx.get(ref).getLong(NoteDocs.UPDATED)
                if (current != null && current > note.updated) {
                    true
                } else {
                    tx.set(ref, NoteDocs.toMap(note))
                    false
                }
            },
        ).await()
        if (stale) PushResult.REJECTED_STALE else PushResult.OK
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) PushResult.DENIED else PushResult.FAILED
    } catch (e: Exception) {
        PushResult.FAILED
    }

    override suspend fun deleteAll() {
        while (true) {
            val page = notes.limit(DELETE_PAGE.toLong()).get().await()
            if (page.isEmpty) return
            db.batch().also { batch -> page.documents.forEach { batch.delete(it.reference) } }.commit().await()
        }
    }

    private companion object {
        const val DELETE_PAGE = 400
    }
}
