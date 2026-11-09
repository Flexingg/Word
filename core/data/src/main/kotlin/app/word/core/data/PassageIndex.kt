package app.word.core.data

import app.word.core.model.NoteKind
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import javax.inject.Inject
import javax.inject.Singleton

/** A note as listed for a chapter or book. [anchored] means the passage is the note's own; otherwise it is mentioned in the text. */
data class PassageNote(
    val id: String,
    val kind: NoteKind,
    val title: String,
    val snippet: String,
    val updated: Long,
    val anchored: Boolean,
    /** The note's own passage (start and end verse ids), or null for a note that only mentions the passage. */
    val anchorStart: Int?,
    val anchorEnd: Int?,
)

/** The notes that reach one chapter of a book. */
data class ChapterNotes(val chapter: Int, val notes: List<PassageNote>)

/**
 * Which notes reach which chapters. A note reaches a chapter when its own passage covers it (a verse note on John 3:16,
 * a chapter note on Genesis 1-9 reaches nine chapters) or when its text mentions it ("see Psalm 23-25", `[[John 3#16]]`).
 * Built from all notes at once and cheap to ask, so the Reader can show a book's notes as you read it.
 */
class PassageIndex private constructor(private val byChapter: Map<Int, List<PassageNote>>) {

    /** Notes reaching [chapter] of [book], the ones attached to the passage first, then most recently edited. */
    fun notesIn(book: Int, chapter: Int): List<PassageNote> = byChapter[key(book, chapter)].orEmpty()

    /** The notes of [book] grouped by chapter, in chapter order. */
    fun notesIn(book: Int): List<ChapterNotes> =
        byChapter.entries.filter { it.key / 1000 == book }.sortedBy { it.key }.map { ChapterNotes(it.key % 1000, it.value) }

    /** Chapters of [book] that have at least one note, for marking them in the chapter picker. */
    fun chaptersWithNotes(book: Int): Set<Int> = byChapter.keys.filter { it / 1000 == book }.map { it % 1000 }.toSet()

    /** How many different notes reach [book]. */
    fun countIn(book: Int): Int = notesIn(book).flatMap { c -> c.notes.map { it.id } }.toSet().size

    /** How many notes reach [chapter]. */
    fun countIn(book: Int, chapter: Int): Int = byChapter[key(book, chapter)]?.size ?: 0

    companion object {
        val EMPTY = PassageIndex(emptyMap())

        /** Longest run of chapters one reference may cover (Psalms has 150), so a typo cannot flood the index. */
        private const val MAX_CHAPTERS = 150
        private val WIKILINK = Regex("""\[\[(.*?)]]""")

        private fun key(book: Int, chapter: Int) = book * 1000 + chapter

        fun build(notes: List<Note>, parser: ReferenceParser): PassageIndex {
            val acc = HashMap<Int, MutableMap<String, PassageNote>>()
            for (note in notes) {
                val own = ownChapters(note)
                val mentioned = mentionedChapters(note, parser)
                if (own.isEmpty() && mentioned.isEmpty()) continue
                val base = PassageNote(note.id, note.kind, note.title, snippet(note), note.updated, false, null, null)
                for (k in mentioned) acc.getOrPut(k) { HashMap() }[note.id] = base
                // Its own passage wins over a mention of the same chapter.
                for (k in own) acc.getOrPut(k) { HashMap() }[note.id] = base.copy(anchored = true, anchorStart = note.anchorStart, anchorEnd = note.anchorEnd)
            }
            val sorted = acc.mapValues { (_, m) ->
                m.values.sortedWith(compareByDescending<PassageNote> { it.anchored }.thenByDescending { it.updated }.thenBy { it.id })
            }
            return PassageIndex(sorted)
        }

        /** Chapters covered by the note's own passage. */
        private fun ownChapters(note: Note): Set<Int> {
            val s = note.anchorStart ?: return emptySet()
            if (note.kind.isDated) return emptySet()
            val start = VerseId(s)
            val end = VerseId(note.anchorEnd ?: s)
            return chaptersBetween(start, end)
        }

        private fun chaptersBetween(start: VerseId, end: VerseId): Set<Int> {
            if (start.book <= 0 || start.chapter <= 0) return emptySet()
            if (end.value < start.value) return setOf(key(start.book, start.chapter))
            // A range that crosses into another book (John 21:25 - Acts 1:3): its two ends.
            if (end.book != start.book) return setOf(key(start.book, start.chapter), key(end.book, end.chapter.coerceAtLeast(1)))
            val last = minOf(end.chapter, start.chapter + MAX_CHAPTERS - 1)
            return (start.chapter..last).map { key(start.book, it) }.toSet()
        }

        /** Chapters the title and text refer to, by plain reference or `[[wikilink]]`. */
        private fun mentionedChapters(note: Note, parser: ReferenceParser): Set<Int> {
            val out = HashSet<Int>()
            fun add(book: Int, first: Int, last: Int) {
                for (c in first..minOf(last, first + MAX_CHAPTERS - 1)) out += key(book, c)
            }
            for (text in listOf(note.title, note.body)) {
                if (text.isBlank()) continue
                for ((_, ref) in parser.findReferences(text)) add(ref.book, ref.chapter, ref.lastChapter)
                for (m in WIKILINK.findAll(text)) {
                    val target = m.groupValues[1].substringBefore('|').trim()
                    val ref = parser.parseWikilink(target) ?: continue
                    add(ref.book, ref.chapter, ref.lastChapter)
                }
            }
            return out
        }

        /** The first line worth showing: markdown markers and the leading quote of exported notes are dropped. */
        fun snippet(note: Note, max: Int = 120): String {
            for (raw in note.body.lineSequence()) {
                val line = raw.trim().trimStart('#', '>', '-', '*', '+', ' ').trim()
                if (line.isNotEmpty()) return if (line.length <= max) line else line.take(max - 1).trimEnd() + "…"
            }
            return ""
        }
    }
}

/** The [PassageIndex] of the user's notes, kept current as notes change. */
@Singleton
class NotePassageIndex @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
) {
    val index: Flow<PassageIndex> = combine(
        users.observeNotes(),
        flow { emit(bible.referenceParser()) },
    ) { notes, parser -> PassageIndex.build(notes, parser) }
        .conflate()
        .flowOn(Dispatchers.Default)
}
