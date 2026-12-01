package app.word.core.data.launcher

import app.word.core.data.ContinueTarget
import app.word.core.data.HabitStats
import app.word.core.data.LastMode
import app.word.core.data.VerseOfTheDay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * What launchers get: version 1 of Word's summary, the figures the Today screen and Word's own widgets show. Only ever
 * add to it, since widgets on people's phones read these names. Dates are the phone's local `YYYY-MM-DD`; durations
 * are whole minutes.
 */
object LauncherSummary {
    const val VERSION = 1

    /**
     * [continueBook] is the name of [continueAt]'s book, null when the Bible text can't be read; then `continue` is
     * null too.
     */
    fun json(stats: HabitStats, verse: VerseOfTheDay?, continueAt: ContinueTarget, continueBook: String?): String =
        build(stats, verse, continueAt, continueBook).toString()

    internal fun build(stats: HabitStats, verse: VerseOfTheDay?, continueAt: ContinueTarget, continueBook: String?): JsonObject = buildJsonObject {
        val streak = stats.streak
        val goal = stats.goalProgress
        val day = stats.todayActivity
        put("v", VERSION)
        put("date", stats.today.toString())
        put("streak", streak.current)
        put("longestStreak", streak.longest)
        put("graceDays", streak.graceHeld)
        put("todayDone", streak.todayDone)
        putJsonObject("goal") {
            put("type", goal.type.name.lowercase())
            put("current", goal.current)
            put("target", goal.target)
            put("met", goal.met)
            put("fraction", goal.fraction.toDouble())
        }
        putJsonObject("today") {
            put("minutes", day.minutes)
            put("readMinutes", day.readMinutes)
            put("listenMinutes", day.listenMinutes)
            put("chapters", day.chapters)
        }
        putJsonArray("week") {
            stats.weekDots.forEach { d ->
                addJsonObject {
                    put("date", d.date.toString())
                    put("day", d.date.dayOfWeek.name.take(3).lowercase())
                    put("active", d.active)
                    put("today", d.isToday)
                    put("future", d.isFuture)
                    put("protected", d.protected)
                }
            }
        }
        putJsonObject("last7Days") {
            put("minutes", stats.weekly.totalMinutes)
            put("activeDays", stats.weekly.activeDays)
            put("chapters", stats.weekly.chaptersCompleted)
        }
        val plan = stats.todayPlan
        if (plan.total > 0) {
            putJsonObject("plan") {
                put("done", plan.done)
                put("total", plan.total)
            }
        } else {
            put("plan", null as String?)
        }
        val whole = stats.coverage.whole
        putJsonObject("bible") {
            put("chapters", whole.chapters)
            put("covered", whole.any)
            put("fraction", whole.fraction.toDouble())
        }
        put("totalMinutes", stats.totalMinutes)
        if (verse != null) {
            putJsonObject("verse") {
                put("ref", verse.label)
                put("text", verse.text)
                put("link", reader(verse.ref.book, verse.ref.chapter, verse.ref.verseStart))
            }
        } else {
            put("verse", null as String?)
        }
        if (continueBook != null) {
            putJsonObject("continue") {
                put("mode", if (continueAt.mode == LastMode.LISTEN) "listen" else "read")
                put("fresh", continueAt.fresh)
                put("label", "$continueBook ${continueAt.chapter}")
                put("book", continueBook)
                put("chapter", continueAt.chapter)
                put("verse", continueAt.verse)
                put("link", "word://continue")
            }
        } else {
            put("continue", null as String?)
        }
        putJsonObject("links") {
            put("today", "word://today")
            put("continue", "word://continue")
            put("progress", "word://progress")
            put("search", "word://search")
            put("flagged", "word://flagged")
            put("settings", "word://settings")
        }
    }

    /** Opens the reader at a passage. */
    fun reader(book: Int, chapter: Int, verse: Int? = null): String =
        "word://reader/$book/$chapter" + (verse?.let { "?verse=$it" } ?: "")
}
