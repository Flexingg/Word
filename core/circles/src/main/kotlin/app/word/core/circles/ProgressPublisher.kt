package app.word.core.circles

import app.word.core.data.BibleRepository
import app.word.core.data.HabitClock
import app.word.core.data.HabitRepository
import app.word.core.data.PlanRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps `circles/{cid}/progress/{uid}` current while the user shares progress with a circle. It is event driven, not
 * a poll: the habit stats flow emits when a reading is logged (or at midnight), the summary is compared with the last
 * one written and a write happens only when it changed (debounced, so a reading session is one write, not many).
 * Nothing at all is collected while no circle has progress sharing on. While `shares.memory` is on for a circle, its progress doc also carries the memorized count of each circle catechism the member learned. Started from Application.onCreate.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@Singleton
class ProgressPublisher @Inject constructor(
    private val repo: CirclesRepository,
    private val habit: HabitRepository,
    private val plans: PlanRepository,
    private val bible: BibleRepository,
    private val clock: HabitClock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var started = false
    private var bookNames: Map<Int, String>? = null

    fun start() {
        if (started || !repo.available) return
        started = true
        scope.launch {
            repo.progressTargets.flatMapLatest { targets ->
                if (targets.isEmpty()) emptyFlow()
                else combine(summaries(), repo.memorizedByCircle) { summary, counts -> Triple(targets, summary, counts) }
            }.catch { }.collect { (targets, summary, counts) ->
                // Memorized catechism counts go only to circles where the member shares their memory work.
                for ((cid, memoryOn) in targets) repo.writeProgress(cid, if (memoryOn) summary.copy(catechisms = counts[cid].orEmpty()) else summary)
            }
        }
    }

    private suspend fun names(): Map<Int, String> =
        bookNames ?: runCatching { bible.books().associate { it.id to it.name } }.getOrDefault(emptyMap()).also { if (it.isNotEmpty()) bookNames = it }

    private fun summaries(): Flow<ProgressSummary> =
        combine(habit.stats, plans.subscriptions) { stats, subs ->
            val zone = clock.zone()
            val names = names()
            val chapters = stats.chapterEvents
                .filter { java.time.Instant.ofEpochMilli(it.atMs).atZone(zone).toLocalDate() == stats.today }
                .sortedBy { it.atMs }
                .map { e -> "${names[e.chapterId / 1000] ?: "Book ${e.chapterId / 1000}"} ${e.chapterId % 1000}" }
            val plan = subs.firstOrNull { it.started && !it.isFinished }
            buildProgressSummary(
                ProgressInputs(
                    streak = stats.streak.current,
                    todayDone = stats.streak.todayDone,
                    todayChapters = chapters,
                    planName = plan?.plan?.name,
                    planDay = plan?.todayDay,
                    planDayDone = plan != null && plan.todayDay in plan.completedDays,
                ),
            )
        }.distinctUntilChanged().debounce(5_000)
}
