package app.word.core.data

/** Where the user left off. [scrollOffset] is in pixels, relative to the block starting at [verse]. */
data class ReaderPosition(
    val book: Int = 1,
    val chapter: Int = 1,
    val verse: Int = 1,
    val scrollOffset: Int = 0,
)

data class ReaderSettings(
    val fontSizeSp: Float = DEFAULT_FONT_SIZE,
    val lineHeightMultiplier: Float = DEFAULT_LINE_HEIGHT,
    val showVerseNumbers: Boolean = true,
    val showHeadings: Boolean = true,
    val strongsTapEnabled: Boolean = true,
    /** Highlight and auto-scroll to the verse being read aloud while its chapter is playing. */
    val followAlong: Boolean = true,
    /** Labs: show notes beside or under the verses they are anchored to (wide-margin journaling). */
    val marginNotes: Boolean = false,
) {
    companion object {
        const val DEFAULT_FONT_SIZE = 19f
        const val DEFAULT_LINE_HEIGHT = 1.6f
        val FONT_SIZE_RANGE = 14f..34f
        val LINE_HEIGHT_RANGE = 1.2f..2.2f
    }
}
