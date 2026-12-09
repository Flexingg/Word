package app.word.core.sync

import javax.inject.Inject
import javax.inject.Singleton

data class CloudBookTocEntry(
    val idx: Int,
    val level: Int = 1,
    val title: String,
)

data class CloudBookMeta(
    val id: String,
    val title: String,
    val author: String = "",
    val language: String = "en",
    val about: String = "",
    val format: String = "epub",
    val contentHash: String = "",
    val sectionCount: Int = 0,
    val toc: List<CloudBookTocEntry> = emptyList(),
    val updated: Long = 0L,
)

data class CloudBookChapter(
    val idx: Int,
    val level: Int = 1,
    val title: String,
    val text: String,
)

/**
 * Syncs user-imported book text across the signed-in user's own devices via cloud storage.
 * Book text only leaves the device when the user opts a book into "Sync across my devices".
 */
interface BookCloudSync {
    suspend fun uploadBook(meta: CloudBookMeta, chapters: List<CloudBookChapter>)
    suspend fun deleteBook(bookId: String)
    suspend fun listCloudBooks(): List<CloudBookMeta>
    suspend fun downloadBook(bookId: String): Pair<CloudBookMeta, List<CloudBookChapter>>?
}

@Singleton
class NoopBookCloudSync @Inject constructor() : BookCloudSync {
    override suspend fun uploadBook(meta: CloudBookMeta, chapters: List<CloudBookChapter>) = Unit
    override suspend fun deleteBook(bookId: String) = Unit
    override suspend fun listCloudBooks(): List<CloudBookMeta> = emptyList()
    override suspend fun downloadBook(bookId: String): Pair<CloudBookMeta, List<CloudBookChapter>>? = null
}
