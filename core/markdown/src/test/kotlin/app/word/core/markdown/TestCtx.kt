package app.word.core.markdown

object TestCtx : ExportContext {
    private val names = mapOf(19 to "Psalms", 43 to "John", 44 to "Acts", 46 to "1 Corinthians")
    private val verses = mapOf(
        43011035 to "Jesus wept.",
        43011036 to "So the Jews said, “See how He loved him!”",
        43011037 to "But some of them asked, “Could not the One who opened the eyes of the blind man have kept this man from dying?”",
        43003016 to "For God so loved the world that He gave His one and only Son.",
        43003017 to "For God did not send His Son into the world to condemn the world.",
        43012001 to "Six days before the Passover, Jesus came to Bethany.",
    )
    override fun bookName(book: Int) = names[book] ?: "Book$book"
    override fun verses(start: Int, end: Int, limit: Int) =
        verses.filterKeys { it in start..end }.toSortedMap().map { it.key to it.value }.take(limit)
}
