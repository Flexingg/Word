package app.word.core.cloud

import app.word.core.data.cloud.BackupMeta
import app.word.core.data.cloud.CloudBackupStore
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The account's one backup at `users/{uid}/backup`: a `meta` document and numbered `chunk-0000`... documents holding the
 * compressed backup in pieces that fit Firestore's 1 MiB document limit. `meta` is written last, so a backup that is
 * listed in it is always complete.
 */
@Singleton
class FirestoreBackupStore @Inject constructor() : CloudBackupStore {
    private fun dir(uid: String): CollectionReference =
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("backup")

    private fun chunkId(i: Int) = "chunk-%04d".format(i)

    override suspend fun upload(uid: String, meta: BackupMeta, chunks: List<String>) {
        val db = FirebaseFirestore.getInstance()
        val dir = dir(uid)
        val previous = runCatching { meta(uid)?.chunks }.getOrNull() ?: 0
        // A request is capped at 10 MiB, so the pieces go up a few at a time.
        chunks.withIndex().chunked(GROUP).forEach { group ->
            db.batch().also { batch -> group.forEach { (i, text) -> batch.set(dir.document(chunkId(i)), mapOf(DATA to text)) } }
                .commit().await()
        }
        dir.document(META).set(
            mapOf(
                CREATED_AT to meta.createdAt, APP_VERSION to meta.appVersion, RAW_BYTES to meta.rawBytes,
                PACKED_BYTES to meta.packedBytes, CHUNKS to meta.chunks,
            ),
        ).await()
        // A shorter backup than the last one leaves pieces nobody refers to any more.
        for (i in chunks.size until previous) dir.document(chunkId(i)).delete().await()
    }

    override suspend fun meta(uid: String): BackupMeta? {
        val doc = dir(uid).document(META).get().await()
        if (!doc.exists()) return null
        return BackupMeta(
            createdAt = doc.getLong(CREATED_AT) ?: return null,
            appVersion = doc.getString(APP_VERSION).orEmpty(),
            rawBytes = doc.getLong(RAW_BYTES)?.toInt() ?: 0,
            packedBytes = doc.getLong(PACKED_BYTES)?.toInt() ?: 0,
            chunks = doc.getLong(CHUNKS)?.toInt() ?: return null,
        )
    }

    override suspend fun download(uid: String): List<String>? {
        val meta = meta(uid) ?: return null
        val dir = dir(uid)
        return (0 until meta.chunks).map { i -> dir.document(chunkId(i)).get().await().getString(DATA) ?: return null }
    }

    override suspend fun deleteAll(uid: String) {
        val db = FirebaseFirestore.getInstance()
        val docs = dir(uid).get().await().documents
        docs.chunked(DELETE_PAGE).forEach { page ->
            db.batch().also { batch -> page.forEach { batch.delete(it.reference) } }.commit().await()
        }
    }

    private companion object {
        const val META = "meta"
        const val DATA = "data"
        const val CREATED_AT = "createdAt"
        const val APP_VERSION = "appVersion"
        const val RAW_BYTES = "rawBytes"
        const val PACKED_BYTES = "packedBytes"
        const val CHUNKS = "chunks"
        const val GROUP = 8
        const val DELETE_PAGE = 400
    }
}
