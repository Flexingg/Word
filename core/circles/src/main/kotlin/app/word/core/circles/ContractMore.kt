package app.word.core.circles

/** Round-two mapping (notes, studies, plans, highlights layer, follow-me, verse of the week, shared verses). */
object ContractMore {
    private fun long(v: Any?) = Contract.longOf(v)
    private fun trim(s: String?, cap: Int) = Contract.trim(s, cap)

    // ----- notes ------------------------------------------------------------------------------------------------

    /** A new note starts at rev 0 (the rules accept 0 or 1 on create). */
    fun newNote(title: String, kind: String, uid: String, body: String = "", studyId: String? = null, passage: VerseRange? = null, day: String? = null): Map<String, Any?> = buildMap {
        put("title", trim(title, 200))
        put("body", body.take(200_000))
        put("rev", 0)
        put("updatedBy", uid)
        put("kind", kind)
        if (studyId != null) put("studyId", studyId)
        if (passage != null) put("passage", mapOf("start" to passage.start, "end" to passage.end))
        if (day != null) put("day", day)
        put("created", ServerTime)
        put("updated", ServerTime)
    }

    /** The fields of a save: body, the new rev, who wrote it and `updated` (the rules' `changedKeys` list). */
    fun noteSave(body: String, rev: Int, uid: String, title: String?): Map<String, Any?> = buildMap {
        put("body", body.take(200_000))
        put("rev", rev)
        put("updatedBy", uid)
        if (title != null) put("title", trim(title, 200))
        put("updated", ServerTime)
    }

    fun noteFromMap(id: String, m: Map<String, Any?>) = CircleNote(
        id = id,
        title = m["title"] as? String ?: "",
        body = m["body"] as? String ?: "",
        rev = (long(m["rev"]) ?: 0L).toInt(),
        updatedBy = m["updatedBy"] as? String ?: "",
        kind = m["kind"] as? String ?: NoteKinds.NOTE,
        studyId = m["studyId"] as? String,
        passage = range(m["passage"]),
        day = m["day"] as? String,
        created = long(m["created"]),
        updated = long(m["updated"]),
    )

    fun presenceToMap(name: String, editing: Boolean): Map<String, Any?> =
        mapOf("name" to trim(name, 60), "editing" to editing, "at" to ServerTime)

    fun presenceFromMap(uid: String, m: Map<String, Any?>) =
        Presence(uid, m["name"] as? String ?: "", m["editing"] as? Boolean ?: false, long(m["at"]))

    // ----- studies ----------------------------------------------------------------------------------------------

    const val MAX_SCHEDULE = 200

    fun scheduleToList(items: List<StudyItem>): List<Map<String, Any?>> = items.take(MAX_SCHEDULE).map {
        buildMap {
            put("start", it.range.start); put("end", it.range.end); put("label", it.label.take(80))
            if (it.week != null) put("week", it.week)
        }
    }

    fun newStudy(title: String, description: String, schedule: List<StudyItem>, uid: String): Map<String, Any?> = mapOf(
        "title" to trim(title, 120), "description" to trim(description, 2000), "schedule" to scheduleToList(schedule),
        "current" to 0, "createdBy" to uid, "created" to ServerTime, "updated" to ServerTime,
    )

    fun studyEdit(title: String, description: String, schedule: List<StudyItem>, current: Int): Map<String, Any?> = mapOf(
        "title" to trim(title, 120), "description" to trim(description, 2000), "schedule" to scheduleToList(schedule),
        "current" to (if (schedule.isEmpty()) 0 else current.coerceIn(0, minOf(schedule.size, MAX_SCHEDULE) - 1)), "updated" to ServerTime,
    )

    fun studyCurrent(current: Int): Map<String, Any?> = mapOf("current" to current, "updated" to ServerTime)

    /** `follow` as the leader writes it (the rules need `uid == me`, `at == request.time`). */
    fun followWrite(uid: String, name: String, range: VerseRange, verse: Int?): Map<String, Any?> = mapOf(
        "follow" to buildMap {
            put("uid", uid); put("name", trim(name, 60)); put("start", range.start); put("end", range.end)
            if (verse != null) put("verse", verse)
            put("at", ServerTime)
        },
        "updated" to ServerTime,
    )

    fun followClear(): Map<String, Any?> = mapOf("follow" to null, "updated" to ServerTime)

    fun studyFromMap(id: String, m: Map<String, Any?>): Study {
        val schedule = (m["schedule"] as? List<*>).orEmpty().mapNotNull { raw ->
            val r = raw as? Map<*, *> ?: return@mapNotNull null
            val a = long(r["start"]); val b = long(r["end"])
            if (a == null || b == null) null
            else StudyItem(VerseRange(a.toInt(), b.toInt()), r["label"] as? String ?: "", long(r["week"])?.toInt())
        }
        val f = m["follow"] as? Map<*, *>
        val fa = long(f?.get("start")); val fb = long(f?.get("end"))
        val follow = if (f != null && f["uid"] is String && fa != null && fb != null)
            FollowState(f["uid"] as String, f["name"] as? String ?: "", VerseRange(fa.toInt(), fb.toInt()), long(f["verse"])?.toInt(), long(f["at"]))
        else null
        return Study(
            id, m["title"] as? String ?: "", m["description"] as? String ?: "", schedule,
            (long(m["current"]) ?: 0L).toInt().coerceIn(0, maxOf(0, schedule.size - 1)),
            follow, m["createdBy"] as? String ?: "", long(m["created"]), long(m["updated"]),
        )
    }

    fun newQuestion(text: String, index: Int, uid: String, name: String, order: Double): Map<String, Any?> = mapOf(
        "text" to trim(text, 1000), "index" to index, "author" to uid, "authorName" to trim(name, 60), "order" to order, "created" to ServerTime,
    )

    fun questionFromMap(id: String, m: Map<String, Any?>) = Question(
        id, m["text"] as? String ?: "", (long(m["index"]) ?: 0L).toInt(), m["author"] as? String ?: "", m["authorName"] as? String ?: "",
        (m["order"] as? Number)?.toDouble() ?: 0.0, long(m["created"]),
    )

    /** Moving a question changes only `order`, the one field the rules let any member change. */
    fun questionOrder(order: Double): Map<String, Any?> = mapOf("order" to order)

    fun newAnswer(text: String, uid: String, name: String): Map<String, Any?> = mapOf(
        "text" to trim(text, 4000), "author" to uid, "authorName" to trim(name, 60), "created" to ServerTime, "updated" to ServerTime,
    )

    fun answerEdit(text: String, name: String): Map<String, Any?> = mapOf("text" to trim(text, 4000), "authorName" to trim(name, 60), "updated" to ServerTime)

    fun answerFromMap(id: String, m: Map<String, Any?>) =
        Answer(id, m["text"] as? String ?: "", m["author"] as? String ?: "", m["authorName"] as? String ?: "", long(m["created"]), long(m["updated"]))

    // ----- plans together ---------------------------------------------------------------------------------------

    fun newPlan(planRef: String, name: String, days: List<String>, startDate: String, uid: String): Map<String, Any?> = mapOf(
        "planRef" to planRef.take(200), "name" to trim(name, 120), "days" to days.take(1000), "startDate" to startDate,
        "progress" to emptyMap<String, Any?>(), "createdBy" to uid, "created" to ServerTime, "updated" to ServerTime,
    )

    /** My own progress key only (`progress.<me>`), with the `updated` the rules require inside the entry. */
    fun planProgress(uid: String, day: Int): Map<String, Any?> = mapOf(
        "progress.$uid" to mapOf("day" to day, "updated" to ServerTime),
        "updated" to ServerTime,
    )

    fun planFromMap(id: String, m: Map<String, Any?>): CirclePlan {
        val progress = (m["progress"] as? Map<*, *>).orEmpty().entries.mapNotNull { (k, v) ->
            val day = long((v as? Map<*, *>)?.get("day"))
            if (k is String && day != null) k to day.toInt() else null
        }.toMap()
        return CirclePlan(
            id, m["planRef"] as? String ?: "", m["name"] as? String ?: "", Contract.stringsOf(m["days"]),
            m["startDate"] as? String ?: "", progress, m["createdBy"] as? String ?: "",
        )
    }

    fun newReflection(day: Int, text: String, uid: String, name: String): Map<String, Any?> = mapOf(
        "day" to day, "text" to trim(text, 2000), "author" to uid, "authorName" to trim(name, 60), "created" to ServerTime,
    )

    fun reflectionEdit(text: String, name: String): Map<String, Any?> = mapOf("text" to trim(text, 2000), "authorName" to trim(name, 60))

    fun reflectionFromMap(id: String, m: Map<String, Any?>) =
        Reflection(id, (long(m["day"]) ?: 0L).toInt(), m["text"] as? String ?: "", m["author"] as? String ?: "", m["authorName"] as? String ?: "", long(m["created"]))

    // ----- highlights layer -------------------------------------------------------------------------------------

    fun layerToMap(items: Map<String, String>, margin: Map<String, String>): Map<String, Any?> =
        mapOf("items" to items, "margin" to margin, "updated" to ServerTime)

    fun layerFromMap(uid: String, m: Map<String, Any?>): MemberLayer {
        fun strMap(v: Any?) = (v as? Map<*, *>).orEmpty().entries.mapNotNull { (k, x) -> if (k is String && x is String) k to x else null }.toMap()
        return MemberLayer(uid, strMap(m["items"]), strMap(m["margin"]), long(m["updated"]))
    }

    // ----- verse sharing and verse of the week ------------------------------------------------------------------

    fun verseActivity(uid: String, name: String, range: VerseRange, comment: String, summary: String): Map<String, Any?> =
        Contract.activityToMap(ActivityType.VERSE, uid, name, null, summary) + ("verse" to mapOf("start" to range.start, "end" to range.end, "comment" to trim(comment, 500)))

    fun verseOfWeekWrite(uid: String, range: VerseRange): Map<String, Any?> = mapOf(
        "verseOfWeek" to mapOf("start" to range.start, "end" to range.end, "setBy" to uid, "at" to ServerTime),
        "updated" to ServerTime,
    )

    private fun range(v: Any?): VerseRange? {
        val m = v as? Map<*, *> ?: return null
        val a = long(m["start"]); val b = long(m["end"])
        return if (a != null && b != null) VerseRange(a.toInt(), b.toInt()) else null
    }
}
