package app.word.core.data

import android.content.Context
import app.word.core.database.user.ChapterProgressEntity
import app.word.core.database.user.CustomPlanEntity
import app.word.core.database.user.PlanDao
import app.word.core.database.user.PlanOverrideEntity
import app.word.core.database.user.PlanProgressEntity
import app.word.core.database.user.PlanSubscribedEntity
import app.word.core.database.user.HabitDao
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import app.word.core.model.ReferenceParser
import app.word.core.model.habit.PlanDayProgress
import app.word.core.model.plans.Balance
import app.word.core.model.plans.ChapterTimes
import app.word.core.model.plans.DayStatus
import app.word.core.model.plans.Plan
import app.word.core.model.plans.PlanCompletion
import app.word.core.model.plans.PlanDay
import app.word.core.model.plans.PlanJson
import app.word.core.model.plans.PlanRebalance
import app.word.core.model.plans.PlanSchedule
import app.word.core.model.plans.PlanSplitter
import app.word.core.model.plans.PlanWeights
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** A plan the user follows: the effective schedule (after any catch-up) plus progress. */
data class SubscribedPlan(
    val plan: Plan,
    val startDate: LocalDate,
    /** Completed day number to how (read, listen, manual). */
    val completed: Map<Int, String>,
    val today: LocalDate,
) {
    val todayDay: Int get() = PlanSchedule.dayNumber(startDate, today)
    val completedDays: Set<Int> get() = completed.keys
    val endDate: LocalDate get() = PlanSchedule.endDate(plan, startDate)
    val started: Boolean get() = todayDay >= 1
    val missedDays: List<Int> get() = PlanSchedule.missedDays(plan, completedDays, todayDay)
    val isBehind: Boolean get() = PlanSchedule.isBehind(plan, completedDays, todayDay)
    val isFinished: Boolean get() = PlanSchedule.isFinished(plan, completedDays)
    val progress: Float get() = PlanSchedule.progress(plan, completedDays)
    fun status(day: Int): DayStatus = PlanSchedule.status(plan, day, completedDays, todayDay)

    /** Today's readings, or null when nothing is scheduled (not started, finished, or a moved day). */
    val todayReading: PlanDay? get() = if (started && todayDay <= plan.totalDays) plan.day(todayDay)?.takeIf { !it.isEmpty } else null
}

/** A plan day for the Today screen: which chapters are already done today. */
data class TodayPlanReading(val subscribed: SubscribedPlan, val day: PlanDay, val doneChapters: Set<ChapterRef>) {
    val dayComplete: Boolean get() = day.day in subscribed.completedDays || day.chapters.all { it in doneChapters }
    val chapters: List<ChapterRef> get() = day.chapters
    val nextUndone: ChapterRef? get() = if (dayComplete) null else day.chapters.firstOrNull { it !in doneChapters } ?: day.chapters.firstOrNull()
}

data class PlanInfo(val totalChapters: Int, val minutesPerDay: Int?, val totalMinutes: Int?)

data class CustomPlanSpec(
    val name: String,
    val chapters: List<ChapterRef>,
    /** Exactly one of [days] / [chaptersPerDay] is used (days wins when both are set). */
    val days: Int? = null,
    val chaptersPerDay: Int? = null,
    val balance: Balance = Balance.MINUTES,
)

@Singleton
class PlanRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val planDao: PlanDao,
    private val habitDao: HabitDao,
    private val bible: BibleRepository,
    private val manifests: AudioManifestRepository,
    private val clock: HabitClock,
) {
    private val loadLock = Mutex()
    private var bundled: List<Plan>? = null

    // ----- catalog ----------------------------------------------------------------------------------------------

    private suspend fun resolver(): Pair<(String) -> Int?, (Int) -> Int> {
        val books = bible.books()
        val aliases = ReferenceParser.aliasMap(books)
        val counts = books.associate { it.id to it.chapterCount }
        return ({ n: String -> aliases[ReferenceParser.normalizeAlias(n)] }) to { id: Int -> counts[id] ?: 0 }
    }

    suspend fun bookName(id: Int): String = bible.book(id)?.name ?: "Book $id"
    suspend fun books(): List<Book> = bible.books()

    private suspend fun parse(json: String, custom: Boolean = false): Plan? {
        val (id, max) = resolver()
        return try { PlanJson.parse(json, id, max, custom) } catch (_: Exception) { null }
    }

    /** Plans shipped with the app: WordWideWeb's (bible.db) plus the ones in assets/plans. Asset ids win. */
    suspend fun bundledPlans(): List<Plan> = loadLock.withLock {
        bundled ?: withContext(Dispatchers.IO) {
            val out = LinkedHashMap<String, Plan>()
            bible.bundledPlanJson().forEach { (_, json) -> parse(json)?.let { out[it.id] = it } }
            val names = context.assets.list("plans")?.filter { it.endsWith(".json") }?.sorted().orEmpty()
            for (n in names) {
                val text = context.assets.open("plans/$n").bufferedReader().use { it.readText() }
                parse(text)?.let { out[it.id] = it }
            }
            out.values.sortedBy { ORDER.indexOf(it.id).let { i -> if (i < 0) 99 else i } }
        }.also { bundled = it }
    }

    private suspend fun customPlans(rows: List<CustomPlanEntity>): List<Plan> = rows.mapNotNull { parse(it.json, custom = true) }

    /** Every plan the user can subscribe to: bundled first, then their own. */
    val catalog: Flow<List<Plan>> = planDao.observeCustom().map { rows -> bundledPlans() + customPlans(rows) }.flowOn(Dispatchers.Default)

    suspend fun plan(id: String): Plan? = catalog.first().firstOrNull { it.id == id }

    // ----- subscriptions ----------------------------------------------------------------------------------------

    private class Inputs(
        val catalog: List<Plan>,
        val subs: List<PlanSubscribedEntity>,
        val overrides: Map<String, Plan>,
        val progress: List<PlanProgressEntity>,
        val chapters: List<ChapterProgressEntity>,
        val today: LocalDate,
    )

    private val inputs: Flow<Inputs> = combine(
        catalog,
        planDao.observeSubscribed(),
        planDao.observeOverrides(),
        planDao.observeProgress(),
        habitDao.observeChapterProgress(),
    ) { cat, subs, ov, prog, ch -> arrayOf<Any>(cat, subs, ov, prog, ch) }
        .combine(clock.dates()) { a, d ->
            @Suppress("UNCHECKED_CAST")
            Inputs(
                a[0] as List<Plan>, a[1] as List<PlanSubscribedEntity>,
                (a[2] as List<PlanOverrideEntity>).mapNotNull { o -> parse(o.json)?.let { o.planId to it } }.toMap(),
                a[3] as List<PlanProgressEntity>, a[4] as List<ChapterProgressEntity>, d,
            )
        }

    private fun build(i: Inputs): List<SubscribedPlan> = i.subs.mapNotNull { s ->
        val base = i.catalog.firstOrNull { it.id == s.planId } ?: return@mapNotNull null
        val plan = i.overrides[s.planId]?.copy(custom = base.custom) ?: base
        val start = runCatching { LocalDate.parse(s.startDate) }.getOrNull() ?: return@mapNotNull null
        SubscribedPlan(plan, start, i.progress.filter { it.planId == s.planId }.associate { it.day to it.via }, i.today)
    }

    val subscriptions: Flow<List<SubscribedPlan>> = inputs.map { build(it) }.flowOn(Dispatchers.Default)

    /** Today's readings of every subscribed plan, with the chapters already read / listened today. */
    val todayReadings: Flow<List<TodayPlanReading>> = inputs.map { i ->
        val zone = clock.zone()
        val times = i.chapters.associate { it.chapterId to ChapterTimes(it.readAt, it.listenedAt) }
        build(i).mapNotNull { sp ->
            val day = sp.todayReading ?: return@mapNotNull null
            val since = PlanSchedule.dateOf(sp.startDate, day.day).atStartOfDay(zone).toInstant().toEpochMilli()
            val done = day.chapters.filter { c ->
                val t = times[c.book * 1000 + c.chapter]
                val r = t?.readAt
                val l = t?.listenedAt
                (r != null && r >= since) || (l != null && l >= since)
            }.toSet()
            TodayPlanReading(sp, day, done)
        }
    }.flowOn(Dispatchers.Default)

    /** Chapters done vs due today over all plans (for the "today's plan reading" goal). */
    val todayProgress: Flow<PlanDayProgress> = todayReadings.map { list ->
        val total = list.sumOf { it.chapters.size }
        val done = list.sumOf { r -> if (r.dayComplete) r.chapters.size else r.chapters.count { it in r.doneChapters } }
        PlanDayProgress(done, total)
    }

    suspend fun subscribe(planId: String, startDate: LocalDate) {
        planDao.putSubscribed(PlanSubscribedEntity(planId, startDate.toString(), "subscription"))
    }

    suspend fun unsubscribe(planId: String) = planDao.unsubscribe(planId)

    /** Marks a day done by hand, or takes a manual mark back. */
    suspend fun toggleDay(planId: String, day: Int) {
        val existing = planDao.progress().firstOrNull { it.planId == planId && it.day == day }
        if (existing == null) planDao.insertProgress(PlanProgressEntity(planId, day, clock.nowMs(), PlanCompletion.VIA_MANUAL))
        else if (existing.via == PlanCompletion.VIA_MANUAL) planDao.deleteProgress(planId, day)
    }

    /** Completes plan days whose chapters were read or listened to since the day began. Safe to call often. */
    suspend fun autoComplete(): Int {
        val i = inputs.first()
        val times = i.chapters.associate { it.chapterId to ChapterTimes(it.readAt, it.listenedAt) }
        var n = 0
        for (sp in build(i)) {
            val found = PlanCompletion.autoCompleted(
                sp.plan, sp.startDate, i.today, clock.zone(), { times[it.book * 1000 + it.chapter] }, sp.completedDays,
            )
            for ((day, via) in found) {
                if (planDao.insertProgress(PlanProgressEntity(sp.plan.id, day, clock.nowMs(), via)) > 0) n++
            }
        }
        return n
    }

    // ----- catch-up ----------------------------------------------------------------------------------------------

    private suspend fun subscribed(planId: String): SubscribedPlan? = subscriptions.first().firstOrNull { it.plan.id == planId }

    /** "Spread the missed readings over the remaining days." */
    suspend fun spreadMissed(planId: String) {
        val sp = subscribed(planId) ?: return
        val names = bookNames()
        val w = minutesWeights()
        val updated = PlanRebalance.spread(sp.plan, sp.completedDays, sp.todayDay, { names[it] ?: "Book $it" }, w)
        planDao.putOverride(PlanOverrideEntity(planId, PlanJson.encode(updated), clock.nowMs()))
    }

    /** "Shift my end date": the plan gets longer by the number of missed days. */
    suspend fun shiftEndDate(planId: String) {
        val sp = subscribed(planId) ?: return
        val names = bookNames()
        val updated = PlanRebalance.shiftEndDate(sp.plan, sp.completedDays, sp.todayDay) { names[it] ?: "Book $it" }
        planDao.putOverride(PlanOverrideEntity(planId, PlanJson.encode(updated), clock.nowMs()))
    }

    private suspend fun bookNames(): Map<Int, String> = bible.books().associate { it.id to it.name }

    // ----- estimates and the builder ----------------------------------------------------------------------------

    private class Weights(val verses: Map<Int, Int>, val msPerVerse: Double, val durationMs: (ChapterRef) -> Long?)

    private suspend fun weights(): Weights {
        val verses = bible.verseCounts()
        val books = bible.books().associateBy { it.id }
        val manifest = manifests.manifest
        val duration = { c: ChapterRef -> books[c.book]?.let { manifest.entry(it.name, c.chapter)?.durationMs } }
        val samples = verses.mapNotNull { (id, n) ->
            val ms = duration(ChapterRef(id / 1000, id % 1000)) ?: return@mapNotNull null
            n to ms
        }
        return Weights(verses, PlanWeights.averageMsPerVerse(samples), duration)
    }

    suspend fun minutesWeights(): (ChapterRef) -> Double {
        val w = weights()
        return { c -> PlanWeights.minutes(w.verses[c.book * 1000 + c.chapter] ?: 1, w.durationMs(c), w.msPerVerse) }
    }

    suspend fun verseWeights(): (ChapterRef) -> Double {
        val w = weights()
        return { c -> (w.verses[c.book * 1000 + c.chapter] ?: 1).toDouble() }
    }

    suspend fun info(plan: Plan): PlanInfo {
        val w = minutesWeights()
        val chapters = plan.allChapters
        val total = chapters.sumOf(w)
        val days = plan.days.count { !it.isEmpty }.coerceAtLeast(1)
        return PlanInfo(chapters.size, if (chapters.isEmpty()) null else (total / days).roundToInt().coerceAtLeast(1), total.roundToInt())
    }

    /** Every chapter of the given books (inclusive ranges are expressed by the caller as a chapter list). */
    suspend fun chaptersOf(bookIds: Collection<Int>): List<ChapterRef> =
        bible.books().filter { it.id in bookIds }.sortedBy { it.id }.flatMap { b -> (1..b.chapterCount).map { ChapterRef(b.id, it) } }

    /** Splits [spec] into days. Returns an unsaved plan (id "preview"). */
    suspend fun buildCustom(spec: CustomPlanSpec): Plan {
        val weight = when (spec.balance) {
            Balance.VERSES -> verseWeights()
            Balance.MINUTES -> minutesWeights()
        }
        val groups = when {
            spec.days != null && spec.days > 0 -> PlanSplitter.split(spec.chapters, spec.days, weight)
            spec.chaptersPerDay != null && spec.chaptersPerDay > 0 ->
                PlanSplitter.split(spec.chapters, PlanSplitter.daysForChaptersPerDay(spec.chapters.size, spec.chaptersPerDay), weight)
            else -> emptyList()
        }
        val names = bookNames()
        return PlanSplitter.toPlan(
            "preview", spec.name, describe(spec.chapters, names), "edit_note", groups, { names[it] ?: "Book $it" },
        )
    }

    private fun describe(chapters: List<ChapterRef>, names: Map<Int, String>): String {
        val books = chapters.map { it.book }.distinct()
        val label = if (books.size <= 3) books.joinToString(", ") { names[it] ?: "" } else "${books.size} books"
        return "$label: ${chapters.size} chapters"
    }

    /** Saves a built plan under a fresh id and returns it. */
    suspend fun saveCustom(plan: Plan): Plan {
        val saved = plan.copy(id = "custom-" + UUID.randomUUID().toString().take(8), custom = true)
        planDao.putCustom(CustomPlanEntity(saved.id, saved.name, saved.description, saved.icon, PlanJson.encode(saved), clock.nowMs()))
        return saved
    }

    suspend fun deleteCustom(id: String) = planDao.deleteCustomPlan(id)

    // ----- sharing ----------------------------------------------------------------------------------------------

    /** [plan] as WordWideWeb plan JSON, for sending a custom plan to someone. */
    fun encodePlan(plan: Plan): String = PlanJson.encode(plan)

    /** A custom plan received as JSON, or null when it is not a valid plan. Nothing is saved. */
    suspend fun parseCustom(json: String): Plan? = parse(json, custom = true)

    /** Adds a plan received from someone else under its own id, so their check-ins keep matching it. */
    suspend fun importCustom(plan: Plan) {
        val saved = plan.copy(custom = true)
        planDao.putCustom(CustomPlanEntity(saved.id, saved.name, saved.description, saved.icon, PlanJson.encode(saved), clock.nowMs()))
    }

    companion object {
        /** Display order of the bundled plans. */
        val ORDER = listOf("bible-in-a-year", "chronological", "new-testament-90", "gospels-30", "psalms-proverbs-31", "nt-5x5x5")
    }
}
