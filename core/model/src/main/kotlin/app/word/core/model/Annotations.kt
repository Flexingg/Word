package app.word.core.model

/** The six verse highlight colours. [id] is the stable name stored in the database and exported to Markdown. */
enum class HighlightColor(val id: String, val label: String) {
    YELLOW("yellow", "Yellow"),
    GREEN("green", "Green"),
    BLUE("blue", "Blue"),
    RED("red", "Red"),
    PURPLE("purple", "Purple"),
    ORANGE("orange", "Orange");

    companion object {
        fun fromId(id: String?): HighlightColor? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

/** What a note is attached to. Verse notes use [anchorStart]..[anchorEnd]; chapter notes use verse 0 of the chapter. */
enum class NoteKind(val id: String) {
    VERSE("verse"),
    CHAPTER("chapter"),
    FREE("free");

    companion object {
        fun fromId(id: String?): NoteKind = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: FREE
    }
}

/** Anchor id of a whole chapter (verse 0), used by chapter notes. */
fun chapterAnchor(book: Int, chapter: Int): VerseId = VerseId.of(book, chapter, 0)

val VerseId.isChapterAnchor: Boolean get() = verse == 0
