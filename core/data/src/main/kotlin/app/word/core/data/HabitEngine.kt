package app.word.core.data

import app.word.core.database.user.UserDatabase
import app.word.core.model.habit.Milestone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps derived habit data up to date in the background: completes plan days when their chapters were read or
 * listened, records milestones when they are reached, and announces changes for widgets.
 * Started once from the Application.
 */
@OptIn(FlowPreview::class)
@Singleton
class HabitEngine @Inject constructor(
    private val db: UserDatabase,
    private val plans: PlanRepository,
    private val habit: HabitRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    private val _newMilestones = MutableSharedFlow<List<Milestone>>(extraBufferCapacity = 4)

    /** Emits milestones as they are first reached. */
    val newMilestones: SharedFlow<List<Milestone>> = _newMilestones.asSharedFlow()

    /** Emits (debounced) after sessions, progress or plan data changed: refresh widgets and the like. */
    val changes: Flow<Set<String>> =
        db.invalidationTracker.createFlow("sessions", "chapter_progress", "plan_progress", "plans_subscribed", "milestones")
            .debounce(1_500)

    fun start() {
        if (started) return
        started = true
        scope.launch {
            db.invalidationTracker.createFlow("sessions", "chapter_progress", "plan_progress", "plans_subscribed", "plan_overrides")
                .debounce(1_000)
                .collect { sync() }
        }
    }

    /** One pass; idempotent. */
    suspend fun sync() {
        try {
            plans.autoComplete()
            val fresh = habit.detectMilestones()
            if (fresh.isNotEmpty()) _newMilestones.tryEmit(fresh)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // best effort: the next change triggers another pass
        }
    }
}
