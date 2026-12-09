package app.word.core.circles

/**
 * Placeholders in the maps this file builds, turned into Firestore `FieldValue`s by the play implementation. Keeping
 * them as plain markers keeps this module free of Firebase and lets the mapping be unit tested on the JVM.
 */
object ServerTime { override fun toString() = "ServerTime" }
data class Increment(val by: Long)
data class ArrayUnion(val values: List<Any>)
data class ArrayRemove(val values: List<Any>)

/** Mapping between the data classes and the Firestore field maps of docs/circles-schema.md. */
object Contract {
    fun trim(s: String?, cap: Int): String = (s ?: "").trim().take(cap)
    fun trimOrNull(s: String?, cap: Int): String? = s?.trim()?.takeIf { it.isNotEmpty() }?.take(cap)

    // ----- circle -----------------------------------------------------------------------------------------------

    fun newCircle(name: String, kind: CircleKind, uid: String): Map<String, Any?> = mapOf(
        "name" to trim(name, Caps.CIRCLE_NAME),
        "kind" to kind.wire,
        "owners" to listOf(uid),
        "members" to listOf(uid),
        "created" to ServerTime,
        "updated" to ServerTime,
    )

    fun circleFromMap(id: String, m: Map<String, Any?>) = Circle(
        id = id,
        name = m["name"] as? String ?: "",
        kind = CircleKind.of(m["kind"] as? String),
        owners = strings(m["owners"]),
        members = strings(m["members"]),
        created = long(m["created"]),
        updated = long(m["updated"]),
        verseOfWeek = (m["verseOfWeek"] as? Map<*, *>)?.let { v ->
            val a = long(v["start"]); val b = long(v["end"])
            if (a == null || b == null) null else VerseOfWeek(VerseRange(a.toInt(), b.toInt()), v["setBy"] as? String ?: "", long(v["at"]))
        },
        catechismOfWeek = ContractCatechism.ofWeekFromMap(m["catechismOfWeek"]),
    )

    // ----- members ----------------------------------------------------------------------------------------------

    fun sharesToMap(s: Shares): Map<String, Any?> = mapOf("progress" to s.progress, "highlights" to s.highlights, "memory" to s.memory)

    fun sharesFromMap(m: Any?): Shares {
        val map = (m as? Map<*, *>) ?: return Shares()
        return Shares(
            progress = map["progress"] as? Boolean ?: true,
            highlights = map["highlights"] as? Boolean ?: false,
            memory = map["memory"] as? Boolean ?: false,
        )
    }

    /** The member doc written on create and on join; [token] is null for the creator. */
    fun memberToMap(m: Member): Map<String, Any?> = buildMap {
        put("displayName", trim(m.displayName, Caps.DISPLAY_NAME))
        put("photoUrl", m.photoUrl?.take(500))
        put("shares", sharesToMap(m.shares))
        put("joined", ServerTime)
        if (m.token != null) put("token", m.token)
    }

    fun memberFromMap(uid: String, m: Map<String, Any?>) = Member(
        uid = uid,
        displayName = m["displayName"] as? String ?: "",
        photoUrl = m["photoUrl"] as? String,
        shares = sharesFromMap(m["shares"]),
        joined = long(m["joined"]),
        token = m["token"] as? String,
    )

    // ----- invites ----------------------------------------------------------------------------------------------

    /** Days are clamped to 1..30 (the rules cap an invite at 30 days ahead; the default is 7). */
    fun clampInviteDays(days: Int) = days.coerceIn(1, Caps.MAX_INVITE_DAYS)

    fun inviteToMap(createdBy: String, expiresMs: Long, circleName: String, inviterName: String): Map<String, Any?> = mapOf(
        "createdBy" to createdBy,
        "expires" to expiresMs,
        "created" to ServerTime,
        "circleName" to trim(circleName, Caps.CIRCLE_NAME),
        "inviterName" to trim(inviterName, Caps.DISPLAY_NAME),
    )

    fun inviteFromMap(token: String, m: Map<String, Any?>) = Invite(
        token = token,
        createdBy = m["createdBy"] as? String ?: "",
        expires = long(m["expires"]),
        created = long(m["created"]),
        circleName = m["circleName"] as? String ?: "",
        inviterName = m["inviterName"] as? String ?: "",
    )

    /** The circle-doc update of the join batch; together with `members/{me}` (with `token`) it is the whole join. */
    fun joinCircleUpdate(uid: String, token: String): Map<String, Any?> = mapOf(
        "members" to ArrayUnion(listOf(uid)),
        "lastJoin" to mapOf("uid" to uid, "token" to token),
        "updated" to ServerTime,
    )

    // ----- progress ---------------------------------------------------------------------------------------------

    fun progressToMap(p: ProgressSummary): Map<String, Any?> = buildMap {
        put("streak", p.streak)
        put("todayDone", p.todayDone)
        put("todayLabel", p.todayLabel.take(Caps.TODAY_LABEL))
        put("planName", p.planName?.take(Caps.PLAN_NAME))
        put("planDay", p.planDay)
        // Only while the member shares their memory work with this circle: circle catechism id to memorized item count.
        if (p.catechisms != null) put("catechisms", p.catechisms.mapValues { it.value.coerceAtLeast(0) })
        put("updated", ServerTime)
    }

    fun progressFromMap(uid: String, m: Map<String, Any?>) = MemberProgress(
        uid = uid,
        streak = (long(m["streak"]) ?: 0L).toInt(),
        todayDone = m["todayDone"] as? Boolean ?: false,
        todayLabel = m["todayLabel"] as? String ?: "",
        planName = m["planName"] as? String,
        planDay = long(m["planDay"])?.toInt(),
        updated = long(m["updated"]),
        catechisms = (m["catechisms"] as? Map<*, *>)?.entries?.mapNotNull { (k, v) -> if (k is String && v is Number) k to v.toInt() else null }?.toMap().orEmpty(),
    )

    // ----- prayers ----------------------------------------------------------------------------------------------

    fun newPrayer(text: String, forWhom: String?, uid: String, authorName: String, isPrivate: Boolean, sourceId: String?): Map<String, Any?> = buildMap {
        put("text", trim(text, Caps.PRAYER_TEXT))
        put("forWhom", trimOrNull(forWhom, Caps.FOR_WHOM))
        put("author", uid)
        put("authorName", trim(authorName, Caps.DISPLAY_NAME))
        put("private", isPrivate)
        put("answered", null)
        put("praise", null)
        put("prayedBy", emptyMap<String, String>())
        put("prayedCount", 0)
        if (sourceId != null) put("sourceId", sourceId)
        put("created", ServerTime)
        put("updated", ServerTime)
    }

    /** An author edit of the text; the contract lets only the author change `text` and `forWhom`. */
    fun prayerEdit(text: String, forWhom: String?): Map<String, Any?> = mapOf(
        "text" to trim(text, Caps.PRAYER_TEXT),
        "forWhom" to trimOrNull(forWhom, Caps.FOR_WHOM),
        "updated" to ServerTime,
    )

    /** Any member may mark a prayer answered; `answered`, `praise` and `updated` change. */
    fun prayerAnswered(praise: String?): Map<String, Any?> = mapOf(
        "answered" to ServerTime,
        "praise" to trimOrNull(praise, Caps.PRAISE),
        "updated" to ServerTime,
    )

    /** "I prayed": the member's own `prayedBy` key, `increment(1)` and `updated`. Keys are field paths. */
    fun prayerPrayed(uid: String, day: String): Map<String, Any?> = mapOf(
        "prayedBy.$uid" to day,
        "prayedCount" to Increment(1),
        "updated" to ServerTime,
    )

    fun prayerFromMap(id: String, m: Map<String, Any?>): CirclePrayer {
        val by = (m["prayedBy"] as? Map<*, *>)?.entries?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }?.toMap().orEmpty()
        return CirclePrayer(
            id = id,
            text = m["text"] as? String ?: "",
            forWhom = m["forWhom"] as? String,
            author = m["author"] as? String ?: "",
            authorName = m["authorName"] as? String ?: "",
            isPrivate = m["private"] as? Boolean ?: false,
            answered = long(m["answered"]),
            praise = m["praise"] as? String,
            prayedBy = by,
            prayedCount = (long(m["prayedCount"]) ?: by.size.toLong()).toInt(),
            sourceId = m["sourceId"] as? String,
            created = long(m["created"]),
            updated = long(m["updated"]),
        )
    }

    fun prayerUpdateToMap(text: String, uid: String, authorName: String): Map<String, Any?> = mapOf(
        "text" to trim(text, Caps.UPDATE_TEXT),
        "author" to uid,
        "authorName" to trim(authorName, Caps.DISPLAY_NAME),
        "created" to ServerTime,
    )

    fun prayerUpdateFromMap(id: String, m: Map<String, Any?>) = PrayerUpdate(
        id = id,
        text = m["text"] as? String ?: "",
        author = m["author"] as? String ?: "",
        authorName = m["authorName"] as? String ?: "",
        created = long(m["created"]),
    )

    // ----- activity ---------------------------------------------------------------------------------------------

    fun activityToMap(type: ActivityType, uid: String, name: String, ref: String?, summary: String): Map<String, Any?> = buildMap {
        put("type", type.wire)
        put("uid", uid)
        put("name", trim(name, Caps.DISPLAY_NAME))
        if (ref != null) put("ref", ref)
        put("summary", trim(summary, Caps.SUMMARY))
        put("reactions", emptyMap<String, String>())
        put("at", ServerTime)
    }

    fun activityFromMap(circleId: String, id: String, m: Map<String, Any?>): Activity {
        val reactions = (m["reactions"] as? Map<*, *>)?.entries
            ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }?.toMap().orEmpty()
        return Activity(
            id = id, circleId = circleId,
            type = ActivityType.of(m["type"] as? String),
            uid = m["uid"] as? String ?: "",
            name = m["name"] as? String ?: "",
            ref = m["ref"] as? String,
            summary = m["summary"] as? String ?: "",
            reactions = reactions,
            at = long(m["at"]),
            verse = (m["verse"] as? Map<*, *>)?.let { v ->
                val a = long(v["start"]); val b = long(v["end"])
                if (a == null || b == null) null else SharedVerse(VerseRange(a.toInt(), b.toInt()), v["comment"] as? String ?: "")
            },
            bookQuote = ContractMore.bookQuoteFromMap(m["bookQuote"]),
        )
    }

    // ----- helpers ----------------------------------------------------------------------------------------------

    internal fun longOf(v: Any?): Long? = long(v)
    internal fun stringsOf(v: Any?): List<String> = strings(v)

    private fun strings(v: Any?): List<String> = (v as? List<*>)?.filterIsInstance<String>().orEmpty()

    private fun long(v: Any?): Long? = (v as? Number)?.toLong()
}
