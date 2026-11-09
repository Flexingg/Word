package app.word.core.model

/** Verse identifier encoded as BBCCCVVV (book, chapter, verse), e.g. John 3:16 = 43003016. */
@JvmInline
value class VerseId(val value: Int) {
    val book: Int get() = value / 1_000_000
    val chapter: Int get() = value / 1_000 % 1_000
    val verse: Int get() = value % 1_000

    /** True for the end-of-chapter marker used by whole-chapter ranges (see [END_OF_CHAPTER]). */
    val isChapterEnd: Boolean get() = verse == END_OF_CHAPTER

    companion object {
        fun of(book: Int, chapter: Int, verse: Int) = VerseId(book * 1_000_000 + chapter * 1_000 + verse)

        /**
         * Verse number standing for "to the end of this chapter", so a range such as Genesis 1-9 can be stored as
         * Genesis 1:0 .. Genesis 9:999 and still compare correctly with every real verse id (no verse reaches 999).
         */
        const val END_OF_CHAPTER = 999
    }
}

/** A whole chapter, the unit of audio playback and downloads. */
data class ChapterRef(val book: Int, val chapter: Int) {
    /** Stable media id / URI for this chapter, e.g. `word://audio/43/11`. */
    val mediaId: String get() = "$MEDIA_PREFIX$book/$chapter"

    companion object {
        const val MEDIA_PREFIX = "word://audio/"

        fun fromMediaId(id: String?): ChapterRef? {
            if (id == null || !id.startsWith(MEDIA_PREFIX)) return null
            val parts = id.removePrefix(MEDIA_PREFIX).split('/')
            if (parts.size != 2) return null
            val b = parts[0].toIntOrNull() ?: return null
            val c = parts[1].toIntOrNull() ?: return null
            return ChapterRef(b, c)
        }
    }
}
