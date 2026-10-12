package app.word.core.model

/** Verse identifier encoded as BBCCCVVV (book, chapter, verse), e.g. John 3:16 = 43003016. */
@JvmInline
value class VerseId(val value: Int) {
    val book: Int get() = value / 1_000_000
    val chapter: Int get() = value / 1_000 % 1_000
    val verse: Int get() = value % 1_000

    companion object {
        fun of(book: Int, chapter: Int, verse: Int) = VerseId(book * 1_000_000 + chapter * 1_000 + verse)
    }
}
