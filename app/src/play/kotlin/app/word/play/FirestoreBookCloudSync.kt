package app.word.play

import android.content.Context
import app.word.core.sync.AccountManager
import app.word.core.sync.BookCloudSync
import app.word.core.sync.CloudBookChapter
import app.word.core.sync.CloudBookMeta
import app.word.core.sync.CloudBookTocEntry
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cloud persistence for opted-in personal books under `users/{uid}/apps/word/books/{bookId}`
 * and `/chapters/{idx}`. Matches `firestore.rules` field caps strictly.
 */
@Singleton
internal class FirestoreBookCloudSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accounts: AccountManager,
) : BookCloudSync {
    private val fs: FirebaseFirestore get() { PlayFirebase.init(context); return PlayFirebase.firestore }

    private fun booksCollection() = accounts.account.value?.uid?.let { uid ->
        fs.collection("users").document(uid).collection("apps").document("word").collection("books")
    }

    override suspend fun uploadBook(meta: CloudBookMeta, chapters: List<CloudBookChapter>) = withContext(Dispatchers.IO) {
        val col = booksCollection() ?: return@withContext
        val bookRef = col.document(meta.id)
        val tocPayload = meta.toc.take(MAX_TOC_ENTRIES).map { entry ->
            mapOf(
                "idx" to entry.idx.coerceAtLeast(0),
                "level" to entry.level.coerceAtLeast(1),
                "title" to entry.title.take(MAX_TITLE_CHARS),
            )
        }
        val metaFields = hashMapOf<String, Any>(
            "title" to meta.title.take(MAX_TITLE_CHARS),
            "author" to meta.author.take(MAX_AUTHOR_CHARS),
            "language" to meta.language.ifBlank { "en" }.take(MAX_SHORT_CHARS),
            "about" to meta.about.take(MAX_ABOUT_CHARS),
            "format" to meta.format.ifBlank { "epub" }.take(MAX_SHORT_CHARS),
            "contentHash" to meta.contentHash.take(MAX_HASH_CHARS),
            "sectionCount" to meta.sectionCount.coerceAtLeast(chapters.size).coerceAtLeast(0),
            "toc" to tocPayload,
            "created" to FieldValue.serverTimestamp(),
            "updated" to FieldValue.serverTimestamp(),
            "deleted" to false,
        )
        withTimeout(TIMEOUT_MS) { bookRef.set(metaFields, SetOptions.merge()).await() }

        // Keep each batch well under Firestore's 10 MiB RPC limit even when chapters approach 200 KB.
        for (chunk in chapters.chunked(CHAPTER_BATCH_SIZE)) {
            val batch = fs.batch()
            for (ch in chunk) {
                val chRef = bookRef.collection("chapters").document(ch.idx.toString())
                val chFields = hashMapOf<String, Any>(
                    "idx" to ch.idx.coerceAtLeast(0),
                    "level" to ch.level.coerceAtLeast(1),
                    "title" to ch.title.take(MAX_TITLE_CHARS),
                    "text" to ch.text.take(MAX_CHAPTER_TEXT_CHARS),
                    "updated" to FieldValue.serverTimestamp(),
                )
                batch.set(chRef, chFields)
            }
            withTimeout(TIMEOUT_MS) { batch.commit().await() }
        }
    }

    override suspend fun deleteBook(bookId: String) {
        withContext(Dispatchers.IO) {
            val col = booksCollection() ?: return@withContext
            val bookRef = col.document(bookId)
            val chaptersSnap = withTimeout(TIMEOUT_MS) { bookRef.collection("chapters").get().await() }
            for (chunk in chaptersSnap.documents.chunked(DELETE_BATCH_SIZE)) {
                val batch = fs.batch()
                for (doc in chunk) batch.delete(doc.reference)
                withTimeout(TIMEOUT_MS) { batch.commit().await() }
            }
            withTimeout(TIMEOUT_MS) { bookRef.delete().await() }
        }
    }

    override suspend fun listCloudBooks(): List<CloudBookMeta> = withContext(Dispatchers.IO) {
        val col = booksCollection() ?: return@withContext emptyList()
        val snap = withTimeout(TIMEOUT_MS) { col.get().await() }
        snap.documents.mapNotNull { it.toCloudBookMeta() }
    }

    override suspend fun downloadBook(bookId: String): Pair<CloudBookMeta, List<CloudBookChapter>>? = withContext(Dispatchers.IO) {
        val col = booksCollection() ?: return@withContext null
        val bookRef = col.document(bookId)
        val doc = withTimeout(TIMEOUT_MS) { bookRef.get().await() }
        val meta = doc.toCloudBookMeta() ?: return@withContext null
        val chapSnap = withTimeout(TIMEOUT_MS) { bookRef.collection("chapters").orderBy("idx").get().await() }
        val chapters = chapSnap.documents.mapNotNull { d ->
            val idx = (d.getLong("idx") ?: return@mapNotNull null).toInt()
            val level = (d.getLong("level") ?: 1L).toInt().coerceAtLeast(1)
            val title = d.getString("title") ?: ""
            val text = d.getString("text") ?: ""
            CloudBookChapter(idx = idx, level = level, title = title, text = text)
        }
        meta to chapters
    }

    private fun DocumentSnapshot.toCloudBookMeta(): CloudBookMeta? {
        if (!exists() || getBoolean("deleted") == true) return null
        val rawToc = get("toc") as? List<*> ?: emptyList<Any?>()
        val toc = rawToc.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val idx = (m["idx"] as? Number)?.toInt() ?: (m["section"] as? Number)?.toInt() ?: return@mapNotNull null
            val level = ((m["level"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
            val title = m["title"] as? String ?: return@mapNotNull null
            CloudBookTocEntry(idx = idx, level = level, title = title)
        }
        return CloudBookMeta(
            id = id,
            title = getString("title") ?: id,
            author = getString("author") ?: "",
            language = getString("language") ?: "en",
            about = getString("about") ?: "",
            format = getString("format") ?: "epub",
            contentHash = getString("contentHash") ?: "",
            sectionCount = (getLong("sectionCount") ?: 0L).toInt(),
            toc = toc,
            updated = (get("updated") as? Timestamp)?.toDate()?.time ?: 0L,
        )
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val CHAPTER_BATCH_SIZE = 20
        const val DELETE_BATCH_SIZE = 400
        const val MAX_TOC_ENTRIES = 500
        const val MAX_TITLE_CHARS = 200
        const val MAX_AUTHOR_CHARS = 200
        const val MAX_SHORT_CHARS = 32
        const val MAX_ABOUT_CHARS = 4_000
        const val MAX_HASH_CHARS = 128
        const val MAX_CHAPTER_TEXT_CHARS = 200_000
    }
}
