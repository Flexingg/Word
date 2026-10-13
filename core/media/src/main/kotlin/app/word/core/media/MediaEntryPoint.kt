package app.word.core.media

import app.word.core.data.AudioSettingsRepository
import app.word.core.data.ListeningEventSink
import app.word.core.data.ListeningProgressRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Lets the (non-Hilt) services reach the singleton graph. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface MediaEntryPoint {
    fun storage(): MediaStorage
    fun catalog(): AudioCatalog
    fun settings(): AudioSettingsRepository
    fun progress(): ListeningProgressRepository
    fun sink(): ListeningEventSink
    fun sleepTimer(): SleepTimerController
    fun events(): PlaybackEvents
    fun downloads(): AudioDownloads
    fun loops(): VerseLoopStore
}
