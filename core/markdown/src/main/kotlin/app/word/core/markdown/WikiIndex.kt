package app.word.core.markdown

import app.word.core.markdown.WikiSyntax.key
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser

/** A note as the wiki sees it. [tags] are the stored tags (the `note_tags` rows); inline `#tags` are found in [body]. */
data class WikiNote(val id: String, val title: String, val body: String, val tags: List<String>, val updated: Long)

/**
 * Everything the wiki knows about a set of notes, computed in memory from their bodies (nothing is stored):
 * outgoing links, backlinks, topics (link targets that match no note), tags and verse links.
 *
 * A note link resolves by title, case-insensitively and ignoring any `#heading` or `|alias`; when two notes share a
 * title the most recently updated wins. Notes without a title can be linked to by nobody and never become topics.
 */
class WikiIndex private constructor(
    notes: List<WikiNote>,
    private val byId: Map<String, WikiNote>,
    private val titleToId: Map<String, String>,
    private val outgoing: Map<String, List<Outgoing>>,
    private val backlinks: Map<String, List<Mention>>,
    val topics: List<Topic>,
    val tags: List<TagInfo>,
    private val tagsByNote: Map<String, List<String>>,
    private val verseNotes: Map<Int, List<String>>,
    private val verseRefsByNote: Map<String, List<BibleRef>>,
    private val parser: ReferenceParser?,
) {
    /** Where a link points. */
    sealed interface Target {
        data class Note(val id: String) : Target
        data class Topic(val key: String) : Target
        data class Verse(val ref: BibleRef) : Target
        data class Book(val ref: WikiSyntax.BookWikiRef) : Target
    }

    data class Outgoing(val link: WikiSyntax.Link, val target: Target)

    /** A link to a note or topic, found in [noteId] at raw offsets [start, end), with its context [snippet]. */
    data class Mention(val noteId: String, val start: Int, val end: Int, val snippet: String)

    /** A link target that matches no note. [name] keeps the first spelling seen. */
    data class Topic(val key: String, val name: String, val mentions: List<Mention>) {
        val noteCount get() = mentions.map { it.noteId }.distinct().size
    }

    /** A tag with the notes carrying it exactly (nested children are folded in by [notesWithTag]). */
    data class TagInfo(val key: String, val name: String, val noteIds: List<String>) {
        val count get() = noteIds.size
    }

    enum class SuggestionKind { NOTE, TOPIC }
    data class Suggestion(val kind: SuggestionKind, val text: String)

    /** All notes, most recently updated first. */
    val notes: List<WikiNote> = notes.sortedWith(compareByDescending<WikiNote> { it.updated }.thenBy { it.id })

    fun note(id: String): WikiNote? = byId[id]

    /** The note a link to [page] opens, or null when it is a topic. */
    fun resolve(page: String): WikiNote? = titleToId[key(page)]?.let { byId[it] }

    fun outgoing(noteId: String): List<Outgoing> = outgoing[noteId].orEmpty()

    /** Notes linking to [noteId] (each link is one mention), most recently updated source first. */
    fun backlinks(noteId: String): List<Mention> = backlinks[noteId].orEmpty()

    fun topic(nameOrKey: String): Topic? = topics.firstOrNull { it.key == key(nameOrKey) }

    /** Stored and inline tags of a note, deduplicated case-insensitively. */
    fun tagsOf(noteId: String): List<String> = tagsByNote[noteId].orEmpty()

    /** Notes carrying [tag] or a tag nested below it (`theme` also finds `theme/grace`), most recently updated first. */
    fun notesWithTag(tag: String): List<WikiNote> {
        val k = key(tag).trimStart('#')
        val ids = tags.filter { it.key == k || it.key.startsWith("$k/") }.flatMap { it.noteIds }.toSet()
        return notes.filter { it.id in ids }
    }

    /** Notes that link to the verse or chapter at [ref]'s start. */
    fun notesForVerse(ref: BibleRef): List<WikiNote> =
        verseNotes[WikiSyntax.verseKey(ref)].orEmpty().mapNotNull { byId[it] }

    /** Notes linking to any verse of [book]. */
    fun notesForBook(book: Int): List<WikiNote> =
        verseRefsByNote.filterValues { refs -> refs.any { it.book == book } }.keys.mapNotNull { byId[it] }
            .sortedByDescending { it.updated }

    /** The distinct books note [noteId] links verses in. */
    fun booksOf(noteId: String): List<Int> = verseRefsByNote[noteId].orEmpty().map { it.book }.distinct()

    /** Notes with at least one link to a note or topic, most recently updated first. */
    fun recentlyLinked(limit: Int = 20): List<WikiNote> =
        notes.filter { n -> outgoing(n.id).any { it.target is Target.Note || it.target is Target.Topic } || backlinks(n.id).isNotEmpty() }.take(limit)

    /** Notes containing `[[book:<bookId>/...]]` links. */
    fun notesLinkingToBook(bookId: String): List<WikiNote> =
        notes.filter { n -> outgoing(n.id).any { (it.target as? Target.Book)?.ref?.bookId == bookId } }

    /** Note titles and topics matching [query] for `[[` autocomplete: prefix matches first, then substrings. */
    fun suggest(query: String, limit: Int = 8): List<Suggestion> {
        val q = key(query)
        val all = notes.filter { it.title.isNotBlank() }.map { Suggestion(SuggestionKind.NOTE, it.title.trim()) } +
            topics.map { Suggestion(SuggestionKind.TOPIC, it.name) }
        if (q.isEmpty()) return all.take(limit)
        return all.filter { key(it.text).contains(q) }
            .sortedBy { if (key(it.text).startsWith(q)) 0 else 1 }
            .take(limit)
    }

    /** Tag names matching [query] for `#` autocomplete, most used first. */
    fun suggestTags(query: String, limit: Int = 8): List<String> {
        val q = key(query).trimStart('#')
        return tags.filter { q.isEmpty() || it.key.contains(q) }
            .sortedWith(compareBy<TagInfo> { if (it.key.startsWith(q)) 0 else 1 }.thenByDescending { it.count })
            .take(limit).map { it.name }
    }

    /** Notes that mention [noteId]'s title as plain text without linking to it, with the first occurrence. */
    fun unlinkedMentions(noteId: String): List<Pair<WikiNote, WikiSyntax.PlainMention>> {
        val title = byId[noteId]?.title?.trim().orEmpty()
        if (title.length < 3) return emptyList()
        val linking = backlinks(noteId).map { it.noteId }.toSet()
        return notes.filter { it.id != noteId && it.id !in linking }.mapNotNull { n ->
            WikiSyntax.findPlainMention(n.body, title, parser)?.let { n to it }
        }
    }

    /** Notes (other than [exceptId]) with a note link to [title], for the "Update N links" rename offer. */
    fun notesLinkingTo(title: String, exceptId: String? = null): List<WikiNote> {
        val k = key(title)
        if (k.isEmpty()) return emptyList()
        return notes.filter { n ->
            n.id != exceptId && WikiSyntax.links(n.body, parser).any { !it.isVerse && !it.isBook && key(it.page) == k }
        }
    }

    companion object {
        val EMPTY = build(emptyList(), null)

        fun build(source: List<WikiNote>, parser: ReferenceParser?): WikiIndex {
            val byId = source.associateBy { it.id }
            // The most recently updated note owns a title that several notes share.
            val titleToId = HashMap<String, String>()
            for (n in source.sortedWith(compareBy<WikiNote> { it.updated }.thenByDescending { it.id })) {
                val k = key(n.title)
                if (k.isNotEmpty()) titleToId[k] = n.id
            }
            val outgoing = HashMap<String, List<Outgoing>>()
            val backlinks = HashMap<String, MutableList<Mention>>()
            val topicMentions = LinkedHashMap<String, MutableList<Mention>>()
            val topicNames = HashMap<String, String>()
            val tagNotes = LinkedHashMap<String, MutableList<String>>()
            val tagNames = HashMap<String, String>()
            val tagsByNote = HashMap<String, List<String>>()
            val verseNotes = HashMap<Int, MutableList<String>>()
            val verseRefs = HashMap<String, List<BibleRef>>()

            val ordered = source.sortedWith(compareByDescending<WikiNote> { it.updated }.thenBy { it.id })
            for (n in ordered) {
                val scan = WikiSyntax.scan(n.body, parser)
                val out = ArrayList<Outgoing>()
                val refs = ArrayList<BibleRef>()
                for (l in scan.links) {
                    val bookRef = l.bookRef
                    if (bookRef != null) {
                        out += Outgoing(l, Target.Book(bookRef))
                        continue
                    }
                    val ref = l.ref
                    if (ref != null) {
                        out += Outgoing(l, Target.Verse(ref))
                        refs += ref
                        val list = verseNotes.getOrPut(WikiSyntax.verseKey(ref)) { ArrayList() }
                        if (n.id !in list) list += n.id
                        continue
                    }
                    val targetId = titleToId[key(l.page)]
                    if (targetId == n.id) continue // a note linking to itself says nothing
                    val mention = Mention(n.id, l.start, l.end, WikiSyntax.snippet(n.body, l.start, l.end))
                    if (targetId != null) {
                        out += Outgoing(l, Target.Note(targetId))
                        backlinks.getOrPut(targetId) { ArrayList() } += mention
                    } else {
                        val k = key(l.page)
                        out += Outgoing(l, Target.Topic(k))
                        topicNames.putIfAbsent(k, l.page.trim())
                        topicMentions.getOrPut(k) { ArrayList() } += mention
                    }
                }
                outgoing[n.id] = out
                verseRefs[n.id] = refs
                val names = WikiSyntax.distinctNames(n.tags.map { it.trim().trimStart('#') }.filter { it.isNotEmpty() } + scan.tags.map { it.name })
                tagsByNote[n.id] = names
                for (name in names) {
                    val k = key(name)
                    tagNames.putIfAbsent(k, name)
                    tagNotes.getOrPut(k) { ArrayList() } += n.id
                }
            }
            val topics = topicMentions.map { (k, m) -> Topic(k, topicNames.getValue(k), m) }
                .sortedWith(compareByDescending<Topic> { it.noteCount }.thenBy { it.key })
            val tags = tagNotes.map { (k, ids) -> TagInfo(k, tagNames.getValue(k), ids) }
                .sortedWith(compareByDescending<TagInfo> { it.count }.thenBy { it.key })
            return WikiIndex(source, byId, titleToId, outgoing, backlinks, topics, tags, tagsByNote, verseNotes, verseRefs, parser)
        }
    }
}
