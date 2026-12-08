package app.word.core.data

import app.word.core.database.user.CatechismDao
import app.word.core.database.user.CatechismEntity
import app.word.core.database.user.CatechismItemEntity
import app.word.core.database.user.CatechismWithItems
import app.word.core.database.user.MemoryCardEntity
import app.word.core.database.user.MemoryDao
import app.word.core.model.catechism.CatechismCaps
import app.word.core.model.catechism.CatechismItemDraft
import app.word.core.model.catechism.CatechismMarkdown
import app.word.core.model.memory.ReviewRating
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** One question of a catechism. [id] is stable across edits; the memory card and the cloud doc refer to it. */
data class CatechismItem(val id: String, val number: Int, val question: String, val answerMd: String)

/** A catechism with its items in order. [sourceCircle]/[sourceId]/[sourceRev] say which circle catechism this is a copy of. */
data class Catechism(
    val id: String,
    val title: String,
    val description: String,
    val items: List<CatechismItem>,
    val sourceCircle: String?,
    val sourceId: String?,
    val sourceRev: Int?,
    val created: Long,
    val updated: Long,
) {
    val fromCircle: Boolean get() = sourceCircle != null && sourceId != null
    fun item(itemId: String?): CatechismItem? = items.firstOrNull { it.id == itemId }
    fun drafts(): List<CatechismItemDraft> = items.map { CatechismItemDraft(it.number, it.question, it.answerMd) }
}

/** The content of a catechism without its local bookkeeping: what is published to a circle, or copied from one. */
data class CatechismContent(val title: String, val description: String, val items: List<CatechismItem>)

/** What a Markdown import did. [found] is how many items the file had (0 means it was not a catechism). */
data class CatechismImportResult(
    val catechismId: String?,
    val found: Int,
    val added: Int,
    val updated: Int,
    val created: Boolean,
) {
    val unchanged: Int get() = found - added - updated
}

/** How many cards of a catechism are memorized (review state, stability of 21 days or more) out of how many items. */
data class CatechismProgress(val memorized: Int, val withCards: Int, val items: Int)

/**
 * Catechisms: writing them, importing and exporting their Markdown, memorizing them through [MemoryRepository]'s cards,
 * and the local half of sharing with a circle (copying one in, applying an update, remembering where a copy came from).
 * Nothing here touches the network; sync and circles read the same tables.
 */
@Singleton
class CatechismRepository @Inject constructor(
    private val dao: CatechismDao,
    private val memoryDao: MemoryDao,
    private val memory: MemoryRepository,
) {
    /** Live catechisms, by title. */
    val catechisms: Flow<List<Catechism>> = dao.observeAll().map { l -> l.map { it.toModel() } }

    fun observe(id: String): Flow<Catechism?> = dao.observe(id).map { it?.takeIf { c -> !c.catechism.deleted }?.toModel() }

    suspend fun get(id: String): Catechism? = dao.get(id)?.takeIf { !it.catechism.deleted }?.toModel()

    /** The live copy of circle catechism [sourceId] of [circle], if the user has learned it. */
    suspend fun bySource(circle: String, sourceId: String): Catechism? = dao.bySource(circle, sourceId)?.toModel()

    // ----- writing ----------------------------------------------------------------------------------------------

    suspend fun create(title: String, description: String = "", now: Long = System.currentTimeMillis()): String {
        val id = UUID.randomUUID().toString()
        dao.save(CatechismEntity(id, title.clip(CatechismCaps.TITLE), description.clip(CatechismCaps.DESCRIPTION), created = now, updated = now), emptyList())
        return id
    }

    suspend fun update(id: String, title: String, description: String, now: Long = System.currentTimeMillis()) {
        val old = dao.get(id)?.catechism ?: return
        dao.updateCatechism(old.copy(title = title.clip(CatechismCaps.TITLE), description = description.clip(CatechismCaps.DESCRIPTION), updated = now))
    }

    /** Deletes the catechism (a soft delete, so the cloud learns of it) and its memory cards. */
    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        memoryDao.softDeleteCatechismCards(id, now)
        dao.softDelete(id, now)
    }

    /** The number a new item would get: one after the highest. */
    suspend fun nextNumber(catechismId: String): Int = (dao.get(catechismId)?.items?.maxOfOrNull { it.number } ?: 0) + 1

    /**
     * Adds an item, or with [itemId] edits one (keeping its memory card). Returns the item id, or null when the
     * catechism is gone or full ([CatechismCaps.ITEMS]).
     */
    suspend fun saveItem(catechismId: String, itemId: String?, number: Int, question: String, answerMd: String, now: Long = System.currentTimeMillis()): String? {
        val c = dao.get(catechismId)?.takeIf { !it.catechism.deleted } ?: return null
        val items = c.sortedItems.toMutableList()
        val id = itemId ?: UUID.randomUUID().toString()
        val entity = CatechismItemEntity(
            catechismId, id, number.coerceAtLeast(1), question.trim().clip(CatechismCaps.QUESTION), answerMd.trim().clip(CatechismCaps.ANSWER), 0,
        )
        val at = items.indexOfFirst { it.itemId == id }
        if (at >= 0) items[at] = entity else if (items.size >= CatechismCaps.ITEMS) return null else items += entity
        persist(c.catechism.copy(updated = now), items)
        return id
    }

    /** Removes an item and its memory card (the card's review history stays). */
    suspend fun deleteItem(catechismId: String, itemId: String, now: Long = System.currentTimeMillis()) {
        val c = dao.get(catechismId) ?: return
        memoryDao.softDeleteCatechismCard(catechismId, itemId, now)
        persist(c.catechism.copy(updated = now), c.sortedItems.filter { it.itemId != itemId })
    }

    /** Writes [items] ordered by number (ties keep their order) with positions filled in, and the catechism row. */
    private suspend fun persist(c: CatechismEntity, items: List<CatechismItemEntity>) {
        val ordered = items.sortedBy { it.number }.mapIndexed { i, it -> it.copy(catechismId = c.id, position = i) }
        dao.save(c, ordered)
    }

    // ----- Markdown ---------------------------------------------------------------------------------------------

    /**
     * Imports a catechism file. Into a new catechism by default; with [into] the items are matched by number: a changed
     * item is updated in place (its card keeps its review history), a new number is added, and items the file does
     * not mention are left alone. The title and description of an existing catechism are not touched. A file with no
     * items changes nothing and reports `found = 0`.
     */
    suspend fun importMarkdown(markdown: String, into: String? = null, fallbackTitle: String = "Imported catechism", now: Long = System.currentTimeMillis()): CatechismImportResult {
        val parsed = CatechismMarkdown.parse(markdown)
        if (parsed.items.isEmpty()) return CatechismImportResult(into, 0, 0, 0, created = false)
        val base = into?.let { dao.get(it) }?.takeIf { !it.catechism.deleted }
        val catechism = base?.catechism ?: CatechismEntity(
            UUID.randomUUID().toString(), parsed.title.ifBlank { fallbackTitle }.clip(CatechismCaps.TITLE),
            parsed.description.clip(CatechismCaps.DESCRIPTION), created = now, updated = now,
        )
        val byNumber = LinkedHashMap<Int, CatechismItemEntity>()
        base?.sortedItems?.forEach { byNumber[it.number] = it }
        var added = 0; var updated = 0
        for (d in parsed.items) {
            val q = d.question.trim().clip(CatechismCaps.QUESTION)
            val a = d.answer.trim().clip(CatechismCaps.ANSWER)
            val old = byNumber[d.number]
            when {
                old == null -> {
                    if (byNumber.size >= CatechismCaps.ITEMS) continue
                    byNumber[d.number] = CatechismItemEntity(catechism.id, UUID.randomUUID().toString(), d.number, q, a, 0)
                    added++
                }
                old.question != q || old.answerMd != a -> { byNumber[d.number] = old.copy(question = q, answerMd = a); updated++ }
            }
        }
        if (base != null && added == 0 && updated == 0) return CatechismImportResult(catechism.id, parsed.items.size, 0, 0, created = false)
        persist(catechism.copy(updated = now), byNumber.values.toList())
        return CatechismImportResult(catechism.id, parsed.items.size, added, updated, created = base == null)
    }

    suspend fun exportMarkdown(id: String): String? =
        get(id)?.let { CatechismMarkdown.export(it.title, it.description, it.drafts()) }

    // ----- memorizing -------------------------------------------------------------------------------------------

    /** Every live catechism card (any catechism). */
    fun allCards(): Flow<List<MemoryCard>> = memory.cards.map { l -> l.filter { it.isCatechism } }

    /** Live cards of one catechism, by item id. */
    fun cardsOf(catechismId: String): Flow<Map<String, MemoryCard>> =
        memory.cards.map { l -> l.filter { it.catechismId == catechismId }.associateBy { it.itemId.orEmpty() } }

    /** Makes a card for one item (a removed card comes back as a fresh one, keeping its history); false if it already had one. */
    suspend fun memorizeItem(catechismId: String, itemId: String, now: Long = System.currentTimeMillis()): AddMemoryResult? {
        if (get(catechismId)?.item(itemId) == null) return null
        val old = memoryDao.catechismCard(catechismId, itemId)
        if (old != null && !old.deleted) return AddMemoryResult.AlreadyThere(old.id)
        val fresh = MemoryCardEntity(
            old?.id ?: UUID.randomUUID().toString(), 0, 0, created = old?.created ?: now, updated = now, due = now,
            kind = MemoryCardEntity.KIND_CATECHISM, catechismId = catechismId, itemId = itemId,
        )
        if (old == null) memoryDao.insert(fresh) else memoryDao.update(fresh)
        return AddMemoryResult.Added(fresh.id)
    }

    /** "Memorize all": a card for every item that has none. Returns how many were made. */
    suspend fun memorizeAll(catechismId: String, now: Long = System.currentTimeMillis()): Int {
        val c = get(catechismId) ?: return 0
        return c.items.count { memorizeItem(catechismId, it.id, now) is AddMemoryResult.Added }
    }

    /** Stops memorizing one item (its card is removed, its history kept). */
    suspend fun forgetItem(catechismId: String, itemId: String, now: Long = System.currentTimeMillis()) =
        memoryDao.softDeleteCatechismCard(catechismId, itemId, now)

    /** The catechism and item a card is for, or null when either is gone. */
    suspend fun face(card: MemoryCard): Pair<Catechism, CatechismItem>? {
        val c = get(card.catechismId ?: return null) ?: return null
        return c.item(card.itemId)?.let { c to it }
    }

    fun progress(c: Catechism, cards: Map<String, MemoryCard>): CatechismProgress {
        val own = c.items.mapNotNull { cards[it.id] }
        return CatechismProgress(own.count { it.isMature }, own.size, c.items.size)
    }

    // ----- recite -----------------------------------------------------------------------------------------------

    /**
     * Records one answer of recite mode. A wrong answer is a Hard review of that item's card when the item has one;
     * a right answer changes nothing (the card is scheduled by the normal review). Returns true if a card was rated.
     */
    suspend fun rateRecite(catechismId: String, itemId: String, right: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        if (right) return false
        val entity = memoryDao.catechismCard(catechismId, itemId)?.takeIf { !it.deleted } ?: return false
        memory.review(entity.toModel(), ReviewRating.HARD, now)
        return true
    }

    // ----- circles (the local half) -----------------------------------------------------------------------------

    /**
     * "Learn this": copies a circle catechism in, remembering where it came from, and makes a card for every item.
     * The circle's item ids are kept, so a later update matches item for item. If the user already has the copy it
     * is returned unchanged.
     */
    suspend fun learnFromCircle(circle: String, sourceId: String, rev: Int, content: CatechismContent, now: Long = System.currentTimeMillis()): String {
        dao.bySource(circle, sourceId)?.let { return it.catechism.id }
        val id = UUID.randomUUID().toString()
        val entity = CatechismEntity(
            id, content.title.clip(CatechismCaps.TITLE), content.description.clip(CatechismCaps.DESCRIPTION), circle, sourceId, rev, now, now,
        )
        persist(entity, content.items.take(CatechismCaps.ITEMS).map { it.toEntity(id) })
        memorizeAll(id, now)
        return id
    }

    /**
     * Applies a newer circle revision to the local copy: items are matched by id, so changed ones keep their card and
     * history, new ones are added (with a card when the user was memorizing this catechism) and ones the circle removed
     * go, with their cards.
     */
    suspend fun applyCircleUpdate(localId: String, rev: Int, content: CatechismContent, now: Long = System.currentTimeMillis()) {
        val c = dao.get(localId)?.takeIf { !it.catechism.deleted } ?: return
        val incoming = content.items.take(CatechismCaps.ITEMS)
        val keep = incoming.map { it.id }.toSet()
        val hadCards = memoryDao.catechismCards(localId).any { !it.deleted }
        for (gone in c.items.filter { it.itemId !in keep }) memoryDao.softDeleteCatechismCard(localId, gone.itemId, now)
        persist(
            c.catechism.copy(title = content.title.clip(CatechismCaps.TITLE), description = content.description.clip(CatechismCaps.DESCRIPTION), sourceRev = rev, updated = now),
            incoming.map { it.toEntity(localId) },
        )
        if (hadCards) memorizeAll(localId, now)
    }

    /** Remembers that this catechism is circle [circle]'s [sourceId] at [rev]: set after publishing it, so it counts in the progress. */
    suspend fun setSource(localId: String, circle: String?, sourceId: String?, rev: Int?, now: Long = System.currentTimeMillis()) =
        dao.setSource(localId, circle, sourceId, rev, now)

    /** The content to publish for [localId]. */
    suspend fun content(localId: String): CatechismContent? = get(localId)?.let { CatechismContent(it.title, it.description, it.items) }

    /**
     * Memorized item counts by `(circle id, circle catechism id)` for every copy of a circle catechism: what the progress
     * doc shares while `shares.memory` is on. A catechism with no memorized card counts 0.
     */
    fun memorizedBySource(): Flow<Map<Pair<String, String>, Int>> =
        combine(catechisms, memory.cards) { list, cards ->
            val mature = cards.filter { it.isCatechism && it.isMature }.groupingBy { it.catechismId }.eachCount()
            list.filter { it.fromCircle }.associate { (it.sourceCircle!! to it.sourceId!!) to (mature[it.id] ?: 0) }
        }

    private fun CatechismWithItems.toModel() = Catechism(
        catechism.id, catechism.title, catechism.description, sortedItems.map { CatechismItem(it.itemId, it.number, it.question, it.answerMd) },
        catechism.sourceCircle, catechism.sourceId, catechism.sourceRev, catechism.created, catechism.updated,
    )

    private fun CatechismItem.toEntity(catechismId: String) =
        CatechismItemEntity(catechismId, id, number.coerceAtLeast(1), question.trim().clip(CatechismCaps.QUESTION), answerMd.trim().clip(CatechismCaps.ANSWER), 0)

    private fun String.clip(max: Int) = trim().take(max)
}
