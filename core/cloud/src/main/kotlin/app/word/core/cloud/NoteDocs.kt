package app.word.core.cloud

import app.word.core.data.cloud.SyncNote

/**
 * A note as a Firestore document. Documents come from the cloud, so reading one is strict: anything missing or of the
 * wrong type makes the whole document unusable (null) rather than half-applied.
 */
object NoteDocs {
    const val ID = "id"
    const val KIND = "kind"
    const val TITLE = "title"
    const val BODY = "body"
    const val ANCHOR_START = "aStart"
    const val ANCHOR_END = "aEnd"
    const val TAGS = "tags"
    const val CREATED = "created"
    const val UPDATED = "updated"
    const val DELETED = "deleted"
    const val DAY = "day"
    const val PLAN_ID = "planId"
    const val PLAN_DAY = "planDay"

    fun toMap(n: SyncNote): Map<String, Any?> = mapOf(
        ID to n.id,
        KIND to n.kind,
        TITLE to n.title,
        BODY to n.body,
        ANCHOR_START to n.anchorStart,
        ANCHOR_END to n.anchorEnd,
        TAGS to n.tags,
        CREATED to n.created,
        UPDATED to n.updated,
        DELETED to n.deleted,
        DAY to n.day,
        PLAN_ID to n.planId,
        PLAN_DAY to n.planDay,
    )

    /** [documentId] is the document's name, which is the note's id; a document that says otherwise is ignored. */
    fun fromMap(data: Map<String, Any?>?, documentId: String): SyncNote? {
        if (data == null) return null
        val id = data[ID] as? String ?: documentId
        if (id != documentId || id.isBlank()) return null
        val updated = (data[UPDATED] as? Number)?.toLong() ?: return null
        val created = (data[CREATED] as? Number)?.toLong() ?: return null
        val tagsRaw = data[TAGS]
        val tags = when (tagsRaw) {
            null -> emptyList()
            is List<*> -> tagsRaw.map { it as? String ?: return null }
            else -> return null
        }
        return SyncNote(
            id = id,
            kind = data[KIND] as? String ?: return null,
            title = data[TITLE] as? String ?: "",
            body = data[BODY] as? String ?: "",
            anchorStart = (data[ANCHOR_START] as? Number)?.toInt(),
            anchorEnd = (data[ANCHOR_END] as? Number)?.toInt(),
            tags = tags,
            created = created,
            updated = updated,
            deleted = data[DELETED] as? Boolean ?: false,
            day = data[DAY] as? String,
            planId = data[PLAN_ID] as? String,
            planDay = (data[PLAN_DAY] as? Number)?.toInt(),
        )
    }
}
