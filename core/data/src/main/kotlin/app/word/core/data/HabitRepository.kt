package app.word.core.data

import app.word.core.database.user.HabitDao
import app.word.core.database.user.MilestoneEntity
import app.word.core.database.user.PlanDao
import app.word.core.database.user.SessionEntity
import app.word.core.database.user.UserDatabase
import app.word.core.model.ChapterRef
import app.word.core.model.habit.BookInfo
import app.word.core.model.habit.ChapterEvent
import app.word.core.model.habit.ChapterProgressRow
import app.word.core.model.habit.Coverage
import app.word.core.model.habit.DailyGoal
import app.word.core.model.habit.DayActivity
import app.word.core.model.habit.GoalProgress
import app.word.core.model.habit.Heatmap
import app.word.core.model.habit.Milestone
import app.word.core.model.habit.MilestoneDetector
import app.word.core.model.habit.PlanDayProgress
import app.word.core.model.habit.SessionKind
import app.word.core.model.habit.SessionRecord
import app.word.core.model.habit.StatsCalculator
import app.word.core.model.habit.StreakRule
import app.word.core.model.habit.StreakState
import app.word.core.model.habit.WeekDot
import app.word.core.model.habit.WeeklySummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Time source; tests and the engine can replace it. */
open class HabitClock @Inject constructor() {
    open fun nowMs(): Long = System.currentTimeMillis()
    open fun zone(): ZoneId = ZoneId.systemDefault()
    fun today(): LocalDate = java.time.Instant.ofEpochMilli(nowMs()).atZone(zone()).toLocalDate()
    open fun firstDayOfWeek(): DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

    /** Emits today's date now and again just after every local midnight. */
    fun dates(): Flow<LocalDate> = flow {
        while (true) {
            val z = zone()
            val now = java.time.Instant.ofEpochMilli(nowMs()).atZone(z)
            emit(now.toLocalDate())
            val next = now.toLocalDate().plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
            delay((next - nowMs() + 1000).coerceIn(1000, 25 * 3_600_000L))
        }
    }.distinctUntilChanged()
}

data class AchievedMilestone(val milestone: Milestone, val achievedAt: Long, val seen: Boolean)

/** Everything the Today and Progress screens (and widgets and reminders) show, derived from the recorded sessions. */
data class HabitStats(
    val today: LocalDate,
    val settings: HabitSettings,
    val todayActivity: DayActivity,
    val goalProgress: GoalProgress,
    val streak: StreakState,
    val weekDots: List<WeekDot>,
    val daily: Map<LocalDate, DayActivity>,
    val coverage: Coverage,
    val heatmap: Heatmap,
    val weekly: WeeklySummary,
    val milestones: List<AchievedMilestone>,
    val totalMinutes: Int,
    val totalReadMinutes: Int,
    val totalListenMinutes: Int,
    val todayPlan: PlanDayProgress,
    /** Every chapter marked read or listened, with when (for the year in review). */
    val chapterEvents: List<ChapterEvent> = emptyList(),
) {
    val goal: DailyGoal get() = settings.goal
    val goalMet: Boolean get() = goalProgress.met
    val unseenMilestones: List<AchievedMilestone> get() = milestones.filter { !it.seen }
}

/** Writes sessions and chapter progress and derives [HabitStats]. */
@Singleton
class HabitRepository @Inject constructor(
    private val db: UserDatabase,
    private val dao: HabitDao,
    private val planDao: PlanDao,
    private val settingsRepo: HabitSettingsRepository,
    private val bible: BibleRepository,
    private val plans: PlanRepository,
    private val clock: HabitClock,
) {
    /** Fire-and-forget writes that must outlive a screen run here. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ----- writes -----------------------------------------------------------------------------------------------

    suspend fun saveSession(s: SessionEntity) = dao.upsertSession(s)

    /** Persists a growing reading session (same start = same row). */
    fun saveReadingSession(startMs: Long, endMs: Long, seconds: Int, verseStart: Int, verseEnd: Int) {
        if (seconds < MIN_SESSION_SECONDS) return
        scope.launch {
            dao.upsertSession(SessionEntity(0, startMs, maxOf(endMs, startMs), SessionKind.READ.name, verseStart, verseEnd, seconds))
        }
    }

    fun chapterRead(ref: ChapterRef) {
        scope.launch { dao.markRead(ref.book * 1000 + ref.chapter, clock.nowMs()) }
    }

    suspend fun chapterListened(ref: ChapterRef) {
        dao.markListened(ref.book * 1000 + ref.chapter, clock.nowMs())
    }

    suspend fun markMilestonesSeen(ids: Collection<String>) = ids.forEach { dao.markMilestoneSeen(it) }

    /** First session start of recent days, for learning the reminder time. */
    suspend fun recentSessionStarts(days: Int = 14): List<Long> =
        dao.sessionStartsSince(clock.nowMs() - days * 86_400_000L)

    // ----- reads -------------------------------------------------------------------------------------------------

    private suspend fun bookInfos(): List<BookInfo> =
        bible.books().map { BookInfo(it.id, it.name, it.chapterCount, it.testament == app.word.core.model.Testament.NT) }

    private fun events(rows: List<app.word.core.database.user.ChapterProgressEntity>): List<ChapterEvent> =
        rows.flatMap { r ->
            listOfNotNull(
                r.readAt?.let { ChapterEvent(r.chapterId, it, false) },
                r.listenedAt?.let { ChapterEvent(r.chapterId, it, true) },
            )
        }

    private fun compute(
        today: LocalDate,
        settings: HabitSettings,
        sessions: List<SessionEntity>,
        progress: List<app.word.core.database.user.ChapterProgressEntity>,
        planCompletions: List<Long>,
        todayPlan: PlanDayProgress,
        milestones: List<MilestoneEntity>,
        books: List<BookInfo>,
    ): HabitStats {
        val zone = clock.zone()
        val ev = events(progress)
        val records = sessions.map { SessionRecord(it.start, it.end, runCatching { SessionKind.valueOf(it.kind) }.getOrDefault(SessionKind.READ), it.seconds) }
        val daily = StatsCalculator.dailyActivity(records, ev, planCompletions, zone)
        val goal = settings.goal
        val streak = StatsCalculator.streaks(daily, today, settings.streakRule, goal, todayPlan)
        val first = clock.firstDayOfWeek()
        val coverage = StatsCalculator.coverage(progress.map { ChapterProgressRow(it.chapterId, it.readAt, it.listenedAt) }, books)
        return HabitStats(
            today = today,
            settings = settings,
            todayActivity = daily[today] ?: DayActivity(today),
            goalProgress = StatsCalculator.goalProgress(daily[today], goal, todayPlan),
            streak = streak,
            weekDots = StatsCalculator.weekDots(daily, today, streak, settings.streakRule, goal, first, todayPlan),
            daily = daily,
            coverage = coverage,
            heatmap = StatsCalculator.heatmap(daily, today, 26, first),
            weekly = StatsCalculator.weeklySummary(daily, ev, today, zone),
            milestones = milestones.mapNotNull { m -> Milestone.byId(m.id)?.let { AchievedMilestone(it, m.achievedAt, m.seen) } },
            totalMinutes = daily.values.sumOf { it.totalSeconds } / 60,
            totalReadMinutes = daily.values.sumOf { it.readSeconds } / 60,
            totalListenMinutes = daily.values.sumOf { it.listenSeconds } / 60,
            todayPlan = todayPlan,
            chapterEvents = ev,
        )
    }

    /** Live stats; re-emits on any session / progress / plan / settings change and at local midnight. */
    val stats: Flow<HabitStats> = combine(
        clock.dates(),
        settingsRepo.settings,
        dao.observeSessions(),
        dao.observeChapterProgress(),
        planDao.observeProgress(),
    ) { today, settings, sessions, progress, planProgress -> Inputs(today, settings, sessions, progress, planProgress) }
        .combine(plans.todayProgress) { i, tp -> i to tp }
        .combine(dao.observeMilestones()) { (i, tp), m -> Triple(i, tp, m) }
        .map { (i, tp, m) ->
            compute(i.today, i.settings, i.sessions, i.progress, i.planProgress.map { it.completedAt }, tp, m, bookInfos())
        }
        .flowOn(Dispatchers.Default)

    private class Inputs(
        val today: LocalDate,
        val settings: HabitSettings,
        val sessions: List<SessionEntity>,
        val progress: List<app.word.core.database.user.ChapterProgressEntity>,
        val planProgress: List<app.word.core.database.user.PlanProgressEntity>,
    )

    /** One-shot snapshot (widgets, workers). */
    // The accessibility service only needs today's reading. Avoid tracking the entire
    // history, plans, milestones and settings while the app is in the background.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val readingToday: Flow<DayActivity> = clock.dates().flatMapLatest { date ->
        val zone = clock.zone()
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        combine(dao.readingSessions(start, end), dao.readChapters(start, end)) { rows, chapters ->
            val records = rows.map { SessionRecord(it.start, it.end, SessionKind.READ, it.seconds) }
            val activity = StatsCalculator.dailyActivity(records, emptyList(), emptyList(), zone)[date]
            DayActivity(date, readSeconds = activity?.readSeconds ?: 0, chapters = chapters)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    val studyLog: Flow<List<StudyEvent>> = dao.studyLog().map { rows ->
        val zone = ZoneId.systemDefault()
        rows.map { r ->
            StudyEvent(java.time.Instant.ofEpochMilli(r.atMs).atZone(zone).toLocalDate(),
                r.activity, r.verseId / 1000000, r.verseId / 1000 % 1000, r.seconds)
        }
    }.flowOn(Dispatchers.Default)

    suspend fun snapshot(): HabitStats = stats.first()

    /** Adds any milestones that were reached since last time; returns the new ones. */
    suspend fun detectMilestones(stats: HabitStats? = null): List<Milestone> {
        val s = stats ?: snapshot()
        val have = dao.milestones().map { it.id }.toSet()
        val fresh = MilestoneDetector.newlyAchieved(s.coverage, s.streak.longest, have)
        if (fresh.isNotEmpty()) {
            val now = clock.nowMs()
            dao.insertMilestones(fresh.map { MilestoneEntity(it.id, now) })
        }
        return fresh
    }

    companion object {
        /** Shorter sessions are noise (a scroll past the reader) and are not stored. */
        const val MIN_SESSION_SECONDS = 5
    }
}

data class StudyEvent(val date: LocalDate, val activity: String, val book: Int, val chapter: Int, val seconds: Int)
