package app.word.core.sync

import app.word.core.data.AppearanceSettingsRepository
import app.word.core.data.AudioSettingsRepository
import app.word.core.data.HabitSettingsRepository
import app.word.core.data.LastMode
import app.word.core.data.ReaderPosition
import app.word.core.data.ReaderPositionRepository
import app.word.core.data.ReaderSettingsRepository
import app.word.core.data.ReminderTimeMode
import app.word.core.model.habit.DailyGoal
import app.word.core.model.habit.GoalType
import app.word.core.model.habit.StreakRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Syncs the DataStore settings that exist on the web too (habit goal and streak rule, reminders, reader typography,
 * audio, reduce-transparency, reading position, last mode) with the `users/{uid}/apps/word` document.
 *
 * Three-way per key against [BASE_KEY] (what both sides held after the last reconcile): a key changed only locally
 * is pushed, changed only remotely is applied, changed on both sides keeps the local value. The very first time
 * (no base) the cloud value wins where it has one and local values fill the gaps. The reading position is the
 * exception: the newest `updatedAt` wins. Pushes are merge writes of only our keys, so nothing else in the document
 * (theme, font family, unknown fields) is ever clobbered.
 */
@Singleton
class SettingsSync @Inject constructor(
    private val habit: HabitSettingsRepository,
    private val reader: ReaderSettingsRepository,
    private val audio: AudioSettingsRepository,
    private val appearance: AppearanceSettingsRepository,
    private val positions: ReaderPositionRepository,
) {
    /** Emits whenever a synced local setting may have changed. */
    val localChanges: Flow<Unit> = combine(
        habit.settings, habit.lastMode, reader.settings, audio.settings, appearance.settings, positions.position, positions.updatedAt,
    ) { _ -> }

    suspend fun readLocal(): Map<String, Any?> {
        val h = habit.settings.first()
        val r = reader.settings.first()
        val a = audio.settings.first()
        val ap = appearance.settings.first()
        val p = positions.position.first()
        val pAt = positions.updatedAt.first()
        val out = LinkedHashMap<String, Any?>()
        out["habit.goalType"] = h.goal.type.name.lowercase()
        out["habit.goalValue"] = h.goal.value.toLong()
        out["habit.streakRule"] = h.streakRule.name.lowercase()
        out["habit.remindersEnabled"] = h.remindersEnabled
        out["habit.reminderMode"] = h.reminderMode.name.lowercase()
        out["habit.fixedReminderMinute"] = (h.fixedReminder.hour * 60 + h.fixedReminder.minute).toLong()
        out["habit.weeklySummary"] = h.weeklySummary
        out["reader.fontSize"] = SettingsMapper.round2(r.fontSizeSp)
        out["reader.lineHeight"] = SettingsMapper.round2(r.lineHeightMultiplier)
        out["reader.showVerseNumbers"] = r.showVerseNumbers
        out["reader.showHeadings"] = r.showHeadings
        out["reader.strongsTap"] = r.strongsTapEnabled
        out["reader.followAlong"] = r.followAlong
        out["audio.continuous"] = a.continuousPlay
        out["audio.speed"] = SettingsMapper.round2(a.speed)
        out["appearance.reduceTransparency"] = ap.reduceTransparency
        habit.lastMode.first()?.let { out[SettingsMapper.LAST_MODE] = it.name.lowercase() }
        if (pAt > 0) {
            out[SettingsMapper.POSITION] = mapOf(
                "book" to p.book.toLong(), "chapter" to p.chapter.toLong(), "verse" to p.verse.toLong(),
                "scrollOffset" to p.scrollOffset.toLong(), "updatedAt" to pAt,
            )
        }
        return out
    }

    private suspend fun applyLocal(v: Map<String, Any?>) {
        fun s(k: String) = v[k] as? String
        fun b(k: String) = v[k] as? Boolean
        fun n(k: String) = (v[k] as? Number)

        if ("habit.goalType" in v || "habit.goalValue" in v) {
            val cur = habit.current().goal
            habit.setGoal(
                DailyGoal(
                    s("habit.goalType")?.let { runCatching { GoalType.valueOf(it.uppercase()) }.getOrNull() } ?: cur.type,
                    n("habit.goalValue")?.toInt() ?: cur.value,
                ),
            )
        }
        s("habit.streakRule")?.let { r -> runCatching { StreakRule.valueOf(r.uppercase()) }.getOrNull()?.let { habit.setStreakRule(it) } }
        b("habit.remindersEnabled")?.let { habit.setRemindersEnabled(it) }
        s("habit.reminderMode")?.let { r -> runCatching { ReminderTimeMode.valueOf(r.uppercase()) }.getOrNull()?.let { habit.setReminderMode(it) } }
        n("habit.fixedReminderMinute")?.toInt()?.let { habit.setFixedReminder(LocalTime.of(it / 60, it % 60)) }
        b("habit.weeklySummary")?.let { habit.setWeeklySummary(it) }
        n("reader.fontSize")?.let { reader.setFontSize(it.toFloat()) }
        n("reader.lineHeight")?.let { reader.setLineHeight(it.toFloat()) }
        b("reader.showVerseNumbers")?.let { reader.setShowVerseNumbers(it) }
        b("reader.showHeadings")?.let { reader.setShowHeadings(it) }
        b("reader.strongsTap")?.let { reader.setStrongsTap(it) }
        b("reader.followAlong")?.let { reader.setFollowAlong(it) }
        b("audio.continuous")?.let { audio.setContinuousPlay(it) }
        n("audio.speed")?.let { audio.setSpeed(it.toFloat()) }
        b("appearance.reduceTransparency")?.let { appearance.setReduceTransparency(it) }
        s(SettingsMapper.LAST_MODE)?.let { m -> runCatching { LastMode.valueOf(m.uppercase()) }.getOrNull()?.let { habit.setLastMode(it) } }
        @Suppress("UNCHECKED_CAST")
        (v[SettingsMapper.POSITION] as? Map<String, Any?>)?.let { p ->
            positions.saveFromSync(
                ReaderPosition(p.int("book") ?: 1, p.int("chapter") ?: 1, p.int("verse") ?: 1, p.int("scrollOffset") ?: 0),
                p.long("updatedAt") ?: 0L,
            )
        }
    }

    /**
     * Reconciles local settings with [remoteRaw] (null = the document has no data yet). Returns the nested map to
     * merge-write to the cloud, or null when there is nothing to push.
     */
    suspend fun reconcile(remoteRaw: Map<String, Any?>?, store: DocStore): Map<String, Any?>? {
        val local = readLocal()
        val remote = SettingsMapper.fromDocument(remoteRaw)
        val base = loadBase(store)
        val apply = LinkedHashMap<String, Any?>()
        val push = LinkedHashMap<String, Any?>()
        val after = LinkedHashMap<String, Any?>() // what both sides hold once we are done

        for (key in SettingsMapper.KEYS) {
            val l = normalize(local[key]); val r = normalize(remote[key]); val b = normalize(base?.get(key))
            when {
                r == null -> if (l != null) { push[key] = l; after[key] = l }
                l == r -> after[key] = r
                base == null -> { apply[key] = r; after[key] = r }
                l != b && r == b -> { push[key] = l; after[key] = l }
                r != b && l == b -> { apply[key] = r; after[key] = r }
                else -> { push[key] = l; after[key] = l } // changed on both sides: this device wins
            }
        }
        val lp = local[SettingsMapper.POSITION] as? Map<*, *>
        val rp = remote[SettingsMapper.POSITION] as? Map<*, *>
        val lAt = (lp?.get("updatedAt") as? Number)?.toLong() ?: 0L
        val rAt = (rp?.get("updatedAt") as? Number)?.toLong() ?: 0L
        when {
            rp != null && rAt > lAt -> { apply[SettingsMapper.POSITION] = rp; after[SettingsMapper.POSITION] = rp }
            lp != null && lAt > rAt -> { push[SettingsMapper.POSITION] = lp; after[SettingsMapper.POSITION] = lp }
            lp != null -> after[SettingsMapper.POSITION] = lp
        }
        if (apply.isNotEmpty()) applyLocal(apply)
        saveBase(store, after)
        return if (push.isEmpty()) null else SettingsMapper.toDocument(push)
    }

    private fun loadBase(store: DocStore): Map<String, Any?>? {
        val json = store.meta(BASE_KEY) ?: return null
        return runCatching {
            val o = JSONObject(json)
            o.keys().asSequence().associateWith { k ->
                when (val v = o.get(k)) {
                    is JSONObject -> v.keys().asSequence().associateWith { kk -> v.get(kk).let { x -> if (x is Int) x.toLong() else x } }
                    is Int -> v.toLong()
                    else -> v
                }
            }
        }.getOrNull()
    }

    private fun saveBase(store: DocStore, values: Map<String, Any?>) {
        val o = JSONObject()
        for ((k, v) in values) o.put(k, if (v is Map<*, *>) JSONObject(v.entries.associate { it.key.toString() to it.value }) else v)
        store.setMeta(BASE_KEY, o.toString())
    }

    companion object {
        const val BASE_KEY = "settingsBase"
    }
}
