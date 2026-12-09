package app.word.core.circles

/** Round-two mapping (notes, studies, plans, highlights layer, follow-me, verse of the week, shared verses). */
object ContractMore {
    private fun long(v: Any?) = Contract.longOf(v)
    private fun trim(s: String?, cap: Int) = Contract.trim(s, cap)

    // ----- notes ------------------------------------------------------------------------------------------------

    fun bookRefToMap(r: BookRef): Map<String, Any?> = buildMap {
        put("bookId", trim(r.bookId, 128))
        put("bookTitle", trim(r.bookTitle, 200))
        put("section", r.section.coerceAtLeast(0))
        put("sectionTitle", trim(r.sectionTitle, 200))
        put("start", r.start.coerceAtLeast(0))
        put("end", r.end.coerceAtLeast(r.start.coerceAtLeast(0)))
        val q = Contract.trimOrNull(r.quote, 500)
        if (q != null) put("quote", q)
    }

    fun bookRefFromMap(v: Any?): BookRef? {
        val m = v as? Map<*, *> ?: return null
        val bookId = (m["bookId"] as? String)?.takeIf { it.isNotEmpty() } ?: return null
        return BookRef(
            bookId = bookId,
            bookTitle = m["bookTitle"] as? String ?: "",
            section = (long(m["section"]) ?: 0L).toInt(),
            sectionTitle = m["sectionTitle"] as? String ?: "",
            start = (long(m["start"]) ?: 0L).toInt(),
            end = (long(m["end"]) ?: 0L).toInt(),
            quote = m["quote"] as? String,
        )
    }

    /** A new note starts at rev 0 (the rules accept 0 or 1 on create). */
    fun newNote(title: String, kind: String, uid: String, body: String = "", studyId: String? = null, passage: VerseRange? = null, day: String? = null, bookRef: BookRef? = null): Map<String, Any?> = buildMap {
        put("title", trim(title, 200))
        put("body", body.take(200_000))
        put("rev", 0)
        put("updatedBy", uid)
        put("kind", kind)
        if (studyId != null) put("studyId", studyId)
        if (passage != null) put("passage", mapOf("start" to passage.start, "end" to passage.end))
        if (bookRef != null) put("bookRef", bookRefToMap(bookRef))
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
        bookRef = bookRefFromMap(m["bookRef"]),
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

    fun newStudy(title: String, description: String, schedule: List<StudyItem>, uid: String, bookId: String? = null, bookTitle: String? = null): Map<String, Any?> = buildMap {
        put("title", trim(title, 120))
        put("description", trim(description, 2000))
        put("schedule", scheduleToList(schedule))
        put("current", 0)
        if (!bookId.isNullOrBlank()) put("bookId", trim(bookId, 128))
        if (!bookTitle.isNullOrBlank()) put("bookTitle", trim(bookTitle, 200))
        put("createdBy", uid)
        put("created", ServerTime)
        put("updated", ServerTime)
    }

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

    fun bookFollowWrite(uid: String, name: String, bookId: String, section: Int, block: Int?): Map<String, Any?> = mapOf(
        "follow" to buildMap {
            put("uid", uid); put("name", trim(name, 60)); put("bookId", trim(bookId, 128)); put("section", section.coerceAtLeast(0))
            if (block != null) put("block", block.coerceAtLeast(0))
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
        val fBookId = f?.get("bookId") as? String
        val fSection = long(f?.get("section"))?.toInt()
        val follow = if (f != null && f["uid"] is String && ((fa != null && fb != null) || (!fBookId.isNullOrBlank() && fSection != null)))
            FollowState(
                uid = f["uid"] as String,
                name = f["name"] as? String ?: "",
                range = if (fa != null && fb != null) VerseRange(fa.toInt(), fb.toInt()) else null,
                verse = long(f["verse"])?.toInt(),
                at = long(f["at"]),
                bookId = fBookId,
                section = fSection,
                block = long(f["block"])?.toInt(),
            )
        else null
        return Study(
            id, m["title"] as? String ?: "", m["description"] as? String ?: "", schedule,
            (long(m["current"]) ?: 0L).toInt().coerceIn(0, maxOf(0, schedule.size - 1)),
            follow, m["createdBy"] as? String ?: "", long(m["created"]), long(m["updated"]),
            bookId = m["bookId"] as? String,
            bookTitle = m["bookTitle"] as? String,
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

    // ----- books, quotes & cross-links --------------------------------------------------------------------------

    fun bookQuoteActivity(uid: String, name: String, q: SharedBookQuote, summary: String, ref: String? = null): Map<String, Any?> =
        Contract.activityToMap(ActivityType.BOOK, uid, name, ref, summary) + (
            "bookQuote" to mapOf(
                "bookId" to trim(q.bookId, 128),
                "bookTitle" to trim(q.bookTitle, 200),
                "section" to q.section.coerceAtLeast(0),
                "sectionTitle" to trim(q.sectionTitle, 200),
                "start" to q.start.coerceAtLeast(0),
                "end" to q.end.coerceAtLeast(q.start.coerceAtLeast(0)),
                "quote" to trim(q.quote, 500),
                "comment" to trim(q.comment, 500),
            )
        )

    fun bookQuoteFromMap(v: Any?): SharedBookQuote? {
        val m = v as? Map<*, *> ?: return null
        val bookId = (m["bookId"] as? String)?.takeIf { it.isNotEmpty() } ?: return null
        return SharedBookQuote(
            bookId = bookId,
            bookTitle = m["bookTitle"] as? String ?: "",
            section = (long(m["section"]) ?: 0L).toInt(),
            sectionTitle = m["sectionTitle"] as? String ?: "",
            start = (long(m["start"]) ?: 0L).toInt(),
            end = (long(m["end"]) ?: 0L).toInt(),
            quote = m["quote"] as? String ?: "",
            comment = m["comment"] as? String ?: "",
        )
    }

    fun newCircleBook(
        title: String,
        author: String,
        language: String,
        about: String,
        format: String,
        contentHash: String,
        sectionCount: Int,
        toc: List<CircleBookTocEntry>,
        uid: String,
        authorName: String,
    ): Map<String, Any?> = mapOf(
        "title" to trim(title, 200).ifBlank { "Untitled" },
        "author" to trim(author, 200),
        "language" to trim(language, 32),
        "about" to trim(about, 4000),
        "format" to trim(format, 32).ifBlank { "book" },
        "contentHash" to trim(contentHash, 128),
        "sectionCount" to sectionCount.coerceAtLeast(1),
        "toc" to toc.take(500).map {
            mapOf("idx" to it.idx.coerceAtLeast(0), "level" to it.level.coerceAtLeast(1), "title" to trim(it.title, 200))
        },
        "addedBy" to uid,
        "addedByName" to trim(authorName, Caps.DISPLAY_NAME),
        "created" to ServerTime,
        "updated" to ServerTime,
    )

    fun circleBookFromMap(id: String, m: Map<String, Any?>): CircleBook {
        val toc = (m["toc"] as? List<*>).orEmpty().mapNotNull { raw ->
            val r = raw as? Map<*, *> ?: return@mapNotNull null
            val idx = long(r["idx"])?.toInt() ?: return@mapNotNull null
            CircleBookTocEntry(idx = idx, level = (long(r["level"]) ?: 1L).toInt(), title = r["title"] as? String ?: "")
        }
        return CircleBook(
            id = id,
            title = m["title"] as? String ?: "",
            author = m["author"] as? String ?: "",
            language = m["language"] as? String ?: "",
            about = m["about"] as? String ?: "",
            format = m["format"] as? String ?: "",
            contentHash = m["contentHash"] as? String ?: "",
            sectionCount = (long(m["sectionCount"]) ?: toc.size.toLong()).toInt(),
            toc = toc,
            addedBy = m["addedBy"] as? String ?: "",
            addedByName = m["addedByName"] as? String ?: "",
            created = long(m["created"]),
            updated = long(m["updated"]),
        )
    }

    fun circleBookChapterToMap(c: CircleBookChapter): Map<String, Any?> = mapOf(
        "idx" to c.idx.coerceAtLeast(0),
        "level" to c.level.coerceAtLeast(1),
        "title" to trim(c.title, 200),
        "text" to c.text.take(200_000),
        "updated" to ServerTime,
    )

    fun circleBookChapterFromMap(m: Map<String, Any?>): CircleBookChapter? {
        val idx = long(m["idx"])?.toInt() ?: return null
        return CircleBookChapter(
            idx = idx,
            level = (long(m["level"]) ?: 1L).toInt().coerceAtLeast(1),
            title = m["title"] as? String ?: "",
            text = m["text"] as? String ?: "",
            updated = long(m["updated"]),
        )
    }

    fun newCrossRef(
        sourceKind: String,
        sourceBookId: String?,
        sourceSection: Int?,
        sourceStart: Int,
        sourceEnd: Int,
        targetKind: String,
        targetBookId: String?,
        targetSection: Int?,
        targetStart: Int,
        targetEnd: Int,
        sourceLabel: String,
        targetLabel: String,
        note: String,
        uid: String,
        authorName: String,
    ): Map<String, Any?> = mapOf(
        "sourceKind" to sourceKind,
        "sourceBookId" to if (sourceKind == "book") Contract.trimOrNull(sourceBookId, 128) else null,
        "sourceSection" to if (sourceKind == "book") (sourceSection ?: 0).coerceAtLeast(0) else null,
        "sourceStart" to sourceStart.coerceAtLeast(0),
        "sourceEnd" to sourceEnd.coerceAtLeast(sourceStart.coerceAtLeast(0)),
        "targetKind" to targetKind,
        "targetBookId" to if (targetKind == "book") Contract.trimOrNull(targetBookId, 128) else null,
        "targetSection" to if (targetKind == "book") (targetSection ?: 0).coerceAtLeast(0) else null,
        "targetStart" to targetStart.coerceAtLeast(0),
        "targetEnd" to targetEnd.coerceAtLeast(targetStart.coerceAtLeast(0)),
        "sourceLabel" to trim(sourceLabel, 200),
        "targetLabel" to trim(targetLabel, 200),
        "note" to trim(note, 500),
        "author" to uid,
        "authorName" to trim(authorName, Caps.DISPLAY_NAME),
        "created" to ServerTime,
        "updated" to ServerTime,
    )

    fun crossRefFromMap(id: String, m: Map<String, Any?>): CircleCrossLink? {
        val sk = m["sourceKind"] as? String ?: return null
        val tk = m["targetKind"] as? String ?: return null
        val ss = long(m["sourceStart"])?.toInt() ?: return null
        val se = long(m["sourceEnd"])?.toInt() ?: return null
        val ts = long(m["targetStart"])?.toInt() ?: return null
        val te = long(m["targetEnd"])?.toInt() ?: return null
        return CircleCrossLink(
            id = id,
            sourceKind = sk,
            sourceBookId = m["sourceBookId"] as? String,
            sourceSection = long(m["sourceSection"])?.toInt(),
            sourceStart = ss,
            sourceEnd = se,
            targetKind = tk,
            targetBookId = m["targetBookId"] as? String,
            targetSection = long(m["targetSection"])?.toInt(),
            targetStart = ts,
            targetEnd = te,
            sourceLabel = m["sourceLabel"] as? String ?: "",
            targetLabel = m["targetLabel"] as? String ?: "",
            note = m["note"] as? String ?: "",
            author = m["author"] as? String ?: "",
            authorName = m["authorName"] as? String ?: "",
            created = long(m["created"]),
            updated = long(m["updated"]),
        )
    }

    private fun range(v: Any?): VerseRange? {
        val m = v as? Map<*, *> ?: return null
        val a = long(m["start"]); val b = long(m["end"])
        return if (a != null && b != null) VerseRange(a.toInt(), b.toInt()) else null
    }
}
