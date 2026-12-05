package app.word.core.modules.usfm

import app.word.core.model.VerseId
import app.word.core.modules.BlockKind
import app.word.core.modules.Canon
import app.word.core.modules.ImportException
import app.word.core.modules.ImportSource
import app.word.core.modules.MarkupBuilder
import app.word.core.modules.MarkupConverter
import app.word.core.modules.Mk
import app.word.core.modules.ModuleImporter
import app.word.core.modules.ModuleMeta
import app.word.core.modules.ModuleSink
import app.word.core.modules.ModuleType
import app.word.core.modules.Progress
import app.word.core.modules.StyledText
import java.util.zip.ZipFile

/**
 * USFM Bibles: one `.usfm` / `.sfm` file (one book, or several), or a zip of them as ebible.org publishes. Books
 * are recognised by their `\id` line; books outside the 66 (front matter, glossary, apocrypha) are skipped.
 * Footnotes and cross references are dropped, section headings too (the text of a verse stays clean).
 */
class UsfmImporter : ModuleImporter {
    override fun accepts(source: ImportSource): Boolean = when (source.extension) {
        "usfm", "sfm" -> true
        "zip" -> runCatching {
            ZipFile(source.file).use { z -> z.entries().asSequence().any { !it.isDirectory && isUsfmName(it.name) } }
        }.getOrDefault(false)
        else -> false
    }

    override fun import(source: ImportSource, sink: ModuleSink, progress: Progress) {
        val books = ArrayList<Pair<String, String>>() // file name to text
        var about = ""
        if (source.extension == "zip") {
            ZipFile(source.file).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.sortedBy { it.name }.toList()
                for (e in entries) {
                    val base = e.name.substringAfterLast('/')
                    when {
                        isUsfmName(e.name) -> books += base to zip.getInputStream(e).use { it.readBytes() }.toString(Charsets.UTF_8)
                        base.equals("copr.htm", true) || base.equals("copyright.htm", true) ->
                            about = htmlToText(zip.getInputStream(e).use { it.readBytes() }.toString(Charsets.UTF_8))
                    }
                }
            }
        } else {
            books += source.displayName to source.file.readText(Charsets.UTF_8)
        }
        if (books.isEmpty()) throw ImportException("No USFM files (.usfm or .sfm) in this zip.")

        val name = books.firstNotNullOfOrNull { (_, text) -> bibleNameOf(text) }
            ?: source.displayName.substringBeforeLast('.').removeSuffix("_usfm")
        sink.begin(
            ModuleMeta(
                id = idOf(source.displayName),
                name = name,
                type = ModuleType.BIBLE,
                language = languageOf(source.displayName),
                about = about.ifBlank { "Imported from ${source.displayName}. No license text came with this file; check the source for its terms." },
                versification = "KJV",
                format = "usfm",
            ),
        )
        var verses = 0
        books.forEachIndexed { i, (_, text) ->
            verses += UsfmParser { start, end, body -> sink.entry(start, end, body) }.parse(text)
            progress.report((i + 1f) / books.size)
        }
        if (verses == 0) throw ImportException("No verses found: this does not look like a USFM Bible with \\id, \\c and \\v markers.")
    }

    companion object {
        private fun isUsfmName(name: String) = name.lowercase().let { it.endsWith(".usfm") || it.endsWith(".sfm") }

        fun idOf(displayName: String): String =
            displayName.substringBeforeLast('.').removeSuffix("_usfm").lowercase().replace(Regex("[^a-z0-9_-]"), "_")

        /** ebible.org names zips `<3-letter language><translation>_usfm`. */
        fun languageOf(displayName: String): String =
            Regex("^([a-z]{3})[a-z0-9]+_usfm", RegexOption.IGNORE_CASE).find(displayName)?.groupValues?.get(1)?.lowercase().orEmpty()

        /** USFM book codes of front/back matter and peripherals, whose `\id` text is not the translation's name. */
        private val NON_BOOK_IDS = setOf("FRT", "BAK", "OTH", "INT", "CNC", "GLO", "TDX", "NDX", "TOB")

        /** The translation's name from an `\id GEN World English Bible` line, ignoring file names some tools put there. */
        fun bibleNameOf(text: String): String? {
            val line = text.lineSequence().firstOrNull { it.trimStart('﻿').startsWith("\\id ") } ?: return null
            val parts = line.trimStart('﻿').removePrefix("\\id ").trim().split(Regex("\\s+"))
            val code = parts.firstOrNull()?.uppercase().orEmpty()
            if (code in NON_BOOK_IDS || code.startsWith("XX")) return null
            return parts.drop(1)
                .filterNot { '.' in it && it.substringAfterLast('.').length <= 4 }
                .joinToString(" ").trim().ifBlank { null }
        }

        private fun htmlToText(html: String): String =
            StyledText.blocks(MarkupConverter(MarkupConverter.Format.PLAIN).convert(html)).joinToString("\n\n") { it.text }
    }
}

/**
 * Parses the USFM text of one or more books. Calls [emit] for each verse (or verse bridge) with marked-up text
 * and returns how many it emitted.
 */
class UsfmParser(private val emit: (VerseId, VerseId, String) -> Unit) {
    private enum class Mode { TEXT, SKIP_LINE, BOOK_ID, CHAPTER, VERSE }

    private var book: Canon.Book? = null
    private var chapter = 0
    private var verseStart = 0
    private var verseEnd = 0
    private var cur = MarkupBuilder()
    private var pendingKind = BlockKind.PARAGRAPH
    private var mode = Mode.TEXT
    private var skipUntil: String? = null
    private var inWord = false
    private var dropAttributes = false
    private var count = 0

    fun parse(text: String): Int {
        var i = 0
        val n = text.length
        val sb = StringBuilder()
        while (i < n) {
            val c = text[i]
            if (c == '\\' && i + 1 < n && (text[i + 1].isLetterOrDigit() || text[i + 1] == '+')) {
                if (sb.isNotEmpty()) { onText(sb.toString()); sb.setLength(0) }
                var j = i + 1
                if (text[j] == '+') j++
                val start = j
                while (j < n && (text[j].isLetterOrDigit())) j++
                val name = text.substring(start, j)
                val closing = j < n && text[j] == '*'
                if (closing) j++
                onMarker(name, closing)
                i = j
            } else {
                sb.append(c)
                i++
            }
        }
        if (sb.isNotEmpty()) onText(sb.toString())
        flushVerse()
        return count
    }

    private fun onMarker(name: String, closing: Boolean) {
        skipUntil?.let { until ->
            if (closing && name == until) skipUntil = null
            return
        }
        if (closing) { inWord = false; dropAttributes = false; closeChar(name); return }
        when (name) {
            "id" -> { flushVerse(); book = null; chapter = 0; mode = Mode.BOOK_ID }
            "c" -> { flushVerse(); mode = Mode.CHAPTER }
            "v" -> { flushVerse(); mode = Mode.VERSE }
            "p", "m", "mi", "pi", "pi1", "pi2", "pc", "pr", "pm", "pmo", "pmc", "pmr", "nb", "b", "li", "li1", "li2", "li3",
            "ph", "ph1", "ph2", "tr" -> { mode = Mode.TEXT; pendingKind = BlockKind.PARAGRAPH; cur.block() }
            "q", "q1", "q2", "q3", "q4", "qr", "qc", "qm", "qm1", "qm2", "qm3", "qd" -> {
                mode = Mode.TEXT; pendingKind = BlockKind.POETRY; cur.block(BlockKind.POETRY)
            }
            "f", "fe", "ef", "x", "ex", "fig", "ca", "va", "vp", "fm", "rq" -> skipUntil = name
            "w", "wg", "wh", "wa" -> inWord = true
            "nd", "sc" -> cur.style(Mk.SMALL_CAPS)
            "add", "it", "em", "tl", "qs" -> cur.style(Mk.ITALIC)
            "bd" -> cur.style(Mk.BOLD)
            "bdit" -> { cur.style(Mk.BOLD); cur.style(Mk.ITALIC) }
            "sup" -> cur.style(Mk.SUPER)
            else -> if (isCharacterMarker(name)) Unit else mode = if (isBodyMarker(name)) Mode.TEXT else Mode.SKIP_LINE
        }
    }

    private fun closeChar(name: String) {
        when (name) {
            "nd", "sc" -> cur.style(Mk.SMALL_CAPS)
            "add", "it", "em", "tl", "qs" -> cur.style(Mk.ITALIC)
            "bd" -> cur.style(Mk.BOLD)
            "bdit" -> { cur.style(Mk.BOLD); cur.style(Mk.ITALIC) }
            "sup" -> cur.style(Mk.SUPER)
        }
    }

    private fun onText(raw: String) {
        when (mode) {
            Mode.SKIP_LINE -> {}
            Mode.BOOK_ID -> {
                book = Canon.usfm(raw.trim().substringBefore(' ').substringBefore('\n').trim())
                mode = Mode.SKIP_LINE
            }
            Mode.CHAPTER -> {
                chapter = raw.trim().takeWhile { it.isDigit() }.toIntOrNull() ?: chapter
                mode = Mode.SKIP_LINE
            }
            Mode.VERSE -> {
                val num = raw.trimStart()
                val digits = num.takeWhile { it.isDigit() }
                verseStart = digits.toIntOrNull() ?: 0
                verseEnd = verseStart
                // A bridge "3-5" (or "3-5a"): the text is shared by the verses 3 to 5.
                val bridge = Regex("^-(\\d+)").find(num.substring(digits.length))
                if (bridge != null) verseEnd = bridge.groupValues[1].toInt()
                cur = MarkupBuilder()
                if (pendingKind != BlockKind.PARAGRAPH) cur.block(pendingKind)
                mode = Mode.TEXT
                val rest = num.substring(digits.length).replaceFirst(Regex("^(-\\d+)?[a-z]?\\s?"), "")
                if (rest.isNotEmpty()) onText(rest)
            }
            Mode.TEXT -> {
                if (book == null || verseStart == 0 || skipUntil != null) return
                var s = raw
                if (dropAttributes) return
                val bar = if (inWord) s.indexOf('|') else -1
                if (bar >= 0) { s = s.substring(0, bar); dropAttributes = true }
                cur.text(s.replace('~', ' ').replace("//", " "))
            }
        }
    }

    private fun flushVerse() {
        val b = book
        if (b != null && verseStart > 0 && chapter > 0 && chapter <= b.chapters) {
            val text = cur.build()
            if (text.isNotBlank()) {
                emit(VerseId.of(b.id, chapter, verseStart), VerseId.of(b.id, chapter, maxOf(verseStart, verseEnd)), text)
                count++
            }
        }
        verseStart = 0
        verseEnd = 0
        cur = MarkupBuilder()
        dropAttributes = false
    }

    private companion object {
        /** Markers that style or annotate a few words and carry no paragraph meaning; their text stays in the verse. */
        val CHARACTER_MARKERS = setOf("wj", "ord", "pn", "k", "dc", "png", "lit", "jmp", "rb", "sig", "bk", "no", "ndx", "fr", "ft")

        fun isCharacterMarker(name: String) = name in CHARACTER_MARKERS

        /** Paragraph-level markers whose text is part of the reading (a Psalm title, a heading is not). */
        fun isBodyMarker(name: String) = name == "d" || name == "sp" || name == "tc1" || name == "tc2" || name == "tcr1" || name == "tcr2"
    }
}
