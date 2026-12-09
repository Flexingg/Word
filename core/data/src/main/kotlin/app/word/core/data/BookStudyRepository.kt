package app.word.core.data

import androidx.room.withTransaction
import app.word.core.database.user.BookBookmarkEntity
import app.word.core.database.user.BookProgressEntity
import app.word.core.database.user.BookStudyDao
import app.word.core.database.user.CrossLinkEntity
import app.word.core.database.user.UserDatabase
import app.word.core.model.CrossLink
import app.word.core.model.HighlightColor
import app.word.core.model.LinkEndpoint
import app.word.core.model.LinkEndpointKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class BookHighlight(
    val id: Long,
    val bookId: String,
    val section: Int,
    val blockStart: Int,
    val blockEnd: Int,
    val color: HighlightColor,
)

data class BookBookmark(
    val id: Long,
    val bookId: String,
    val section: Int,
    val block: Int,
    val label: String,
    val created: Long,
)

data class BookProgress(
    val bookId: String,
    val section: Int,
    val block: Int,
    val scrollOffset: Int,
    val readSections: Set<Int>,
    val updated: Long,
)

/**
 * Study state (paragraph highlights, bookmarks, reading position, and bidirectional cross-links) for imported books.
 * Intentionally separate from Bible [HabitRepository] / `sessions` / `chapter_progress` so reading imported books
 * does not affect the user's Bible reading streak or daily goal.
 */
@Singleton
class BookStudyRepository @Inject constructor(
    private val db: UserDatabase,
    private val dao: BookStudyDao,
) {
    fun observeHighlights(bookId: String): Flow<List<BookHighlight>> =
        dao.observeHighlights(bookId).map { rows ->
            rows.mapNotNull { r ->
                HighlightColor.fromId(r.color)?.let {
                    BookHighlight(r.id, r.bookId, r.section, r.blockStart, r.blockEnd, it)
                }
            }
        }

    fun observeAllHighlights(): Flow<List<BookHighlight>> =
        dao.observeAllHighlights().map { rows ->
            rows.mapNotNull { r ->
                HighlightColor.fromId(r.color)?.let {
                    BookHighlight(r.id, r.bookId, r.section, r.blockStart, r.blockEnd, it)
                }
            }
        }

    fun observeSectionHighlights(bookId: String, section: Int): Flow<List<BookHighlight>> =
        dao.observeSectionHighlights(bookId, section).map { rows ->
            rows.mapNotNull { r ->
                HighlightColor.fromId(r.color)?.let {
                    BookHighlight(r.id, r.bookId, r.section, r.blockStart, r.blockEnd, it)
                }
            }
        }

    suspend fun setHighlight(bookId: String, section: Int, blocks: Collection<Int>, color: HighlightColor?) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (run in blockRuns(blocks)) {
                dao.applyHighlightColor(bookId, section, run.first, run.last, color?.id, now)
            }
        }
    }

    fun observeBookmarks(bookId: String): Flow<List<BookBookmark>> =
        dao.observeBookmarks(bookId).map { rows -> rows.map { it.toModel() } }

    fun observeSectionBookmarks(bookId: String, section: Int): Flow<List<BookBookmark>> =
        dao.observeSectionBookmarks(bookId, section).map { rows -> rows.map { it.toModel() } }

    suspend fun toggleBookmark(bookId: String, section: Int, block: Int): Boolean =
        dao.toggleBookmark(bookId, section, block, System.currentTimeMillis())

    suspend fun setBookmarkLabel(bookId: String, section: Int, block: Int, label: String) =
        dao.setBookmarkLabel(bookId, section, block, label.trim())

    fun observeAllProgress(): Flow<List<BookProgress>> =
        dao.observeAllProgress().map { rows -> rows.map { it.toModel() } }

    fun observeProgress(bookId: String): Flow<BookProgress?> =
        dao.observeProgress(bookId).map { it?.toModel() }

    suspend fun savePosition(
        bookId: String,
        section: Int,
        block: Int,
        scrollOffset: Int = 0,
        markSectionRead: Boolean = true,
    ) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val prev = dao.getProgress(bookId)
            val read = parseReadSections(prev?.readSections.orEmpty()).toMutableSet()
            if (markSectionRead) read += section
            dao.upsertProgress(
                BookProgressEntity(
                    bookId = bookId,
                    section = section,
                    block = block,
                    scrollOffset = scrollOffset,
                    readSections = formatReadSections(read),
                    updated = now,
                ),
            )
        }
    }

    fun observeLinksForBible(verseStart: Int, verseEnd: Int = verseStart): Flow<List<CrossLink>> =
        dao.observeLinksForBible(minOf(verseStart, verseEnd), maxOf(verseStart, verseEnd))
            .map { rows -> rows.map { it.toModel() } }

    fun observeLinksForBookSection(bookId: String, section: Int): Flow<List<CrossLink>> =
        dao.observeLinksForBookSection(bookId, section).map { rows -> rows.map { it.toModel() } }

    fun observeLinksForBook(bookId: String): Flow<List<CrossLink>> =
        dao.observeLinksForBook(bookId).map { rows -> rows.map { it.toModel() } }

    suspend fun createCrossLink(
        source: LinkEndpoint,
        target: LinkEndpoint,
        sourceLabel: String = "",
        targetLabel: String = "",
        note: String = "",
    ): CrossLink {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val entity = CrossLinkEntity(
            id = id,
            sourceKind = source.kind.id,
            sourceBookId = source.bookId,
            sourceSection = source.section,
            sourceStart = source.start,
            sourceEnd = source.end,
            targetKind = target.kind.id,
            targetBookId = target.bookId,
            targetSection = target.section,
            targetStart = target.start,
            targetEnd = target.end,
            sourceLabel = sourceLabel.trim().take(200),
            targetLabel = targetLabel.trim().take(200),
            note = note.trim().take(500),
            created = now,
            updated = now,
        )
        dao.upsertCrossLink(entity)
        return entity.toModel()
    }

    suspend fun deleteCrossLink(id: String) = dao.deleteCrossLink(id)

    companion object {
        fun blockRuns(blocks: Collection<Int>): List<IntRange> {
            val sorted = blocks.filter { it >= 1 }.distinct().sorted()
            if (sorted.isEmpty()) return emptyList()
            val out = ArrayList<IntRange>()
            var start = sorted[0]
            var prev = start
            for (b in sorted.drop(1)) {
                if (b == prev + 1) prev = b else { out += start..prev; start = b; prev = b }
            }
            out += start..prev
            return out
        }

        fun parseReadSections(raw: String): Set<Int> =
            raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it >= 0 }.toSet()

        fun formatReadSections(sections: Set<Int>): String =
            sections.filter { it >= 0 }.distinct().sorted().joinToString(",")
    }
}

private fun BookBookmarkEntity.toModel() = BookBookmark(id, bookId, section, block, label, created)

private fun BookProgressEntity.toModel() = BookProgress(
    bookId = bookId,
    section = section,
    block = block,
    scrollOffset = scrollOffset,
    readSections = BookStudyRepository.parseReadSections(readSections),
    updated = updated,
)

private fun CrossLinkEntity.toModel() = CrossLink(
    id = id,
    source = LinkEndpoint(LinkEndpointKind.fromId(sourceKind), sourceBookId, sourceSection, sourceStart, sourceEnd),
    target = LinkEndpoint(LinkEndpointKind.fromId(targetKind), targetBookId, targetSection, targetStart, targetEnd),
    sourceLabel = sourceLabel,
    targetLabel = targetLabel,
    note = note,
    created = created,
    updated = updated,
)
