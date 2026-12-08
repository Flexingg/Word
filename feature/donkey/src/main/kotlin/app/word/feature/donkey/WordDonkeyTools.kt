package app.word.feature.donkey

import app.word.core.data.BibleRepository
import app.word.core.data.HabitRepository
import app.word.core.data.MemoryRepository
import app.word.core.data.Note
import app.word.core.data.PlanRepository
import app.word.core.data.PrayerRepository
import app.word.core.data.UserRepository
import app.word.core.model.NoteKind
import app.word.core.model.ReferenceFormatter
import app.word.core.model.VerseId
import app.word.core.modules.ModuleRepository
import com.cor925.donkey.bridge.ConnectedPeer
import com.cor925.donkey.bridge.DonkeyBridgeClient
import com.cor925.donkey.core.DonkeyToolExecutor
import com.cor925.donkey.core.DonkeyToolSpec
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes Word's local tools (read + confirm-before-write) AND proxies read-only tools discovered
 * from sibling Cor925 apps (Salt, Coins, Gauntlet) over [DonkeyBridgeClient].
 */
@Singleton
class WordDonkeyTools @Inject constructor(
    private val bible: BibleRepository,
    private val userRepo: UserRepository,
    private val prayerRepo: PrayerRepository,
    private val memoryRepo: MemoryRepository,
    private val habitRepo: HabitRepository,
    private val planRepo: PlanRepository,
    private val moduleRepo: ModuleRepository,
    private val bridgeClient: DonkeyBridgeClient,
) : DonkeyToolExecutor {

    @Volatile
    private var lastPeers: List<ConnectedPeer> = emptyList()

    override suspend fun availableTools(activeScopes: Set<String>): List<DonkeyToolSpec> {
        val local = buildList {
            if (WordDonkeyScopes.BIBLE in activeScopes) {
                add(
                    DonkeyToolSpec(
                        name = "word_get_passage",
                        description = "Read a Bible passage in the BSB by reference (e.g. 'John 3:16' or 'Rom 8:1-4').",
                        schema = objSchema("reference" to "Bible reference string"),
                        keywords = listOf("passage", "verse", "read", "chapter", "quote", "text"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_search_bible",
                        description = "Search the BSB Bible text for keywords or phrases.",
                        schema = objSchema("query" to "Search phrase"),
                        keywords = listOf("search", "find", "verses", "about", "mention", "where"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_get_strongs",
                        description = "Look up a Strong's Hebrew or Greek lexicon entry (e.g. G26, H2617).",
                        schema = objSchema("code" to "Strong's code"),
                        keywords = listOf("strongs", "greek", "hebrew", "lexicon", "original", "meaning", "word"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_get_cross_refs",
                        description = "Get top cross-references for a Bible verse (e.g. 'John 3:16').",
                        schema = objSchema("reference" to "Verse reference"),
                        keywords = listOf("cross", "reference", "parallel", "related", "xref"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_book_stats",
                        description = "Get chapter and verse counts for a Bible book, or pass 'longest' / 'shortest' for top books.",
                        schema = objSchema("query" to "Book name (e.g. 'Romans'), 'longest', or 'shortest'"),
                        keywords = listOf("longest", "shortest", "chapters", "count", "how many", "book", "stats"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_commentary",
                        description = "Read installed Library commentaries for a Bible verse (e.g. 'John 3:16').",
                        schema = objSchema("reference" to "Verse reference"),
                        keywords = listOf("commentary", "commentaries", "explain", "scholar", "meaning", "library"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_compare_translations",
                        description = "Compare BSB and any installed Library Bible translations for a verse.",
                        schema = objSchema("reference" to "Verse reference"),
                        keywords = listOf("compare", "translation", "translations", "kjv", "version", "rendering"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_memory_due",
                        description = "List memory verses currently due for spaced-repetition review.",
                        schema = objSchema(),
                        keywords = listOf("memory", "memorize", "due", "review", "deck", "cards"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_add_memory_verse",
                        description = "Add a verse range to the user's Memory Deck.",
                        schema = objSchema(
                            "start_verse_id" to "Integer VerseId start",
                            "end_verse_id" to "Integer VerseId end (optional)",
                        ),
                        requiresConfirmation = true,
                        keywords = listOf("memorize", "memory", "add", "card"),
                    ),
                )
            }
            if (WordDonkeyScopes.PROGRESS in activeScopes) {
                add(
                    DonkeyToolSpec(
                        name = "word_get_reading_progress",
                        description = "Get the user's Bible reading streak and overall Bible coverage stats.",
                        schema = objSchema(),
                        keywords = listOf("streak", "progress", "habit", "reading", "coverage", "correlate"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_reading_plan_today",
                        description = "Get today's reading plan assignments and completion status.",
                        schema = objSchema(),
                        keywords = listOf("plan", "today", "behind", "schedule", "reading"),
                    ),
                )
            }
            if (WordDonkeyScopes.NOTES in activeScopes) {
                add(
                    DonkeyToolSpec(
                        name = "word_search_notes",
                        description = "Search the user's personal Bible study notes.",
                        schema = objSchema("query" to "Search text"),
                        keywords = listOf("note", "notes", "journal", "wrote", "wiki", "study"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_save_note",
                        description = "Save a new free study note in Word.",
                        schema = objSchema("title" to "Note title", "body" to "Markdown body"),
                        requiresConfirmation = true,
                        keywords = listOf("save", "note", "write", "draft", "journal"),
                    ),
                )
            }
            if (WordDonkeyScopes.PRAYER in activeScopes) {
                add(
                    DonkeyToolSpec(
                        name = "word_prayer_list",
                        description = "List the user's active or answered prayers (pass 'praying' or 'answered').",
                        schema = objSchema("status" to "'praying' or 'answered'"),
                        keywords = listOf("prayer", "prayers", "praying", "answered", "list"),
                    ),
                )
                add(
                    DonkeyToolSpec(
                        name = "word_add_prayer",
                        description = "Add a new prayer request to the user's Prayer list.",
                        schema = objSchema("title" to "Short prayer title", "details" to "Optional details"),
                        requiresConfirmation = true,
                        keywords = listOf("pray", "prayer", "add", "request"),
                    ),
                )
            }
        }

        val peers = bridgeClient.discoverPeers(selfAppId = "word")
        lastPeers = peers
        return local + peers.flatMap { it.tools }
    }

    override suspend fun execute(name: String, args: JsonObject): String {
        // Cross-app bridged tool call (format: "<appId>__<toolName>")
        if ("__" in name) {
            val appId = name.substringBefore("__")
            val rawTool = name.substringAfter("__")
            val peer = lastPeers.firstOrNull { it.peer.appId == appId }?.peer
                ?: error("Sibling app '$appId' is not connected.")
            return bridgeClient.callPeerTool(peer, rawTool, args).getOrThrow()
        }

        return when (name) {
            "word_get_passage" -> {
                val refStr = args.str("reference")
                val ref = bible.referenceParser().parse(refStr) ?: error("Could not parse reference: $refStr")
                val start = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val end = VerseId.of(ref.book, ref.chapter, ref.verseEnd ?: ref.verseStart ?: 1)
                val snippet = bible.snippet(start, end)
                "${snippet.label} (BSB): ${snippet.text}"
            }
            "word_search_bible" -> {
                val q = args.str("query")
                val books = bible.books().associateBy { it.id }
                val hits = bible.search(q, limit = 8, prefixLast = false)
                if (hits.isEmpty()) "No verses found for '$q'."
                else hits.joinToString("\n") { h ->
                    val label = ReferenceFormatter.format(books[h.verseId.book]?.name ?: "?", h.verseId.chapter, h.verseId.verse)
                    "$label: ${h.text}"
                }
            }
            "word_get_strongs" -> {
                val code = args.str("code")
                val entry = bible.lexicon(code) ?: error("Strong's entry not found: $code")
                val count = bible.occurrenceCount(code)
                "${entry.strongs} (${entry.lemma}, ${entry.translit}, $count occurrences): ${entry.definition}"
            }
            "word_get_cross_refs" -> {
                val refStr = args.str("reference")
                val ref = bible.referenceParser().parse(refStr) ?: error("Could not parse reference: $refStr")
                val verse = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val xrefs = bible.crossRefPreviews(verse, limit = 6)
                if (xrefs.isEmpty()) "No cross-references found."
                else xrefs.joinToString("\n") { "${it.target.label}: ${it.target.text}" }
            }
            "word_book_stats" -> {
                val q = args.str("query").lowercase()
                val books = bible.books()
                val counts = bible.verseCounts()
                val stats = books.map { b ->
                    val verses = (1..b.chapterCount).sumOf { ch -> counts[b.id * 1000 + ch] ?: 0 }
                    Triple(b.name, b.chapterCount, verses)
                }
                when {
                    q.isBlank() || "longest" in q || "most" in q -> {
                        val byChapters = stats.sortedByDescending { it.second }.take(5)
                        val byVerses = stats.sortedByDescending { it.third }.take(5)
                        "Longest by chapters: " + byChapters.joinToString(", ") { "${it.first} (${it.second} ch, ${it.third} v)" } +
                            "\nLongest by verses: " + byVerses.joinToString(", ") { "${it.first} (${it.third} v, ${it.second} ch)" }
                    }
                    "shortest" in q || "least" in q -> {
                        val byVerses = stats.sortedBy { it.third }.take(5)
                        "Shortest by verses: " + byVerses.joinToString(", ") { "${it.first} (${it.third} v, ${it.second} ch)" }
                    }
                    else -> {
                        val match = stats.firstOrNull { it.first.lowercase() == q || it.first.lowercase().startsWith(q) }
                            ?: error("Book not found: $q")
                        "${match.first}: ${match.second} chapters, ${match.third} verses."
                    }
                }
            }
            "word_commentary" -> {
                val refStr = args.str("reference")
                val ref = bible.referenceParser().parse(refStr) ?: error("Could not parse reference: $refStr")
                val verse = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val hits = moduleRepo.commentaryFor(verse)
                if (hits.isEmpty()) "No installed commentaries have an entry for ${bible.label(verse)}."
                else hits.take(3).joinToString("\n\n") { h ->
                    "${h.module.name}: ${h.entry.text.take(350)}"
                }
            }
            "word_compare_translations" -> {
                val refStr = args.str("reference")
                val ref = bible.referenceParser().parse(refStr) ?: error("Could not parse reference: $refStr")
                val verse = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val bsb = bible.snippet(verse)
                val others = moduleRepo.compare(verse)
                buildString {
                    append("BSB (${bsb.label}): ${bsb.text}")
                    if (others.isEmpty()) {
                        append("\nNo additional Bible translations installed in Library.")
                    } else {
                        others.take(4).forEach { (mod, text) ->
                            append("\n${mod.name}: $text")
                        }
                    }
                }
            }
            "word_memory_due" -> {
                val due = memoryRepo.queue().filter { !it.isCatechism }
                if (due.isEmpty()) "No memory verses are due for review right now."
                else {
                    val refs = due.take(8).map { bible.label(VerseId(it.verseStart), VerseId(it.verseEnd)) }
                    "${due.size} memory verse(s) due: ${refs.joinToString(", ")}"
                }
            }
            "word_get_reading_progress" -> {
                val stats = habitRepo.snapshot()
                buildJsonObject {
                    put("current_streak_days", JsonPrimitive(stats.streak.current))
                    put("longest_streak_days", JsonPrimitive(stats.streak.longest))
                    put("chapters_completed", JsonPrimitive(stats.coverage.whole.any))
                    put("chapters_total", JsonPrimitive(stats.coverage.whole.chapters))
                    put("percent_complete", JsonPrimitive((stats.coverage.whole.fraction * 100f).toInt()))
                }.toString()
            }
            "word_reading_plan_today" -> {
                val readings = planRepo.todayReadings.first()
                if (readings.isEmpty()) "No active reading plan assignments for today."
                else readings.map { r ->
                    val status = if (r.dayComplete) "Done" else "${r.doneChapters.size}/${r.chapters.size} chapters read"
                    val chLabel = r.chapters.map { bible.label(VerseId.of(it.book, it.chapter, 1)).substringBefore(':') }.joinToString(", ")
                    "${r.subscribed.plan.name} (Day ${r.day.day}): $chLabel — $status"
                }.joinToString("\n")
            }
            "word_search_notes" -> {
                val q = args.str("query")
                val notes = userRepo.observeNotes(query = q).first().take(5)
                if (notes.isEmpty()) "No personal notes matched '$q'."
                else notes.joinToString("\n\n") { "${it.title}: ${it.body.take(300)}" }
            }
            "word_prayer_list" -> {
                val status = args.str("status").lowercase()
                val wantAnswered = "answer" in status
                val list = prayerRepo.prayers.first().filter { it.answered == wantAnswered }.take(10)
                if (list.isEmpty()) {
                    if (wantAnswered) "No answered prayers recorded yet." else "Your praying list is currently empty."
                } else {
                    list.joinToString("\n") { p ->
                        val note = if (wantAnswered && p.answerNote.isNotBlank()) " — ${p.answerNote.take(100)}" else ""
                        "- ${p.title}$note"
                    }
                }
            }
            "word_save_note" -> {
                val title = args.str("title").ifBlank { "Study Note" }
                val body = args.str("body")
                val now = System.currentTimeMillis()
                userRepo.saveNote(
                    Note(
                        id = UUID.randomUUID().toString(),
                        kind = NoteKind.FREE,
                        title = title,
                        body = body,
                        anchorStart = null,
                        anchorEnd = null,
                        tags = listOf("donkey"),
                        created = now,
                        updated = now,
                    ),
                )
                "Saved note \"$title\"."
            }
            "word_add_prayer" -> {
                val title = args.str("title").ifBlank { error("Prayer title is required.") }
                val details = args["details"]?.jsonPrimitive?.contentOrNull.orEmpty()
                prayerRepo.savePrayer(
                    id = prayerRepo.newId(),
                    title = title,
                    details = details,
                    personId = null,
                    groupId = null,
                )
                "Added \"$title\" to your Prayer list."
            }
            "word_add_memory_verse" -> {
                val start = args["start_verse_id"]?.jsonPrimitive?.intOrNull ?: error("start_verse_id required")
                val end = args["end_verse_id"]?.jsonPrimitive?.intOrNull ?: start
                memoryRepo.add(start, end)
                val label = bible.label(VerseId(start), VerseId(end))
                "Added $label to your Memory deck."
            }
            else -> error("Unknown tool: $name")
        }
    }

    private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty().trim()

    private fun objSchema(vararg props: Pair<String, String>): JsonObject = buildJsonObject {
        put("type", JsonPrimitive("object"))
        put("properties", buildJsonObject {
            props.forEach { (k, desc) ->
                put(k, buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put("description", JsonPrimitive(desc))
                })
            }
        })
        if (props.isNotEmpty()) {
            put("required", buildJsonArray { props.forEach { add(JsonPrimitive(it.first)) } })
        }
    }
}
