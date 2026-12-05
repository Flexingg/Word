package app.word.core.modules

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import app.word.core.model.VerseId
import java.io.File

/**
 * The SQLite file of one module. Not a Room database on purpose: modules come and go at runtime, one file each,
 * and Word's own databases stay untouched. Layout (user_version 1):
 *
 *  - `meta(key, value)`: id, name, type, language, about, versification, format, maxSpan
 *  - `entry(start, end, text)`: Bible verses and commentary ranges, indexed by `start`
 *  - `section(idx, level, title, text)`: the parts of a book, in reading order
 */
internal object ModuleSchema {
    const val VERSION = 1
    val CREATE = listOf(
        "CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
        "CREATE TABLE entry (start INTEGER NOT NULL, end INTEGER NOT NULL, text TEXT NOT NULL)",
        "CREATE INDEX entry_start ON entry (start)",
        "CREATE TABLE section (idx INTEGER PRIMARY KEY NOT NULL, level INTEGER NOT NULL, title TEXT NOT NULL, text TEXT NOT NULL)",
    )
}

/** Writes one module into a new database file. [finish] seals it; [abort] removes the file. */
class ModuleWriter(private val file: File) : ModuleSink {
    private val db: SQLiteDatabase
    private val insertEntry: SQLiteStatement
    private val insertSection: SQLiteStatement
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
        insertSection.bindLong(1, sections.toLong())
        insertSection.bindLong(2, level.toLong())
        insertSection.bindString(3, title)
        insertSection.bindString(4, text)
        insertSection.executeInsert()
        sections++
    }

    /** Commits and closes; the returned info is what the registry stores. */
    fun finish(sourceFile: String, sourceName: String, importedAt: Long): ModuleInfo {
        val m = meta ?: throw ImportException("Nothing was imported.")
        if (entryCount == 0) throw ImportException("No text found in this file.")
        val rows = mapOf(
            "id" to m.id, "name" to m.name, "type" to m.type.name, "language" to m.language, "about" to m.about,
            "versification" to m.versification, "format" to m.format, "maxSpan" to maxSpan.toString(),
        )
        rows.forEach { (k, v) -> db.execSQL("INSERT INTO meta (key, value) VALUES (?, ?)", arrayOf<Any?>(k, v)) }
        db.setTransactionSuccessful()
        db.endTransaction()
        db.close()
        return ModuleInfo(
            id = m.id, name = m.name, type = m.type, language = m.language, about = m.about,
            versification = m.versification, format = m.format, sizeBytes = file.length(), entryCount = entryCount,
            importedAt = importedAt, sourceFile = sourceFile, sourceName = sourceName,
        )
    }

    fun abort() {
        runCatching { if (db.inTransaction()) db.endTransaction() }
        runCatching { db.close() }
        file.delete()
    }
}

/** Reads one module's database. Cheap to keep open; [close] when the module is deleted. */
class ModuleReader(private val file: File) {
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    private val maxSpan: Int = db.rawQuery("SELECT value FROM meta WHERE key = 'maxSpan'", null).use {
        if (it.moveToFirst()) it.getString(0).toIntOrNull() ?: 0 else 0
    }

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

    fun close() = db.close()
}
