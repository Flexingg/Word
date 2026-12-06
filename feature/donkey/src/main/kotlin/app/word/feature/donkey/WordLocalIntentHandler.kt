package app.word.feature.donkey

import app.word.core.data.BibleRepository
import app.word.core.data.LexiconSearchIndex
import app.word.core.data.UserRepository
import app.word.core.model.ReferenceFormatter
import app.word.core.model.StrongsCode
import app.word.core.model.VerseId
import com.cor925.donkey.core.DonkeyCard
import com.cor925.donkey.core.DonkeyContextPacket
import com.cor925.donkey.core.DonkeyProposedAction
import com.cor925.donkey.core.LocalIntentHandler
import com.cor925.donkey.core.LocalOutcome
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tier 1 for Word: instant offline Bible reference parsing, Strong's lookups, cross-reference queries,
 * quick actions (memorize / pray), and grounded local RAG context retrieval for Tier 2/3.
 */
@Singleton
class WordLocalIntentHandler @Inject constructor(
    private val bible: BibleRepository,
    private val lexiconSearch: LexiconSearchIndex,
    private val userRepo: UserRepository,
) : LocalIntentHandler {

    override suspend fun handle(
        query: String,
        activeScopes: Set<String>,
        contextHint: String?,
    ): LocalOutcome {
        val trimmed = query.trim()
        val lower = trimmed.lowercase()
        val parser = bible.referenceParser()
        val books = bible.books().associateBy { it.id }

        // 1. Direct Strong's lookup (e.g. "G26", "H2617")
        val strongs = StrongsCode.parse(trimmed)
        if (strongs != null) {
            val entry = bible.lexicon(strongs)
            if (entry != null) {
                val count = bible.occurrenceCount(strongs)
                val card = DonkeyCard(
                    kind = "lexicon",
                    title = "${entry.strongs} · ${entry.lemma}",
                    subtitle = "${entry.translit} · $count occurrences in BSB",
                    body = entry.definition,
                    deepLink = "word://lexicon/${entry.strongs}",
                    badge = "Lexicon",
                )
                return LocalOutcome.Resolved(
                    answer = "${entry.strongs} (${entry.lemma}, ${entry.translit}): ${entry.definition}",
                    cards = listOf(card),
                    context = DonkeyContextPacket(
                        summary = "Strong's ${entry.strongs}",
                        blocks = listOf("Strong's ${entry.strongs} (${entry.lemma}): ${entry.definition}"),
                        scopesUsed = setOf(WordDonkeyScopes.BIBLE),
                    ),
                )
            }
        }

        // 2. Quick command: "memorize <ref>"
        if (lower.startsWith("memorize ")) {
            val refText = trimmed.removeRange(0, "memorize ".length).trim()
            val ref = parser.parse(refText)
            if (ref != null) {
                val start = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val end = VerseId.of(ref.book, ref.chapter, ref.verseEnd ?: ref.verseStart ?: 1)
                val snippet = bible.snippet(start, end)
                val action = DonkeyProposedAction(
                    id = "local_memorize_${start.value}",
                    label = "Add ${snippet.label} to Memory",
                    description = snippet.text.take(80),
                    toolName = "word_add_memory_verse",
                    args = buildJsonObject {
                        put("start_verse_id", JsonPrimitive(start.value))
                        put("end_verse_id", JsonPrimitive(end.value))
                    },
                )
                return LocalOutcome.Resolved(
                    answer = "Ready to add ${snippet.label} to your memory deck:",
                    cards = listOf(
                        DonkeyCard(
                            kind = "passage",
                            title = snippet.label,
                            subtitle = "BSB",
                            body = snippet.text,
                            deepLink = "word://reader/${start.book}/${start.chapter}?verse=${start.verse}",
                            badge = "Memory",
                        ),
                    ),
                    actions = listOf(action),
                )
            }
        }

        // 3. Quick command: "pray for <topic>" / "add prayer <topic>"
        val prayPrefix = listOf("pray for ", "add prayer for ", "add prayer ").firstOrNull { lower.startsWith(it) }
        if (prayPrefix != null && WordDonkeyScopes.PRAYER in activeScopes) {
            val subject = trimmed.substring(prayPrefix.length).trim()
            if (subject.isNotEmpty()) {
                val action = DonkeyProposedAction(
                    id = "local_prayer_${subject.hashCode()}",
                    label = "Add prayer: ${subject.take(28)}",
                    description = subject,
                    toolName = "word_add_prayer",
                    args = buildJsonObject {
                        put("title", JsonPrimitive(subject))
                        put("details", JsonPrimitive(""))
                    },
                )
                return LocalOutcome.Resolved(
                    answer = "Tap below to save this to your Prayer list.",
                    actions = listOf(action),
                )
            }
        }

        // 4. Cross-references command: "cross refs <ref>"
        val xrefPrefix = listOf("cross refs for ", "cross refs ", "cross references for ", "cross references ", "xref ")
            .firstOrNull { lower.startsWith(it) }
        if (xrefPrefix != null) {
            val ref = parser.parse(trimmed.substring(xrefPrefix.length).trim())
            if (ref != null) {
                val verse = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val previews = bible.crossRefPreviews(verse, limit = 5)
                val srcLabel = bible.label(verse)
                val cards = previews.map { p ->
                    DonkeyCard(
                        kind = "cross_ref",
                        title = p.target.label,
                        subtitle = "${p.votes} votes · BSB",
                        body = p.target.text,
                        deepLink = "word://reader/${p.target.start.book}/${p.target.start.chapter}?verse=${p.target.start.verse}",
                        badge = "Cross-ref",
                    )
                }
                return LocalOutcome.Resolved(
                    answer = if (cards.isEmpty()) "No cross-references found for $srcLabel." else "Top cross-references for $srcLabel:",
                    cards = cards,
                )
            }
        }

        // 5. Exact Bible reference lookup (e.g. "John 3:16" or "Rom 8:1-4")
        val directRef = parser.parse(trimmed)
        if (directRef != null) {
            val start = VerseId.of(directRef.book, directRef.chapter, directRef.verseStart ?: 1)
            val end = VerseId.of(directRef.book, directRef.chapter, directRef.verseEnd ?: directRef.verseStart ?: 1)
            val snippet = bible.snippet(start, end)
            val xrefs = bible.crossRefPreviews(start, limit = 3)
            val cards = buildList {
                add(
                    DonkeyCard(
                        kind = "passage",
                        title = snippet.label,
                        subtitle = "Berean Standard Bible",
                        body = snippet.text,
                        deepLink = "word://reader/${start.book}/${start.chapter}?verse=${start.verse}",
                        badge = "BSB",
                    ),
                )
                xrefs.forEach { xr ->
                    add(
                        DonkeyCard(
                            kind = "cross_ref",
                            title = xr.target.label,
                            subtitle = "Cross-reference",
                            body = xr.target.text,
                            deepLink = "word://reader/${xr.target.start.book}/${xr.target.start.chapter}?verse=${xr.target.start.verse}",
                            badge = "Ref",
                        ),
                    )
                }
            }
            return LocalOutcome.Resolved(
                answer = "${snippet.label} (BSB): \"${snippet.text}\"",
                cards = cards,
                context = DonkeyContextPacket(
                    summary = "${snippet.label} (BSB)",
                    blocks = listOf("${snippet.label} (BSB): ${snippet.text}"),
                    scopesUsed = setOf(WordDonkeyScopes.BIBLE),
                ),
            )
        }

        // 6. Open-ended question -> build grounded local RAG context for Tier 2 / Tier 3
        val blocks = mutableListOf<String>()
        val summaryParts = mutableListOf<String>()
        val scopesUsed = linkedSetOf<String>()
        val previewCards = mutableListOf<DonkeyCard>()

        // Include explicit passage context hint (e.g. from Reader ⋮ -> Ask Balaam's Donkey)
        if (!contextHint.isNullOrBlank() && WordDonkeyScopes.BIBLE in activeScopes) {
            blocks += "Selected passage context:\n$contextHint"
            summaryParts += "selected passage"
            scopesUsed += WordDonkeyScopes.BIBLE
        }

        if (WordDonkeyScopes.BIBLE in activeScopes) {
            val searchTerms = extractSearchTerms(trimmed)
            val hits = if (searchTerms.isNotBlank()) bible.search(searchTerms, limit = 4, prefixLast = false) else emptyList()
            if (hits.isNotEmpty()) {
                scopesUsed += WordDonkeyScopes.BIBLE
                summaryParts += "${hits.size} BSB verse${if (hits.size == 1) "" else "s"}"
                val formatted = hits.joinToString("\n") { hit ->
                    val name = books[hit.verseId.book]?.name ?: "Book ${hit.verseId.book}"
                    val label = ReferenceFormatter.format(name, hit.verseId.chapter, hit.verseId.verse)
                    previewCards += DonkeyCard(
                        kind = "passage",
                        title = label,
                        subtitle = "BSB",
                        body = hit.text,
                        deepLink = "word://reader/${hit.verseId.book}/${hit.verseId.chapter}?verse=${hit.verseId.verse}",
                        badge = "Match",
                    )
                    "$label: ${hit.text}"
                }
                blocks += "Relevant BSB verses:\n$formatted"
            }

            val lexHits = lexiconSearch.search(trimmed, limit = 2)
            if (lexHits.isNotEmpty()) {
                val entries = lexHits.mapNotNull { bible.lexicon(it.strongs) }
                if (entries.isNotEmpty()) {
                    scopesUsed += WordDonkeyScopes.BIBLE
                    summaryParts += "${entries.size} Strong's entr${if (entries.size == 1) "y" else "ies"}"
                    blocks += "Lexicon entries:\n" + entries.joinToString("\n") {
                        "${it.strongs} (${it.lemma}, ${it.translit}): ${it.definition}"
                    }
                }
            }
        }

        if (WordDonkeyScopes.NOTES in activeScopes) {
            val notes = runCatching { userRepo.observeNotes(query = trimmed).first().take(2) }.getOrDefault(emptyList())
            if (notes.isNotEmpty()) {
                scopesUsed += WordDonkeyScopes.NOTES
                summaryParts += "${notes.size} personal note${if (notes.size == 1) "" else "s"}"
                blocks += "Matching personal notes:\n" + notes.joinToString("\n\n") { note ->
                    previewCards += DonkeyCard(
                        kind = "note",
                        title = note.title.ifBlank { "Untitled note" },
                        body = note.body.take(180),
                        deepLink = "word://note/${note.id}",
                        badge = "Note",
                    )
                    "Title: ${note.title}\n${note.body.take(400)}"
                }
            }
        }

        val summary = if (summaryParts.isEmpty()) "Your question only" else summaryParts.joinToString(" + ")
        return LocalOutcome.NeedsLlm(
            context = DonkeyContextPacket(
                summary = summary,
                blocks = blocks,
                scopesUsed = scopesUsed,
            ),
            localCards = previewCards.take(4),
        )
    }

    private fun extractSearchTerms(raw: String): String {
        val stopWords = setOf(
            "a", "an", "the", "of", "on", "in", "to", "for", "with", "about", "by", "from", "is", "are", "was",
            "were", "what", "which", "who", "where", "when", "why", "how", "does", "do", "did", "say", "says",
            "bible", "scripture", "verse", "verses", "passage", "passages", "find", "show", "me", "give", "tell",
            "explain", "meaning", "mean",
        )
        val tokens = raw.lowercase()
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in stopWords }
            .take(4)
        return tokens.joinToString(" ")
    }
}
