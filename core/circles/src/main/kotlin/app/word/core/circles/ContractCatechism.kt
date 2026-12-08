package app.word.core.circles

import app.word.core.data.CatechismContent
import app.word.core.data.CatechismItem
import app.word.core.model.catechism.CatechismCaps

/** Mapping for docs/catechism.md: `circles/{cid}/catechisms/{catId}`, the circle doc's `catechismOfWeek`. */
object ContractCatechism {
    private fun long(v: Any?) = Contract.longOf(v)

    /** The `items` list of a doc: at most 500 maps `{id, n, q, a}`, trimmed to the caps. */
    fun itemsToList(items: List<CatechismItem>): List<Map<String, Any?>> = items.take(CatechismCaps.ITEMS).map {
        mapOf("id" to it.id, "n" to it.number, "q" to it.question.trim().take(CatechismCaps.QUESTION), "a" to it.answerMd.trim().take(CatechismCaps.ANSWER))
    }

    /** A first publish: rev 1, by [uid]. */
    fun newCatechism(content: CatechismContent, uid: String, name: String): Map<String, Any?> = mapOf(
        "title" to Contract.trim(content.title, CatechismCaps.TITLE),
        "description" to Contract.trim(content.description, CatechismCaps.DESCRIPTION),
        "items" to itemsToList(content.items),
        "rev" to 1,
        "publishedBy" to uid,
        "publishedByName" to Contract.trim(name, Caps.DISPLAY_NAME),
        "created" to ServerTime,
        "updated" to ServerTime,
    )

    /** An update of the publisher's doc: new content and `rev` = [rev] (one more than the doc had). */
    fun catechismUpdate(content: CatechismContent, rev: Int): Map<String, Any?> = mapOf(
        "title" to Contract.trim(content.title, CatechismCaps.TITLE),
        "description" to Contract.trim(content.description, CatechismCaps.DESCRIPTION),
        "items" to itemsToList(content.items),
        "rev" to rev,
        "updated" to ServerTime,
    )

    fun catechismFromMap(id: String, m: Map<String, Any?>) = CircleCatechism(
        id = id,
        title = m["title"] as? String ?: "",
        description = m["description"] as? String ?: "",
        items = itemsFromList(m["items"]),
        rev = (long(m["rev"]) ?: 1L).toInt(),
        publishedBy = m["publishedBy"] as? String ?: "",
        publishedByName = m["publishedByName"] as? String ?: "",
        created = long(m["created"]),
        updated = long(m["updated"]),
    )

    fun itemsFromList(v: Any?): List<CatechismItem> = (v as? List<*>).orEmpty().mapIndexedNotNull { i, raw ->
        val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
        val id = m["id"] as? String ?: return@mapIndexedNotNull null
        CatechismItem(id, (long(m["n"]) ?: (i + 1).toLong()).toInt(), m["q"] as? String ?: "", m["a"] as? String ?: "")
    }

    /** The write that sets the question of the week (a snapshot of the question). */
    fun ofWeekWrite(uid: String, catechismId: String, item: CatechismItem): Map<String, Any?> = mapOf(
        "catechismOfWeek" to mapOf(
            "catechismId" to catechismId, "itemId" to item.id, "n" to item.number,
            "q" to item.question.trim().take(CatechismCaps.QUESTION), "setBy" to uid, "at" to ServerTime,
        ),
        "updated" to ServerTime,
    )

    fun ofWeekFromMap(v: Any?): CatechismOfWeek? {
        val m = v as? Map<*, *> ?: return null
        val cat = m["catechismId"] as? String ?: return null
        val item = m["itemId"] as? String ?: return null
        return CatechismOfWeek(cat, item, (long(m["n"]) ?: 0L).toInt(), m["q"] as? String ?: "", m["setBy"] as? String ?: "", long(m["at"]))
    }

    /** Whether a circle catechism is newer than the user's copy (the "Catechism updated, apply?" prompt). */
    fun updateAvailable(circle: CircleCatechism, sourceRev: Int?): Boolean = sourceRev != null && circle.rev > sourceRev
}
