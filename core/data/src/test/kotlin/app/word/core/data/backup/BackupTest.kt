package app.word.core.data.backup

import app.word.core.data.UserRepository
import app.word.core.database.user.HighlightEntity
import app.word.core.model.BibleRef
import app.word.core.model.HighlightColor
import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupTest {
    private fun sample() = BackupFile(
        createdAt = "2026-10-12T10:00:00Z",
        appVersion = "0.1.0",
        data = BackupData(
            highlights = listOf(HighlightEntity(7, 43003016, 43003018, "yellow", 1, 2).toDto()),
            bookmarks = listOf(BookmarkDto(1, 43003016, "Gospel \"in\" a verse \u2014 \u201Cquote\u201D", 5)),
            notes = listOf(
                NoteDto("n1", "verse", "Jesus wept", "line1\nline2 **bold** [[John 11#35]]", 43011035, 43011035, listOf("grief", "two words"), 10, 20),
                NoteDto("n2", "free", "", "", null, null, emptyList(), 11, 21),
                NoteDto("n3", "day", "Journal", "Quiet morning", null, null, emptyList(), 12, 22, day = "2026-11-09"),
                NoteDto("n4", "plan", "Bible in a Year - Day 5", "", null, null, listOf("plan"), 13, 23, day = "2026-11-09", planId = "bible-in-a-year", planDay = 5),
            ),
            partners = listOf(PartnerDto("p1", "bible-in-a-year", "Anna", "Bible in a Year", "2026-11-01", 365, "1-8,10", 100, 101)),
            sessions = listOf(SessionDto(100, 200, "READ", 1001001, 1001005, 100)),
            chapterProgress = listOf(ChapterProgressDto(43011, readAt = 5, readCount = 2)),
            plansSubscribed = listOf(PlanSubscribedDto("niv-90", "2026-01-01", "calendar")),
            planProgress = listOf(PlanProgressDto("niv-90", 1, 99, "listen")),
            verseFlags = listOf(VerseFlagDto(43003016, null, 30), VerseFlagDto(19023000, 61_000, 31)),
            prayerGroups = listOf(PrayerGroupDto("fam", "Family", 0, 1)),
            prayerPeople = listOf(PrayerPersonDto("anna", "Anna", "Moved to Denver", listOf("fam"), 2, 3)),
            prayers = listOf(
                PrayerDto(
                    "r1", "New job", "Interviews this week", personId = "anna", created = 4, updated = 5,
                    status = "answered", answeredAt = 6, answerNote = "Offered the job!", prayedCount = 3, lastPrayed = 5,
                    passages = listOf(PrayerPassageDto(50004006, 50004007)),
                    reminders = listOf(PrayerReminderDto(420, 127), PrayerReminderDto(540, 0, "2026-12-24", enabled = false)),
                ),
                PrayerDto("r2", "Patience", created = 7, updated = 7),
            ),
            memoryCards = listOf(
                MemoryCardDto("m1", 43011035, 43011035, 1, 9, due = 5_000, stability = 12.5, difficulty = 3.25, reps = 4, lapses = 1, state = 2, lastReview = 4_000, clozeStage = 2),
                MemoryCardDto("m2", 43003016, 43003017, 2, 3, deleted = true, due = 2),
            ),
            memoryReviews = listOf(MemoryReviewDto("m1", 4_000, 3, state = 1, elapsedDays = 1.5, scheduledDays = 12.0)),
            settings = mapOf(
                "reader" to mapOf(
                    "font_size_sp" to BackupCodec.prefToDto(21.5f)!!,
                    "show_headings" to BackupCodec.prefToDto(false)!!,
                    "pos_book" to BackupCodec.prefToDto(43)!!,
                    "big" to BackupCodec.prefToDto(1L shl 40)!!,
                    "name" to BackupCodec.prefToDto("x")!!,
                    "set" to BackupCodec.prefToDto(setOf("b", "a"))!!,
                ),
            ),
        ),
    )

    @Test fun roundTripIsLossless() {
        val original = sample()
        val text = BackupCodec.encode(original)
        assertTrue(text.contains("\"format\": \"word-backup\""))
        assertEquals(original, BackupCodec.decode(text))
        // encoding the decoded file is stable
        assertEquals(text, BackupCodec.encode(BackupCodec.decode(text)))
    }

    @Test fun entityMappingRoundTrips() {
        val h = HighlightEntity(0, 1, 2, "red", 3, 4)
        assertEquals(h, h.toDto().toEntity().copy(uuid = h.uuid)) // backups carry no cloud id: a restore gets fresh ones
        val n = sample().data.notes[0]
        assertEquals(n.id, n.toEntity().id)
        assertEquals(listOf("grief", "two words"), n.tagEntities().map { it.tag })
        val f = app.word.core.database.user.VerseFlagEntity(0, 19023000, 61_000, 31)
        assertEquals(f, f.toDto().toEntity())
        val plan = sample().data.notes[3].toEntity()
        assertEquals("2026-11-09", plan.day); assertEquals("bible-in-a-year", plan.planId); assertEquals(5, plan.planDay)
        val p = app.word.core.database.user.PartnerEntity("p1", "bible-in-a-year", "Anna", "Bible in a Year", "2026-11-01", 365, "1-8,10", 100, 101)
        assertEquals(p, p.toDto().toEntity())
        val r = sample().data.prayers[0]
        assertEquals("anna", r.toEntity().personId)
        assertEquals("Offered the job!", r.toEntity().answerNote)
        assertEquals(listOf(50004006 to 50004007), r.verseEntities().map { it.verseStart to it.verseEnd })
        assertEquals(listOf("2026-12-24"), r.reminderEntities().mapNotNull { it.date })
    }

    @Test fun memoryCardsRoundTripThroughTheEntities() {
        val dto = sample().data.memoryCards[0]
        val entity = dto.toEntity()
        assertEquals(dto, entity.toDto())
        assertEquals(listOf(2, 1), listOf(entity.state, entity.lapses - 0))
        val review = sample().data.memoryReviews[0]
        assertEquals(review, review.toEntity().toDto())
    }

    @Test fun backupsFromBeforeMemoryVersesStillDecode() {
        val v5 = "{\"format\":\"word-backup\",\"version\":5,\"createdAt\":\"x\",\"data\":{\"bookmarks\":[{\"id\":1,\"verseId\":43003016,\"created\":5}]}}"
        val f = BackupCodec.decode(v5)
        assertTrue(f.data.memoryCards.isEmpty() && f.data.memoryReviews.isEmpty())
        assertEquals(1, f.data.bookmarks.size)
    }

    @Test fun backupsFromV6DecodeWithEmptyBookData() {
        val v6 = "{\"format\":\"word-backup\",\"version\":6,\"createdAt\":\"x\",\"data\":{\"notes\":[{\"id\":\"n1\",\"kind\":\"free\",\"title\":\"t\",\"bodyMd\":\"b\",\"created\":1,\"updated\":1}]}}"
        val f = BackupCodec.decode(v6)
        assertTrue(f.data.bookHighlights.isEmpty())
        assertTrue(f.data.bookBookmarks.isEmpty())
        assertTrue(f.data.bookProgress.isEmpty())
        assertTrue(f.data.crossLinks.isEmpty())
        val n = f.data.notes.single()
        assertNull(n.bookId); assertNull(n.bookTitle); assertNull(n.bookSection)
    }

    @Test fun v7BookStudyRoundTripsLosslessly() {
        val base = sample()
        val withBooks = base.copy(
            data = base.data.copy(
                notes = base.data.notes + NoteDto(
                    id = "n-book", kind = "book", title = "On Prayer", bodyMd = "See [[John 3#16]]",
                    anchorStart = null, anchorEnd = null, tags = listOf("prayer"), created = 15, updated = 25,
                    bookId = "book-1", bookTitle = "Confessions", bookSection = 2, bookStart = 4, bookEnd = 5,
                    bookQuote = "Our heart is restless",
                ),
                bookHighlights = listOf(BookHighlightDto(1, "book-1", 2, 4, 5, "blue", 10, 20, "bh-uuid-1")),
                bookBookmarks = listOf(BookBookmarkDto(2, "book-1", 2, 4, "Favorite quote", 11)),
                bookProgress = listOf(BookProgressDto("book-1", 2, 4, 120, "0,1,2", 30)),
                crossLinks = listOf(
                    CrossLinkDto(
                        id = "xl-1", sourceKind = "book", sourceBookId = "book-1", sourceSection = 2,
                        sourceStart = 4, sourceEnd = 5, targetKind = "bible",
                        targetStart = 19042001, targetEnd = 19042002,
                        sourceLabel = "Confessions II.4", targetLabel = "Psalm 42:1-2", note = "Parallel longing",
                        created = 12, updated = 22,
                    ),
                ),
            ),
        )
        val encoded = BackupCodec.encode(withBooks)
        val decoded = BackupCodec.decode(encoded)
        assertEquals(withBooks, decoded)
        assertEquals(decoded.data.bookHighlights[0].toEntity().toDto(), decoded.data.bookHighlights[0])
        assertEquals(decoded.data.bookBookmarks[0].toEntity().toDto(), decoded.data.bookBookmarks[0])
        assertEquals(decoded.data.bookProgress[0].toEntity().toDto(), decoded.data.bookProgress[0])
        assertEquals(decoded.data.crossLinks[0].toEntity().toDto(), decoded.data.crossLinks[0])
        val noteEntity = decoded.data.notes.last().toEntity()
        assertEquals("book-1", noteEntity.bookId)
        assertEquals(2, noteEntity.bookSection)
    }

    @Test fun memoryDtoToleratesMissingOptionalFields() {
        val f = BackupCodec.decode(
            "{\"format\":\"word-backup\",\"version\":6,\"createdAt\":\"x\",\"data\":{\"memoryCards\":[" +
                "{\"id\":\"a\",\"verseStart\":1001001,\"verseEnd\":1001001,\"created\":1,\"updated\":1,\"due\":1,\"clozeStage\":99}]}}",
        )
        val card = f.data.memoryCards.single().toEntity()
        assertEquals(0, card.state); assertEquals(false, card.deleted); assertEquals(4, card.clozeStage)
    }

    @Test fun catechismsAndTheirCardsRoundTripAndOlderBackupsHaveNone() {
        val dto = CatechismDto(
            "k", "WSC", "d", "circ", "cc", 2, 1, 5, false,
            listOf(CatechismItemDto("b", 2, "Q2?", "A2"), CatechismItemDto("a", 1, "Q1?", "A1")),
        )
        val items = dto.itemEntities()
        assertEquals(listOf("b", "a"), items.map { it.itemId }); assertEquals(listOf(0, 1), items.map { it.position })
        val entity = dto.toEntity()
        assertEquals(Triple("circ", "cc", 2), Triple(entity.sourceCircle, entity.sourceId, entity.sourceRev))
        val back = app.word.core.database.user.CatechismWithItems(entity, items).toDto()
        assertEquals(dto.copy(items = listOf(CatechismItemDto("b", 2, "Q2?", "A2"), CatechismItemDto("a", 1, "Q1?", "A1"))), back)
        val card = MemoryCardDto("c", 0, 0, 1, 1, due = 1, kind = "catechism", catechismId = "k", itemId = "a")
        assertEquals(card, card.toEntity().toDto())
        // A card that claims to be a catechism card without saying which item stays a (harmless) verse card.
        assertEquals("verse", card.copy(itemId = null).toEntity().kind)
        val v6 = BackupCodec.decode("{\"format\":\"word-backup\",\"version\":6,\"createdAt\":\"x\",\"data\":{}}")
        assertTrue(v6.data.catechisms.isEmpty())
    }

    @Test fun prefValuesRoundTrip() {
        for (v in listOf<Any>(true, 3, 1L shl 40, 1.5f, 2.25, "text", setOf("a", "b"))) {
            assertEquals(v, BackupCodec.dtoToPref(BackupCodec.prefToDto(v)!!))
        }
        assertNull(BackupCodec.dtoToPref(PrefDto("int", "not a number")))
        assertNull(BackupCodec.dtoToPref(PrefDto("mystery", "1")))
        assertNull(BackupCodec.prefToDto(listOf(1)))
    }

    @Test fun rejectsForeignAndFutureFiles() {
        fun fails(text: String, part: String) = try {
            BackupCodec.decode(text); fail("expected failure for $text")
        } catch (e: BackupException) {
            assertTrue(e.message, e.message!!.contains(part))
        }
        fails("not json", "not valid JSON")
        fails("{\"version\": 1}", "not a Word backup")
        fails("{\"format\":\"word-backup\",\"version\":99,\"createdAt\":\"x\",\"data\":{}}", "newer version")
        fails("{\"format\":\"word-backup\",\"version\":1,\"createdAt\":\"x\",\"data\":{\"notes\":[{\"id\":1}]}}", "damaged")
    }

    @Test fun unknownFieldsAreIgnoredAndMissingListsDefault() {
        val f = BackupCodec.decode("{\"format\":\"word-backup\",\"version\":1,\"createdAt\":\"x\",\"future\":1,\"data\":{}}")
        assertTrue(f.data.notes.isEmpty())
    }

    private val web = """
        {"version":"1.0","exportDate":"2025-01-01T00:00:00Z","appVersion":"WordWideWeb","data":{
          "settings":{"theme":"dark"},
          "highlights":{
            "John 3.md.json":{"v-16":"hl-yellow","v-17":"hl-yellow","v-18":"hl-blue","v-16-w-2":"hl-red"},
            "1 John 2.md.json":{"v-1":"hl-purple"},
            "Nowhere 1.md.json":{"v-1":"hl-green"}
          },
          "notes":{"John 3":"Born again","Psalms 23":"   ","Bogus 9":"x"}
        }}
    """.trimIndent()

    private fun resolve(s: String): BibleRef? = when (s) {
        "John 3" -> BibleRef(43, 3)
        "1 John 2" -> BibleRef(62, 2)
        "Psalms 23" -> BibleRef(19, 23)
        else -> null
    }

    @Test fun webBackupIsDetectedAndParsed() {
        assertTrue(BackupCodec.looksLikeWebBackup(web))
        assertTrue(!BackupCodec.looksLikeWebBackup(BackupCodec.encode(sample())))
        val p = WebBackup.parse(web, ::resolve)
        assertEquals(
            listOf(
                VerseId.of(43, 3, 16) to HighlightColor.YELLOW,
                VerseId.of(43, 3, 17) to HighlightColor.YELLOW,
                VerseId.of(43, 3, 18) to HighlightColor.BLUE,
                VerseId.of(62, 2, 1) to HighlightColor.PURPLE,
            ),
            p.highlights.map { it.verse to it.color },
        )
        assertEquals(1, p.skippedWordHighlights)
        assertEquals(2, p.unresolved) // Nowhere 1 (highlights) and Bogus 9 (notes)
        val note = p.notes.single()
        assertEquals("Born again", note.text)
        assertEquals(43 to 3, note.book to note.chapter)
        // stable ids: importing twice yields the same id
        assertEquals(note.id, WebBackup.parse(web, ::resolve).notes.single().id)
        assertNotNull(HighlightColor.fromId("PURPLE"))
        assertEquals(HighlightColor.RED, WebBackup.mapColor("hl-red"))
        assertEquals(HighlightColor.YELLOW, WebBackup.mapColor("hl-unknown"))
    }

    @Test fun verseRuns() {
        fun ids(vararg v: Int) = v.map { VerseId(it) }
        assertEquals(listOf(5..7, 9..9), UserRepository.runs(ids(9, 5, 6, 7, 6)))
        assertEquals(emptyList<IntRange>(), UserRepository.runs(emptyList()))
        // chapter boundary breaks the run
        assertEquals(2, UserRepository.runs(ids(43003036, 43004001)).size)
    }

    @Test fun likeEscaping() {
        assertEquals("100\\%\\_\\\\", UserRepository.escapeLike("100%_\\"))
    }
}
