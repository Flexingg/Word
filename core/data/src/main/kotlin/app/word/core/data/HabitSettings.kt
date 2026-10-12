package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.word.core.model.habit.DailyGoal
import app.word.core.model.habit.GoalType
import app.word.core.model.habit.StreakRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

enum class ReminderTimeMode { AUTO, FIXED }

data class HabitSettings(
    val goal: DailyGoal = DailyGoal.DEFAULT,
    /** Default is the gentle one: any time in the Word keeps the streak. */
    val streakRule: StreakRule = StreakRule.ANY_ACTIVITY,
    val remindersEnabled: Boolean = true,
    /** AUTO learns the time from the last 14 days of sessions (07:30 until there is enough data). */
    val reminderMode: ReminderTimeMode = ReminderTimeMode.AUTO,
    val fixedReminder: LocalTime = LocalTime.of(7, 30),
    val weeklySummary: Boolean = true,
    /** The user chose "not now" for the notification permission prompt. */
    val notificationPromptDismissed: Boolean = false,
) {
    companion object {
        val MINUTE_CHOICES = listOf(3, 5, 10, 15, 20, 30, 45, 60)
        val CHAPTER_CHOICES = listOf(1, 2, 3, 4, 5)
    }
}

/** Where the user last read or listened, to choose the mode of the Continue card. */
enum class LastMode { READ, LISTEN }

@Singleton
class HabitSettingsRepository @Inject constructor(@HabitStore private val store: DataStore<Preferences>) {
    val settings: Flow<HabitSettings> = store.data.map { p ->
        HabitSettings(
            goal = DailyGoal(
                type = p[GOAL_TYPE]?.let { runCatching { GoalType.valueOf(it) }.getOrNull() } ?: GoalType.MINUTES,
                value = (p[GOAL_VALUE] ?: 5).coerceAtLeast(1),
            ),
            streakRule = p[STREAK_RULE]?.let { runCatching { StreakRule.valueOf(it) }.getOrNull() } ?: StreakRule.ANY_ACTIVITY,
            remindersEnabled = p[REMINDERS] ?: true,
            reminderMode = p[REMINDER_MODE]?.let { runCatching { ReminderTimeMode.valueOf(it) }.getOrNull() } ?: ReminderTimeMode.AUTO,
            fixedReminder = (p[REMINDER_MINUTES] ?: (7 * 60 + 30)).coerceIn(0, 24 * 60 - 1).let { LocalTime.of(it / 60, it % 60) },
            weeklySummary = p[WEEKLY] ?: true,
            notificationPromptDismissed = p[PROMPT_DISMISSED] ?: false,
        )
    }

    suspend fun current(): HabitSettings = settings.first()

    suspend fun setGoal(goal: DailyGoal) = store.edit {
        it[GOAL_TYPE] = goal.type.name
        it[GOAL_VALUE] = goal.value.coerceAtLeast(1)
    }

    suspend fun setStreakRule(rule: StreakRule) = store.edit { it[STREAK_RULE] = rule.name }
    suspend fun setRemindersEnabled(on: Boolean) = store.edit { it[REMINDERS] = on }
    suspend fun setReminderMode(mode: ReminderTimeMode) = store.edit { it[REMINDER_MODE] = mode.name }
    suspend fun setFixedReminder(t: LocalTime) = store.edit { it[REMINDER_MINUTES] = t.hour * 60 + t.minute }
    suspend fun setWeeklySummary(on: Boolean) = store.edit { it[WEEKLY] = on }
    suspend fun setNotificationPromptDismissed(v: Boolean) = store.edit { it[PROMPT_DISMISSED] = v }

    val lastMode: Flow<LastMode?> = store.data.map { p -> p[LAST_MODE]?.let { runCatching { LastMode.valueOf(it) }.getOrNull() } }
    suspend fun setLastMode(m: LastMode) = store.edit { it[LAST_MODE] = m.name }

    /** Day (epoch day) of the last reminder / weekly summary notification, so each is posted at most once a day. */
    suspend fun lastReminderDay(): Long = store.data.first()[LAST_REMINDER_DAY] ?: -1L
    suspend fun setLastReminderDay(day: Long) = store.edit { it[LAST_REMINDER_DAY] = day }
    suspend fun lastWeeklyDay(): Long = store.data.first()[LAST_WEEKLY_DAY] ?: -1L
    suspend fun setLastWeeklyDay(day: Long) = store.edit { it[LAST_WEEKLY_DAY] = day }

    private companion object {
        val GOAL_TYPE = stringPreferencesKey("goal_type")
        val GOAL_VALUE = intPreferencesKey("goal_value")
        val STREAK_RULE = stringPreferencesKey("streak_rule")
        val REMINDERS = booleanPreferencesKey("reminders_enabled")
        val REMINDER_MODE = stringPreferencesKey("reminder_mode")
        val REMINDER_MINUTES = intPreferencesKey("reminder_minutes")
        val WEEKLY = booleanPreferencesKey("weekly_summary")
        val PROMPT_DISMISSED = booleanPreferencesKey("notification_prompt_dismissed")
        val LAST_MODE = stringPreferencesKey("last_mode")
        val LAST_REMINDER_DAY = longPreferencesKey("last_reminder_day")
        val LAST_WEEKLY_DAY = longPreferencesKey("last_weekly_day")
    }
}
