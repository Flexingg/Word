package app.word.core.model

import kotlinx.serialization.Serializable

/** Location inside an imported EPUB/TXT/Markdown book module. [start] = 0 anchors the whole section. */
@Serializable
data class BookAnchor(
    val bookId: String,
    val bookTitle: String = "",
    val section: Int,
    val sectionTitle: String = "",
    val start: Int = 0,
    val end: Int = start,
    val quote: String? = null,
) {
    fun formatLabel(): String {
        val base = bookTitle.ifBlank { bookId }
        val sec = sectionTitle.ifBlank { "Section ${section + 1}" }
        return when {
            start <= 0 -> "$base · $sec"
            end > start -> "$base · $sec ¶$start–$end"
            else -> "$base · $sec ¶$start"
        }
    }
}

enum class LinkEndpointKind(val id: String) {
    BIBLE("bible"),
    BOOK("book");

    companion object {
        fun fromId(id: String?): LinkEndpointKind =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BIBLE
    }
}

data class LinkEndpoint(
    val kind: LinkEndpointKind,
    val bookId: String? = null,
    val section: Int? = null,
    val start: Int,
    val end: Int,
)

data class CrossLink(
    val id: String,
    val source: LinkEndpoint,
    val target: LinkEndpoint,
    val sourceLabel: String = "",
    val targetLabel: String = "",
    val note: String = "",
    val created: Long = 0,
    val updated: Long = 0,
)

/**
 * Canonical 66-book Bible table and aliases matching `tools/pipeline/books.py` / `web/src/lib/bible/books.json`,
 * used synchronously when scanning imported books for Scripture references.
 */
object StandardBibleAliases {
    private data class BookEntry(
        val id: Int,
        val chapters: Int,
        val name: String,
        val osis: String,
        val abbrev: String,
        val aliases: List<String>,
    )

    private val books = listOf(
        BookEntry(1, 50, "Genesis", "Gen", "Gen", listOf("Gen", "Genesis", "Gn", "Ge", "Gene")),
        BookEntry(2, 40, "Exodus", "Exod", "Exod", listOf("Exod", "Exodus", "Ex", "Exo", "Exd")),
        BookEntry(3, 27, "Leviticus", "Lev", "Lev", listOf("Lev", "Leviticus", "Le", "Lv")),
        BookEntry(4, 36, "Numbers", "Num", "Num", listOf("Num", "Numbers", "Nu", "Nm", "Nb")),
        BookEntry(5, 34, "Deuteronomy", "Deut", "Deut", listOf("Deut", "Deuteronomy", "Dt", "De", "Deu")),
        BookEntry(6, 24, "Joshua", "Josh", "Josh", listOf("Josh", "Joshua", "Jos", "Jsh")),
        BookEntry(7, 21, "Judges", "Judg", "Judg", listOf("Judg", "Judges", "Jdg", "Jg", "Jdgs")),
        BookEntry(8, 4, "Ruth", "Ruth", "Ruth", listOf("Ruth", "Ru", "Rth")),
        BookEntry(9, 31, "1 Samuel", "1Sam", "1 Sam", listOf("1Sam", "1 Sam", "1 Samuel", "1Samuel", "1Sa", "1Sm", "1 Sa", "1st Samuel", "First Samuel", "I Samuel")),
        BookEntry(10, 24, "2 Samuel", "2Sam", "2 Sam", listOf("2Sam", "2 Sam", "2 Samuel", "2Samuel", "2Sa", "2Sm", "2 Sa", "2nd Samuel", "Second Samuel", "II Samuel")),
        BookEntry(11, 22, "1 Kings", "1Kgs", "1 Kgs", listOf("1Kgs", "1 Kgs", "1 Kings", "1Kings", "1Ki", "1Kn", "1 Ki", "1st Kings", "First Kings", "I Kings")),
        BookEntry(12, 25, "2 Kings", "2Kgs", "2 Kgs", listOf("2Kgs", "2 Kgs", "2 Kings", "2Kings", "2Ki", "2Kn", "2 Ki", "2nd Kings", "Second Kings", "II Kings")),
        BookEntry(13, 29, "1 Chronicles", "1Chr", "1 Chr", listOf("1Chr", "1 Chr", "1 Chronicles", "1Chronicles", "1Ch", "1 Ch", "1st Chronicles", "First Chronicles", "I Chronicles")),
        BookEntry(14, 36, "2 Chronicles", "2Chr", "2 Chr", listOf("2Chr", "2 Chr", "2 Chronicles", "2Chronicles", "2Ch", "2 Ch", "2nd Chronicles", "Second Chronicles", "II Chronicles")),
        BookEntry(15, 10, "Ezra", "Ezra", "Ezra", listOf("Ezra", "Ezr")),
        BookEntry(16, 13, "Nehemiah", "Neh", "Neh", listOf("Neh", "Nehemiah", "Ne")),
        BookEntry(17, 10, "Esther", "Esth", "Esth", listOf("Esth", "Esther", "Es", "Est")),
        BookEntry(18, 42, "Job", "Job", "Job", listOf("Job", "Jb")),
        BookEntry(19, 150, "Psalms", "Ps", "Ps", listOf("Ps", "Psalms", "Psa", "Psm", "Pss", "Psalm", "Pslm")),
        BookEntry(20, 31, "Proverbs", "Prov", "Prov", listOf("Prov", "Proverbs", "Pr", "Prv", "Pro")),
        BookEntry(21, 12, "Ecclesiastes", "Eccl", "Eccl", listOf("Eccl", "Ecclesiastes", "Ec", "Ecc", "Qoh", "Eccles")),
        BookEntry(22, 8, "Song of Solomon", "Song", "Song", listOf("Song", "Song of Solomon", "SongofSolomon", "SoS", "SS", "Sg", "Song of Songs", "Canticles", "Cant")),
        BookEntry(23, 66, "Isaiah", "Isa", "Isa", listOf("Isa", "Isaiah", "Is")),
        BookEntry(24, 52, "Jeremiah", "Jer", "Jer", listOf("Jer", "Jeremiah", "Je", "Jr")),
        BookEntry(25, 5, "Lamentations", "Lam", "Lam", listOf("Lam", "Lamentations", "La")),
        BookEntry(26, 48, "Ezekiel", "Ezek", "Ezek", listOf("Ezek", "Ezekiel", "Eze", "Ezk")),
        BookEntry(27, 12, "Daniel", "Dan", "Dan", listOf("Dan", "Daniel", "Da", "Dn")),
        BookEntry(28, 14, "Hosea", "Hos", "Hos", listOf("Hos", "Hosea", "Ho")),
        BookEntry(29, 3, "Joel", "Joel", "Joel", listOf("Joel", "Jl", "Joe")),
        BookEntry(30, 9, "Amos", "Amos", "Amos", listOf("Amos", "Am")),
        BookEntry(31, 1, "Obadiah", "Obad", "Obad", listOf("Obad", "Obadiah", "Ob", "Oba")),
        BookEntry(32, 4, "Jonah", "Jonah", "Jonah", listOf("Jonah", "Jnh", "Jon")),
        BookEntry(33, 7, "Micah", "Mic", "Mic", listOf("Mic", "Micah", "Mc")),
        BookEntry(34, 3, "Nahum", "Nah", "Nah", listOf("Nah", "Nahum", "Na")),
        BookEntry(35, 3, "Habakkuk", "Hab", "Hab", listOf("Hab", "Habakkuk", "Hb")),
        BookEntry(36, 3, "Zephaniah", "Zeph", "Zeph", listOf("Zeph", "Zephaniah", "Zep", "Zp")),
        BookEntry(37, 2, "Haggai", "Hag", "Hag", listOf("Hag", "Haggai", "Hg")),
        BookEntry(38, 14, "Zechariah", "Zech", "Zech", listOf("Zech", "Zechariah", "Zec", "Zc")),
        BookEntry(39, 4, "Malachi", "Mal", "Mal", listOf("Mal", "Malachi", "Ml")),
        BookEntry(40, 28, "Matthew", "Matt", "Matt", listOf("Matt", "Matthew", "Mt", "Mat")),
        BookEntry(41, 16, "Mark", "Mark", "Mark", listOf("Mark", "Mk", "Mrk", "Mar")),
        BookEntry(42, 24, "Luke", "Luke", "Luke", listOf("Luke", "Lk", "Luk")),
        BookEntry(43, 21, "John", "John", "John", listOf("John", "Jn", "Jhn", "Joh")),
        BookEntry(44, 28, "Acts", "Acts", "Acts", listOf("Acts", "Ac", "Act")),
        BookEntry(45, 16, "Romans", "Rom", "Rom", listOf("Rom", "Romans", "Ro", "Rm")),
        BookEntry(46, 16, "1 Corinthians", "1Cor", "1 Cor", listOf("1Cor", "1 Cor", "1 Corinthians", "1Corinthians", "1Co", "1 Co", "1st Corinthians", "First Corinthians", "I Corinthians")),
        BookEntry(47, 13, "2 Corinthians", "2Cor", "2 Cor", listOf("2Cor", "2 Cor", "2 Corinthians", "2Corinthians", "2Co", "2 Co", "2nd Corinthians", "Second Corinthians", "II Corinthians")),
        BookEntry(48, 6, "Galatians", "Gal", "Gal", listOf("Gal", "Galatians", "Ga")),
        BookEntry(49, 6, "Ephesians", "Eph", "Eph", listOf("Eph", "Ephesians", "Ep", "Ephes")),
        BookEntry(50, 4, "Philippians", "Phil", "Phil", listOf("Phil", "Philippians", "Php", "Pp")),
        BookEntry(51, 4, "Colossians", "Col", "Col", listOf("Col", "Colossians", "Co")),
        BookEntry(52, 5, "1 Thessalonians", "1Thess", "1 Thess", listOf("1Thess", "1 Thess", "1 Thessalonians", "1Thessalonians", "1Th", "1 Th", "1Thes", "1st Thessalonians", "First Thessalonians", "I Thessalonians")),
        BookEntry(53, 3, "2 Thessalonians", "2Thess", "2 Thess", listOf("2Thess", "2 Thess", "2 Thessalonians", "2Thessalonians", "2Th", "2 Th", "2Thes", "2nd Thessalonians", "Second Thessalonians", "II Thessalonians")),
        BookEntry(54, 6, "1 Timothy", "1Tim", "1 Tim", listOf("1Tim", "1 Tim", "1 Timothy", "1Timothy", "1Ti", "1 Ti", "1st Timothy", "First Timothy", "I Timothy")),
        BookEntry(55, 4, "2 Timothy", "2Tim", "2 Tim", listOf("2Tim", "2 Tim", "2 Timothy", "2Timothy", "2Ti", "2 Ti", "2nd Timothy", "Second Timothy", "II Timothy")),
        BookEntry(56, 3, "Titus", "Titus", "Titus", listOf("Titus", "Ti", "Tit")),
        BookEntry(57, 1, "Philemon", "Phlm", "Phlm", listOf("Phlm", "Philemon", "Phm", "Philem")),
        BookEntry(58, 13, "Hebrews", "Heb", "Heb", listOf("Heb", "Hebrews", "He")),
        BookEntry(59, 5, "James", "Jas", "Jas", listOf("Jas", "James", "Jm", "Jam")),
        BookEntry(60, 5, "1 Peter", "1Pet", "1 Pet", listOf("1Pet", "1 Pet", "1 Peter", "1Peter", "1Pe", "1Pt", "1 Pe", "1st Peter", "First Peter", "I Peter")),
        BookEntry(61, 3, "2 Peter", "2Pet", "2 Pet", listOf("2Pet", "2 Pet", "2 Peter", "2Peter", "2Pe", "2Pt", "2 Pe", "2nd Peter", "Second Peter", "II Peter")),
        BookEntry(62, 5, "1 John", "1John", "1 Jn", listOf("1John", "1 Jn", "1 John", "1Jn", "1Jhn", "1 Jhn", "1Joh", "1st John", "First John", "I John")),
        BookEntry(63, 1, "2 John", "2John", "2 Jn", listOf("2John", "2 Jn", "2 John", "2Jn", "2Jhn", "2 Jhn", "2Joh", "2nd John", "Second John", "II John")),
        BookEntry(64, 1, "3 John", "3John", "3 Jn", listOf("3John", "3 Jn", "3 John", "3Jn", "3Jhn", "3 Jhn", "3Joh", "3rd John", "Third John", "III John")),
        BookEntry(65, 1, "Jude", "Jude", "Jude", listOf("Jude", "Jd", "Jud")),
        BookEntry(66, 22, "Revelation", "Rev", "Rev", listOf("Rev", "Revelation", "Re", "Rv", "Revelations", "Revelation of John")),
    )

    private val byId = books.associateBy { it.id }

    val aliasToBook: Map<String, Int> = buildMap {
        for (b in books) {
            for (raw in b.aliases + listOf(b.name, b.osis, b.abbrev)) {
                put(ReferenceParser.normalizeAlias(raw), b.id)
            }
        }
    }

    val parser: ReferenceParser by lazy { ReferenceParser(aliasToBook) }

    fun bookName(bookId: Int): String = byId[bookId]?.name ?: "Book $bookId"

    fun chapterCount(bookId: Int): Int = byId[bookId]?.chapters ?: 0
}
