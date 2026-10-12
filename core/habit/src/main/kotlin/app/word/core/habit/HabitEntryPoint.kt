package app.word.core.habit

import app.word.core.data.BibleRepository
import app.word.core.data.ContinueRepository
import app.word.core.data.HabitRepository
import app.word.core.data.HabitSettingsRepository
import app.word.core.data.PlanRepository
import app.word.core.media.PlaybackController
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Lets the workers and the broadcast receiver reach the singleton graph. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface HabitEntryPoint {
    fun playback(): PlaybackController
    fun habitSettings(): HabitSettingsRepository
    fun habit(): HabitRepository
    fun plans(): PlanRepository
    fun continues(): ContinueRepository
    fun bible(): BibleRepository
    fun scheduler(): ReminderScheduler
}
