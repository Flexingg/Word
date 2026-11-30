package app.word.core.data.launcher

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.word.core.data.ContinueTarget
import app.word.core.data.HabitSettings
import app.word.core.data.HabitStats
import app.word.core.data.LastMode
import app.word.core.data.VerseOfTheDay
import app.word.core.model.BibleRef
import app.word.core.model.habit.Coverage
import app.word.core.model.habit.CoverageTotals
import app.word.core.model.habit.DayActivity
import app.word.core.model.habit.GoalProgress
import app.word.core.model.habit.GoalType
import app.word.core.model.habit.Heatmap
import app.word.core.model.habit.PlanDayProgress
import app.word.core.model.habit.StreakState
import app.word.core.model.habit.WeekDot
import app.word.core.model.habit.WeeklySummary
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LauncherDataTest {
    private val today = LocalDate.of(2026, 11, 30) // Monday

    private val stats = HabitStats(
        today = today,
        settings = HabitSettings(),
        todayActivity = DayActivity(today, readSeconds = 420, listenSeconds = 180, chapters = 2),
        goalProgress = GoalProgress(current = 10, target = 15, met = false, type = GoalType.MINUTES),
        streak = StreakState.EMPTY.copy(current = 12, longest = 40, graceHeld = 1, todayDone = true),
        weekDots = (0L until 7L).map { WeekDot(today.plusDays(it), active = it == 0L, isToday = it == 0L, isFuture = it > 0, protected = false) },
        daily = emptyMap(),
        coverage = Coverage(
            books = emptyList(),
            oldTestament = CoverageTotals(929, 100, 0, 0),
            newTestament = CoverageTotals(260, 100, 20, 0),
            whole = CoverageTotals(1189, 200, 20, 0),
        ),
        heatmap = Heatmap(emptyList(), today, 0, 0),
        weekly = WeeklySummary(readMinutes = 50, listenMinutes = 20, activeDays = 5, chaptersCompleted = 9, topBook = 43, topBookChapters = 4),
        milestones = emptyList(),
        totalMinutes = 1234,
        totalReadMinutes = 1000,
        totalListenMinutes = 234,
        todayPlan = PlanDayProgress(1, 3),
    )
    private val verse = VerseOfTheDay(today, "John 3:16", "For God so loved the world…", BibleRef(43, 3, 16, 16))
    private val continueAt = ContinueTarget(LastMode.LISTEN, 45, 8, 1, 61_000, fresh = false)

    private fun summary() = LauncherSummary.build(stats, verse, continueAt, "Romans")

    @Test fun `the summary has today's habit figures`() {
        val j = summary()
        assertEquals(1, j["v"]!!.jsonPrimitive.int)
        assertEquals("2026-11-30", j["date"]!!.jsonPrimitive.content)
        assertEquals(12, j["streak"]!!.jsonPrimitive.int)
        assertEquals(40, j["longestStreak"]!!.jsonPrimitive.int)
        assertEquals(1, j["graceDays"]!!.jsonPrimitive.int)
        assertTrue(j["todayDone"]!!.jsonPrimitive.boolean)
        val goal = j["goal"]!!.jsonObject
        assertEquals("minutes", goal["type"]!!.jsonPrimitive.content)
        assertEquals(15, goal["target"]!!.jsonPrimitive.int)
        assertEquals(10.0 / 15, goal["fraction"]!!.jsonPrimitive.double, 1e-6)
        val day = j["today"]!!.jsonObject
        assertEquals(10, day["minutes"]!!.jsonPrimitive.int)
        assertEquals(7, day["readMinutes"]!!.jsonPrimitive.int)
        assertEquals(2, day["chapters"]!!.jsonPrimitive.int)
        assertEquals(70, j["last7Days"]!!.jsonObject["minutes"]!!.jsonPrimitive.int)
        assertEquals(3, j["plan"]!!.jsonObject["total"]!!.jsonPrimitive.int)
        assertEquals(220, j["bible"]!!.jsonObject["covered"]!!.jsonPrimitive.int)
        assertEquals("word://settings", j["links"]!!.jsonObject["settings"]!!.jsonPrimitive.content)
    }

    @Test fun `the week has a dot per day, today first here`() {
        val week = summary()["week"]!!.jsonArray
        assertEquals(7, week.size)
        assertEquals("mon", week[0].jsonObject["day"]!!.jsonPrimitive.content)
        assertTrue(week[0].jsonObject["today"]!!.jsonPrimitive.boolean)
        assertTrue(week[6].jsonObject["future"]!!.jsonPrimitive.boolean)
    }

    @Test fun `the verse and where to continue link into the app`() {
        val j = summary()
        val v = j["verse"]!!.jsonObject
        assertEquals("John 3:16", v["ref"]!!.jsonPrimitive.content)
        assertEquals("word://reader/43/3?verse=16", v["link"]!!.jsonPrimitive.content)
        val c = j["continue"]!!.jsonObject
        assertEquals("listen", c["mode"]!!.jsonPrimitive.content)
        assertEquals("Romans 8", c["label"]!!.jsonPrimitive.content)
        assertEquals("word://continue", c["link"]!!.jsonPrimitive.content)
    }

    @Test fun `without a plan, a verse or the book's name those are null`() {
        val j = LauncherSummary.build(stats.copy(todayPlan = PlanDayProgress(0, 0)), null, continueAt, null)
        assertEquals(JsonNull, j["plan"])
        assertEquals(JsonNull, j["verse"])
        assertEquals(JsonNull, j["continue"])
    }

    @Test fun `no launcher may read until allowed, and one that asked is listed`() {
        val access = LauncherAccess(ApplicationProvider.getApplicationContext())
        assertFalse(access.allowed("dev.omalauncher"))
        assertEquals(emptyList<LauncherApp>(), access.apps.value)
        access.asked("dev.omalauncher")
        assertEquals(listOf(false), access.apps.value.map { it.allowed })
        // Not installed here, so it's listed by its package.
        assertEquals("dev.omalauncher", access.apps.value.single().label)
        access.setAllowed("dev.omalauncher", true)
        assertTrue(access.allowed("dev.omalauncher"))
        access.setAllowed("dev.omalauncher", false)
        assertFalse(access.allowed("dev.omalauncher"))
        // Turned off, it stays listed, to turn on again.
        assertEquals(1, access.apps.value.size)
        // It's kept: a new instance (the app restarted) remembers it.
        assertEquals(1, LauncherAccess(ApplicationProvider.getApplicationContext()).apps.value.size)
    }
}
