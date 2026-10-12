package app.word.core.media

import app.word.core.data.AudioEntry
import app.word.core.data.AudioManifest
import app.word.core.data.AudioManifestRepository
import app.word.core.data.BibleRepository
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Book names + manifest in one place: titles, durations, and which chapters have audio. */
@Singleton
class AudioCatalog @Inject constructor(
    private val bible: BibleRepository,
    private val manifestRepo: AudioManifestRepository,
) {
    @Volatile private var books: List<Book> = emptyList()

    /** Chapters that answered 404 for every source at runtime. */
    private val runtimeMissing: MutableSet<ChapterRef> = ConcurrentHashMap.newKeySet()

    val manifest: AudioManifest get() = manifestRepo.manifest

    suspend fun ensureLoaded(): List<Book> {
        books.takeIf { it.isNotEmpty() }?.let { return it }
        return bible.books().also { books = it }
    }

    fun book(id: Int): Book? = books.firstOrNull { it.id == id }
    fun bookName(id: Int): String = book(id)?.name ?: "Book $id"
    fun title(ref: ChapterRef): String = "${bookName(ref.book)} ${ref.chapter}"
    fun chapterCounts(): List<Int> = books.sortedBy { it.id }.map { it.chapterCount }

    fun entry(ref: ChapterRef): AudioEntry? = book(ref.book)?.let { manifest.entry(it.name, ref.chapter) }

    /** False if the manifest is known and lacks the chapter (e.g. Galatians), or a source returned 404 twice. */
    fun hasAudio(ref: ChapterRef): Boolean {
        if (ref in runtimeMissing) return false
        val b = book(ref.book) ?: return true
        return manifest.hasAudio(b.name, ref.chapter)
    }

    fun markMissing(ref: ChapterRef) { runtimeMissing += ref }

    fun queue(): ChapterQueue = ChapterQueue(chapterCounts(), ::hasAudio)
}
