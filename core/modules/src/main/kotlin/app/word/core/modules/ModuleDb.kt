package app.word.core.modules

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import app.word.core.model.BookRefScanner
import app.word.core.model.VerseId
import java.io.File
import java.security.MessageDigest

/**
 * The SQLite file of one module. Not a Room database on purpose: modules come and go at runtime, one file each,
 * and Word's own databases stay untouched. Layout (user_version 2):
 *
 *  - `meta(key, value)`: id, name, type, language, about, versification, format, author, contentHash, maxSpan
 *  - `entry(start, end, text)`: Bible verses and commentary ranges, indexed by `start`
 *  - `section(idx, level, title, text)`: the chapters/parts of a book, in reading order (`Mk`-encoded)
 *  - `block(section_idx, block_idx, kind, plain)`: 1-based paragraphs of each section
 *  - `block_fts(text)`: FTS4 porter index (`docid = section_idx * 100_000 + block_idx`)
 *  - `book_ref(section_idx, block_idx, start_off, end_off, verse_start, verse_end)`: scanned Scripture citations
 */
internal object ModuleSchema {
    const val VERSION = 2
    val CREATE = listOf(
        "CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
        "CREATE TABLE entry (start INTEGER NOT NULL, end INTEGER NOT NULL, text TEXT NOT NULL)",
        "CREATE INDEX entry_start ON entry (start)",
        "CREATE TABLE section (idx INTEGER PRIMARY KEY NOT NULL, level INTEGER NOT NULL, title TEXT NOT NULL, text TEXT NOT NULL)",
        "CREATE TABLE block (section_idx INTEGER NOT NULL, block_idx INTEGER NOT NULL, kind INTEGER NOT NULL, plain TEXT NOT NULL, PRIMARY KEY (section_idx, block_idx))",
        "CREATE VIRTUAL TABLE block_fts USING fts4(text, tokenize=porter)",
        "CREATE TABLE book_ref (section_idx INTEGER NOT NULL, block_idx INTEGER NOT NULL, start_off INTEGER NOT NULL, end_off INTEGER NOT NULL, verse_start INTEGER NOT NULL, verse_end INTEGER NOT NULL)",
        "CREATE INDEX book_ref_verse ON book_ref (verse_start, verse_end)",
        "CREATE INDEX book_ref_sec ON book_ref (section_idx, block_idx)",
    )
}

/**
 * ICU-safe FTS4 tokenizer helpers (mirrors `core/data/FtsQuery.kt`; uses explicit Unicode property classes
 * so Android's ICU regex engine never encounters Java-only regex flags).
 */
internal object ModuleFts {
    private val NON_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]")

    fun normalize(s: String): String = s.replace(NON_WORD, " ")

    fun terms(raw: String): List<String> = normalize(raw).lowercase().split(' ').filter { it.isNotEmpty() }

    fun build(raw: String, prefixLast: Boolean = true): String? {
        val parts = ArrayList<String>()
        val quoted = Regex("\"([^\"]*)\"")
        var rest = raw
        for (m in quoted.findAll(raw)) {
            val t = terms(m.groupValues[1])
            if (t.size > 1) parts += "\"" + t.joinToString(" ") + "\"" else if (t.size == 1) parts += t[0]
            rest = rest.replace(m.value, " ")
        }
        val plain = terms(rest.replace("\"", " "))
        val ordered = ArrayList<String>(parts)
        plain.forEach { ordered += it }
        if (ordered.isEmpty()) return null
        val last = ordered.lastIndex
        return ordered.mapIndexed { i, p ->
            if (prefixLast && i == last && i >= parts.size && !p.startsWith("\"")) "$p*" else p
        }.joinToString(" ")
    }

    fun matchRanges(text: String, offsets: String): List<IntRange> {
        val nums = offsets.split(' ').filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
        if (nums.size < 4) return emptyList()
        val norm = normalize(text)
        val byteToChar = IntArray(utf8Length(norm) + 1)
        var b = 0
        for ((ci, ch) in norm.withIndex()) {
            val n = utf8Length(ch)
            for (k in 0 until n) byteToChar[b + k] = ci
            b += n
        }
        byteToChar[b] = norm.length
        val out = ArrayList<IntRange>()
        var i = 0
        while (i + 3 < nums.size) {
            val start = nums[i + 2]
            val end = start + nums[i + 3]
            if (start in 0 until b && end in 1..b) {
                val cs = byteToChar[start]
                val ce = byteToChar[end - 1] + 1
                if (ce > cs) out += cs until ce
            }
            i += 4
        }
        return out.distinctBy { it.first }.sortedBy { it.first }
    }

    private fun utf8Length(c: Char): Int = when {
        c.code < 0x80 -> 1
        c.code < 0x800 -> 2
        Character.isSurrogate(c) -> 2
        else -> 3
    }

    private fun utf8Length(s: String): Int = s.sumOf { utf8Length(it) }
}

/** Writes one module into a new database file. [finish] seals it; [abort] removes the file. */
class ModuleWriter(private val file: File) : ModuleSink {
    private val db: SQLiteDatabase
    private val insertEntry: SQLiteStatement
    private val insertSection: SQLiteStatement
    private val insertBlock: SQLiteStatement
    private val insertBlockFts: SQLiteStatement
    private val insertBookRef: SQLiteStatement
    private val digest = MessageDigest.getInstance("SHA-256")
    private var meta: ModuleMeta? = null
    private var maxSpan = 0
    private var entries = 0
    private var sections = 0

    init {
        file.parentFile?.mkdirs()
        file.delete()
        db = SQLiteDatabase.openOrCreateDatabase(file, null)
        ModuleSchema.CREATE.forEach(db::execSQL)
        db.version = ModuleSchema.VERSION
        db.beginTransaction()
        insertEntry = db.compileStatement("INSERT INTO entry (start, end, text) VALUES (?, ?, ?)")
        insertSection = db.compileStatement("INSERT INTO section (idx, level, title, text) VALUES (?, ?, ?, ?)")
        insertBlock = db.compileStatement("INSERT INTO block (section_idx, block_idx, kind, plain) VALUES (?, ?, ?, ?)")
        insertBlockFts = db.compileStatement("INSERT INTO block_fts (docid, text) VALUES (?, ?)")
        insertBookRef = db.compileStatement(
            "INSERT INTO book_ref (section_idx, block_idx, start_off, end_off, verse_start, verse_end) VALUES (?, ?, ?, ?, ?, ?)",
        )
    }

    val moduleMeta: ModuleMeta? get() = meta
    val entryCount: Int get() = entries + sections

    override fun begin(meta: ModuleMeta) {
        this.meta = meta
    }

    override fun entry(start: VerseId, end: VerseId, text: String) {
        require(meta != null) { "begin() first" }
        insertEntry.bindLong(1, start.value.toLong())
        insertEntry.bindLong(2, end.value.toLong())
        insertEntry.bindString(3, text)
        insertEntry.executeInsert()
        maxSpan = maxOf(maxSpan, end.value - start.value)
        entries++
    }

    override fun section(level: Int, title: String, text: String) {
        require(meta != null) { "begin() first" }
        val parts = splitLargeSection(title, text)
        for ((partTitle, chunk) in parts) {
            val secIdx = sections
            insertSection.bindLong(1, secIdx.toLong())
            insertSection.bindLong(2, level.coerceAtLeast(1).toLong())
            insertSection.bindString(3, partTitle)
            insertSection.bindString(4, chunk)
            insertSection.executeInsert()

            digest.update(partTitle.toByteArray(Charsets.UTF_8))
            digest.update('\n'.code.toByte())
            digest.update(chunk.toByteArray(Charsets.UTF_8))
            digest.update('\n'.code.toByte())

            val parsedBlocks = StyledText.blocks(chunk)
            parsedBlocks.forEachIndexed { i, b ->
                val blockIdx = i + 1
                insertBlock.bindLong(1, secIdx.toLong())
                insertBlock.bindLong(2, blockIdx.toLong())
                insertBlock.bindLong(3, b.kind.ordinal.toLong())
                insertBlock.bindString(4, b.text)
                insertBlock.executeInsert()

                insertBlockFts.bindLong(1, secIdx.toLong() * DOCID_STRIDE + blockIdx)
                insertBlockFts.bindString(2, ModuleFts.normalize(b.text))
                insertBlockFts.executeInsert()

                for (hit in BookRefScanner.scan(b.text)) {
                    insertBookRef.bindLong(1, secIdx.toLong())
                    insertBookRef.bindLong(2, blockIdx.toLong())
                    insertBookRef.bindLong(3, hit.startOffset.toLong())
                    insertBookRef.bindLong(4, hit.endOffset.toLong())
                    insertBookRef.bindLong(5, hit.verseStart.toLong())
                    insertBookRef.bindLong(6, hit.verseEnd.toLong())
                    insertBookRef.executeInsert()
                }
            }
            sections++
        }
    }

    /** Commits and closes; the returned info is what the registry stores. */
    fun finish(sourceFile: String, sourceName: String, importedAt: Long): ModuleInfo {
        val m = meta ?: throw ImportException("Nothing was imported.")
        if (entryCount == 0) throw ImportException("No text found in this file.")
        val computedHash = m.contentHash.ifEmpty {
            if (sections > 0) digest.digest().joinToString("") { "%02x".format(it) } else ""
        }
        val rows = mapOf(
            "id" to m.id, "name" to m.name, "type" to m.type.name, "language" to m.language, "about" to m.about,
            "versification" to m.versification, "format" to m.format, "author" to m.author,
            "contentHash" to computedHash, "maxSpan" to maxSpan.toString(),
        )
        rows.forEach { (k, v) -> db.execSQL("INSERT INTO meta (key, value) VALUES (?, ?)", arrayOf<Any?>(k, v)) }
        db.setTransactionSuccessful()
        db.endTransaction()
        db.close()
        return ModuleInfo(
            id = m.id, name = m.name, type = m.type, language = m.language, about = m.about,
            versification = m.versification, format = m.format, sizeBytes = file.length(), entryCount = entryCount,
            importedAt = importedAt, sourceFile = sourceFile, sourceName = sourceName,
            author = m.author, contentHash = computedHash,
        )
    }

    fun abort() {
        runCatching { if (db.inTransaction()) db.endTransaction() }
        runCatching { db.close() }
        file.delete()
    }

    companion object {
        const val DOCID_STRIDE = 100_000L
        const val MAX_SECTION_CHARS = 180_000

        /** Splits any section exceeding [MAX_SECTION_CHARS] cleanly along `\n` block boundaries (Firestore cap is 200k). */
        internal fun splitLargeSection(title: String, raw: String, limit: Int = MAX_SECTION_CHARS): List<Pair<String, String>> {
            val baseTitle = title.take(200)
            if (raw.length <= limit) return listOf(baseTitle to raw)
            val lines = raw.split('\n')
            val chunks = ArrayList<String>()
            val cur = StringBuilder()
            for (line in lines) {
                if (line.length > limit) {
                    if (cur.isNotEmpty()) {
                        chunks += cur.toString()
                        cur.setLength(0)
                    }
                    var start = 0
                    while (start < line.length) {
                        var end = (start + limit).coerceAtMost(line.length)
                        if (end < line.length) {
                            val sp = line.lastIndexOf(' ', end - 1)
                            if (sp > start + limit / 2) end = sp
                        }
                        chunks += line.substring(start, end).trim()
                        start = end
                        while (start < line.length && line[start] == ' ') start++
                    }
                    continue
                }
                val needed = if (cur.isEmpty()) line.length else cur.length + 1 + line.length
                if (needed > limit && cur.isNotEmpty()) {
                    chunks += cur.toString()
                    cur.setLength(0)
                }
                if (cur.isNotEmpty()) cur.append('\n')
                cur.append(line)
            }
            if (cur.isNotEmpty()) chunks += cur.toString()
            if (chunks.isEmpty()) return listOf(baseTitle to "")
            return chunks.mapIndexed { idx, body ->
                val partTitle = if (idx == 0) baseTitle else {
                    val suffix = " (${idx + 1})"
                    baseTitle.take(200 - suffix.length) + suffix
                }
                partTitle to body
            }
        }
    }
}

/** Reads one module's database. Cheap to keep open; [close] when the module is deleted. */
class ModuleReader(private val file: File) {
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    private val maxSpan: Int = db.rawQuery("SELECT value FROM meta WHERE key = 'maxSpan'", null).use {
        if (it.moveToFirst()) it.getString(0).toIntOrNull() ?: 0 else 0
    }
    private val hasBlockTable: Boolean = hasTable("block")
    private val hasFtsTable: Boolean = hasTable("block_fts")
    private val hasRefTable: Boolean = hasTable("book_ref")

    private fun hasTable(name: String): Boolean = db.rawQuery(
        "SELECT 1 FROM sqlite_master WHERE (type='table' OR type='view') AND name=?", arrayOf(name),
    ).use { it.moveToFirst() }

    /** Entries whose range contains [verse], widest range last. A verse number of 0 asks for the chapter intro. */
    fun covering(verse: VerseId): List<ModuleEntry> = db.rawQuery(
        "SELECT start, end, text FROM entry WHERE start BETWEEN ? AND ? AND end >= ? ORDER BY start DESC, end",
        arrayOf((verse.value - maxSpan).toString(), verse.value.toString(), verse.value.toString()),
    ).use { c ->
        buildList { while (c.moveToNext()) add(ModuleEntry(VerseId(c.getInt(0)), VerseId(c.getInt(1)), c.getString(2))) }
    }

    /** The text covering [verse] (the narrowest entry), or null. */
    fun textFor(verse: VerseId): String? = covering(verse).minByOrNull { it.end.value - it.start.value }?.text

    /** The table of contents of a book: every section without its text. */
    fun tableOfContents(): List<BookSection> = db.rawQuery("SELECT idx, level, title FROM section ORDER BY idx", null).use { c ->
        buildList { while (c.moveToNext()) add(BookSection(c.getInt(0), c.getInt(1), c.getString(2), "")) }
    }

    fun section(index: Int): BookSection? = db.rawQuery(
        "SELECT idx, level, title, text FROM section WHERE idx = ?", arrayOf(index.toString()),
    ).use { c -> if (c.moveToFirst()) BookSection(c.getInt(0), c.getInt(1), c.getString(2), c.getString(3)) else null }

    fun blocks(sectionIdx: Int): List<BookBlock> {
        val sec = section(sectionIdx) ?: return emptyList()
        return StyledText.blocks(sec.text).mapIndexed { i, b ->
            BookBlock(sectionIdx = sectionIdx, blockIdx = i + 1, kind = b.kind, text = b.text, spans = b.spans)
        }
    }

    fun blockExcerpt(sectionIdx: Int, blockIdx: Int, maxChars: Int = 200): String {
        if (blockIdx <= 0) return section(sectionIdx)?.title.orEmpty().take(maxChars)
        val raw = if (hasBlockTable) {
            db.rawQuery(
                "SELECT plain FROM block WHERE section_idx = ? AND block_idx = ?",
                arrayOf(sectionIdx.toString(), blockIdx.toString()),
            ).use { if (it.moveToFirst()) it.getString(0) else "" }
        } else {
            blocks(sectionIdx).getOrNull(blockIdx - 1)?.text.orEmpty()
        }
        val clean = raw.trim()
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1).trimEnd() + "…"
    }

    fun refsInSection(sectionIdx: Int, bookId: String, bookTitle: String): List<BookBibleRef> {
        if (!hasRefTable) return emptyList()
        return db.rawQuery(
            "SELECT br.block_idx, br.start_off, br.end_off, br.verse_start, br.verse_end, s.title " +
                "FROM book_ref br LEFT JOIN section s ON s.idx = br.section_idx " +
                "WHERE br.section_idx = ? ORDER BY br.block_idx, br.start_off",
            arrayOf(sectionIdx.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        BookBibleRef(
                            bookId = bookId,
                            bookTitle = bookTitle,
                            sectionIdx = sectionIdx,
                            sectionTitle = c.getString(5).orEmpty(),
                            blockIdx = c.getInt(0),
                            startOffset = c.getInt(1),
                            endOffset = c.getInt(2),
                            verseStart = c.getInt(3),
                            verseEnd = c.getInt(4),
                        ),
                    )
                }
            }
        }
    }

    fun refsForVerse(verseStart: Int, verseEnd: Int, bookId: String, bookTitle: String): List<BookBibleRef> {
        if (!hasRefTable) return emptyList()
        return db.rawQuery(
            "SELECT br.section_idx, s.title, br.block_idx, br.start_off, br.end_off, br.verse_start, br.verse_end, b.plain " +
                "FROM book_ref br JOIN section s ON s.idx = br.section_idx " +
                "JOIN block b ON b.section_idx = br.section_idx AND b.block_idx = br.block_idx " +
                "WHERE br.verse_start <= ? AND br.verse_end >= ? ORDER BY br.section_idx, br.block_idx, br.start_off",
            arrayOf(verseEnd.toString(), verseStart.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val plain = c.getString(7).orEmpty().trim()
                    val excerpt = if (plain.length <= 200) plain else plain.take(199).trimEnd() + "…"
                    add(
                        BookBibleRef(
                            bookId = bookId,
                            bookTitle = bookTitle,
                            sectionIdx = c.getInt(0),
                            sectionTitle = c.getString(1).orEmpty(),
                            blockIdx = c.getInt(2),
                            startOffset = c.getInt(3),
                            endOffset = c.getInt(4),
                            verseStart = c.getInt(5),
                            verseEnd = c.getInt(6),
                            excerpt = excerpt,
                        ),
                    )
                }
            }
        }
    }

    fun searchBlocks(query: String, bookId: String, bookTitle: String, limit: Int = 50): List<BookSearchHit> {
        val matchExpr = ModuleFts.build(query) ?: return emptyList()
        if (!hasFtsTable || !hasBlockTable) {
            val needles = ModuleFts.terms(query)
            if (needles.isEmpty()) return emptyList()
            val out = ArrayList<BookSearchHit>()
            for (sec in tableOfContents()) {
                for (b in blocks(sec.index)) {
                    val lower = b.text.lowercase()
                    if (needles.all { it in lower }) {
                        val ranges = needles.mapNotNull { t ->
                            val idx = lower.indexOf(t)
                            if (idx >= 0) idx until (idx + t.length) else null
                        }
                        out += BookSearchHit(bookId, bookTitle, sec.index, sec.title, b.blockIdx, b.text, ranges)
                        if (out.size >= limit) return out
                    }
                }
            }
            return out
        }
        return runCatching {
            db.rawQuery(
                "SELECT offsets(block_fts), b.section_idx, b.block_idx, b.plain, s.title " +
                    "FROM block_fts JOIN block b ON (b.section_idx * ${ModuleWriter.DOCID_STRIDE} + b.block_idx) = block_fts.docid " +
                    "JOIN section s ON s.idx = b.section_idx " +
                    "WHERE block_fts MATCH ? LIMIT ?",
                arrayOf(matchExpr, limit.toString()),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val plain = c.getString(3)
                        add(
                            BookSearchHit(
                                bookId = bookId,
                                bookTitle = bookTitle,
                                sectionIdx = c.getInt(1),
                                sectionTitle = c.getString(4).orEmpty(),
                                blockIdx = c.getInt(2),
                                text = plain,
                                ranges = ModuleFts.matchRanges(plain, c.getString(0).orEmpty()),
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun allSections(): List<BookChapterPayload> = db.rawQuery(
        "SELECT idx, level, title, text FROM section ORDER BY idx", null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(BookChapterPayload(c.getInt(0), c.getInt(1), c.getString(2), c.getString(3)))
            }
        }
    }

    fun close() = db.close()
}
