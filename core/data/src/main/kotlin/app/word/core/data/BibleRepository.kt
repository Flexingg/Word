package app.word.core.data

import app.word.core.database.dao.BookDao
import app.word.core.database.dao.CrossRefDao
import app.word.core.database.dao.LexiconDao
import app.word.core.database.dao.MetaDao
import app.word.core.database.dao.VerseDao
import app.word.core.database.entity.BookEntity
import app.word.core.database.entity.VerseEntity
import app.word.core.markdown.ExportContext
import app.word.core.model.Book
import app.word.core.model.Chapter
import app.word.core.model.CrossRef
import app.word.core.model.Footnote
import app.word.core.model.Heading
import app.word.core.model.LexiconEntry
import app.word.core.model.Occurrence
import app.word.core.model.ReferenceFormatter
import app.word.core.model.ReferenceParser
import app.word.core.model.SearchHit
import app.word.core.model.StrongsCode
import app.word.core.model.Testament
import app.word.core.model.TokenParser
import app.word.core.model.Verse
import app.word.core.model.VerseId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A verse range with its text, used for cross-reference previews. */
data class VerseSnippet(val start: VerseId, val end: VerseId, val label: String, val text: String)

data class CrossRefPreview(val votes: Int, val target: VerseSnippet)

/** Book id range filter for search; defaults to the whole Bible. */
data class SearchScope(val minBook: Int = 1, val maxBook: Int = 66) {
    companion object {
        val ALL = SearchScope()
        val OT = SearchScope(1, 39)
        val NT = SearchScope(40, 66)
        fun book(id: Int) = SearchScope(id, id)
    }
}

@Singleton
class BibleRepository @Inject constructor(
    private val bookDao: BookDao,
    private val verseDao: VerseDao,
    private val lexiconDao: LexiconDao,
    private val crossRefDao: CrossRefDao,
    private val metaDao: MetaDao,
) {
    private val io: CoroutineDispatcher = Dispatchers.IO
    private val booksLock = Mutex()
    private var booksCache: List<Book>? = null

    suspend fun books(): List<Book> {
        booksCache?.let { return it }
        return booksLock.withLock {
            booksCache ?: withContext(io) { bookDao.all().map { it.toModel() } }.also { booksCache = it }
        }
    }

    @Volatile private var verseCountCache: Map<Int, Int>? = null

    /** Verses per chapter keyed by chapter id (book * 1000 + chapter). */
    suspend fun verseCounts(): Map<Int, Int> {
        verseCountCache?.let { return it }
        return withContext(io) {
            verseDao.verseCounts().associate { it.book * 1000 + it.chapter to it.n }
        }.also { verseCountCache = it }
    }

    /** The bundled reading plans (WordWideWeb's) as stored in bible.db. */
    suspend fun bundledPlanJson(): List<Pair<String, String>> = withContext(io) { metaDao.plans().map { it.id to it.json } }

    suspend fun book(id: Int): Book? = books().firstOrNull { it.id == id }

    /** Alias -> book id map for [ReferenceParser]. */
    suspend fun referenceParser(): ReferenceParser = ReferenceParser(ReferenceParser.aliasMap(books()))

    /** Whole chapter incl. headings, footnotes and parsed tokens; null if it does not exist. */
    suspend fun chapter(book: Int, chapter: Int): Chapter? = withContext(io) {
        val b = book(book) ?: return@withContext null
        val verses = verseDao.chapter(book, chapter)
        if (verses.isEmpty()) return@withContext null
        val from = VerseId.of(book, chapter, 0).value
        val to = VerseId.of(book, chapter, 999).value
        val headings = verseDao.headings(from, to).map { Heading(it.id, VerseId(it.verseId), it.level, it.text) }
        val footnotes = verseDao.footnotes(from, to)
            .map { Footnote(it.id, VerseId(it.verseId), it.marker, it.pos, it.text) }
        Chapter(
            book = b,
            chapter = chapter,
            verses = verses.map { it.toModel() },
            headings = headings.groupBy { it.verseId },
            footnotes = footnotes.groupBy { it.verseId },
        )
    }

    /** Next chapter in canonical order, crossing book boundaries; null after Revelation 22. */
    suspend fun nextChapter(book: Int, chapter: Int): Pair<Int, Int>? {
        val b = book(book) ?: return null
        return when {
            chapter < b.chapterCount -> book to chapter + 1
            book < 66 -> book + 1 to 1
            else -> null
        }
    }

    suspend fun previousChapter(book: Int, chapter: Int): Pair<Int, Int>? = when {
        chapter > 1 -> book to chapter - 1
        book > 1 -> (book - 1).let { it to (book(it)?.chapterCount ?: 1) }
        else -> null
    }

    suspend fun verse(id: VerseId): Verse? = withContext(io) { verseDao.verse(id.value)?.toModel() }

    suspend fun lexicon(strongs: String): LexiconEntry? = withContext(io) {
        val code = StrongsCode.parse(strongs) ?: strongs.uppercase()
        lexiconDao.entry(code)?.let {
            LexiconEntry(
                it.strongs, it.lemma, it.translit, it.pronunciation, it.definition, it.derivation,
                it.seeAlso.split(',').map(String::trim).filter(String::isNotEmpty),
            )
        }
    }

    suspend fun occurrenceCount(strongs: String, scope: SearchScope = SearchScope.ALL): Int = withContext(io) { lexiconDao.occurrenceCount(canonical(strongs), scope.minBook, scope.maxBook) }

    /** One page of verses that contain [strongs], in Bible order; tagged phrases are returned as highlights. */
    suspend fun occurrences(strongs: String, limit: Int, offset: Int, scope: SearchScope = SearchScope.ALL): List<Occurrence> = withContext(io) {
        val code = canonical(strongs)
        lexiconDao.occurrences(code, limit, offset, scope.minBook, scope.maxBook).map { v ->
            val tokens = TokenParser.parse(v.tokens)
            Occurrence(VerseId(v.id), v.text, TokenParser.rangesOf(tokens, code))
        }
    }

    /** Cross-references of [verse] ranked by votes (highest first), each with a verse text preview. */
    suspend fun crossRefs(verse: VerseId): List<CrossRef> = withContext(io) {
        crossRefDao.forVerse(verse.value).map { CrossRef(VerseId(it.fromVerse), VerseId(it.toStart), VerseId(it.toEnd), it.votes) }
    }

    suspend fun crossRefPreviews(verse: VerseId, limit: Int = 40): List<CrossRefPreview> = withContext(io) {
        crossRefs(verse).take(limit).map { CrossRefPreview(it.votes, snippet(it.toStart, it.toEnd)) }
    }

    /** Text and label for a verse range (capped to 8 verses of text). */
    suspend fun snippet(start: VerseId, end: VerseId = start): VerseSnippet = withContext(io) {
        val capped = if (end.value - start.value > 7 && end.chapter == start.chapter) VerseId(start.value + 7) else end
        val verses = verseDao.range(start.value, capped.value)
        val name = book(start.book)?.name ?: "?"
        VerseSnippet(start, end, label(name, start, end), verses.joinToString(" ") { it.text })
    }

    /** Verse texts of a range as (verse id, text), at most [limit]; the flag is true when more verses follow. */
    suspend fun verseRange(start: VerseId, end: VerseId = start, limit: Int = 30): Pair<List<Pair<Int, String>>, Boolean> =
        withContext(io) {
            val rows = verseDao.rangeLimited(start.value, end.value, limit + 1)
            rows.take(limit).map { it.id to it.text } to (rows.size > limit)
        }

    /**
     * Lookups for the Markdown exporter. [ExportContext.verses] blocks (runBlocking), so only call the
     * exporter from a background thread (the sync worker / export coroutine on Dispatchers.IO).
     */
    suspend fun exportContext(): ExportContext {
        val names = books().associate { it.id to it.name }
        return object : ExportContext {
            override fun bookName(book: Int) = names[book] ?: "Book $book"
            override fun verses(start: Int, end: Int, limit: Int): List<Pair<Int, String>> = runBlocking {
                verseDao.rangeLimited(start, end, limit).map { it.id to it.text }
            }
        }
    }

    suspend fun label(start: VerseId, end: VerseId = start): String =
        label(book(start.book)?.name ?: "?", start, end)

    private suspend fun label(name: String, start: VerseId, end: VerseId): String = when {
        end == start -> ReferenceFormatter.format(name, start.chapter, start.verse)
        end.book == start.book && end.chapter == start.chapter ->
            ReferenceFormatter.format(name, start.chapter, start.verse, end.verse)
        end.book == start.book -> "$name ${start.chapter}:${start.verse}-${end.chapter}:${end.verse}"
        else -> "$name ${start.chapter}:${start.verse} - ${book(end.book)?.name} ${end.chapter}:${end.verse}"
    }

    /** Text of the selected verses with the reference, ready for copy / share. */
    suspend fun shareText(ids: Collection<VerseId>): String = withContext(io) {
        val sorted = ids.distinct().sortedBy { it.value }
        val verses = sorted.mapNotNull { verseDao.verse(it.value) }
        val names = books().associate { it.id to it.name }
        val ref = ReferenceFormatter.formatSelection(sorted) { names[it] ?: "?" }
        val sb = StringBuilder()
        var prev: VerseEntity? = null
        for (v in verses) {
            if (prev != null) sb.append(if (v.id == prev.id + 1) " " else "\n")
            if (verses.size > 1) sb.append('[').append(v.verse).append("] ")
            sb.append(v.text)
            prev = v
        }
        "$sb\n— $ref (BSB)"
    }

    /**
     * Full-text search (FTS4, porter). [query] is raw user input; [prefixLast] enables search-as-you-type.
     * Matched terms are returned as char ranges of [SearchHit.text].
     */
    suspend fun search(
        query: String,
        scope: SearchScope = SearchScope.ALL,
        limit: Int = 50,
        offset: Int = 0,
        prefixLast: Boolean = true,
    ): List<SearchHit> = withContext(io) {
        val match = FtsQuery.advanced(query, prefixLast) ?: return@withContext emptyList()
        verseDao.search(match, scope.minBook, scope.maxBook, limit, offset).map {
            SearchHit(VerseId(it.id), it.text, FtsQuery.matchRanges(it.text, it.offsets))
        }
    }

    suspend fun meta(key: String): String? = withContext(io) { metaDao.value(key) }

    private fun canonical(strongs: String) = StrongsCode.parse(strongs) ?: strongs.uppercase()

    private fun BookEntity.toModel() = Book(
        id, osis, name, abbrev, if (testament == "OT") Testament.OT else Testament.NT, chapterCount,
        aliases.split(',').map(String::trim).filter(String::isNotEmpty),
    )

    private fun VerseEntity.toModel() = Verse(VerseId(id), text, TokenParser.parse(tokens), para)
}
