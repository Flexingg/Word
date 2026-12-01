package app.word.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.word.core.data.BibleRepository
import app.word.core.data.ContinueRepository
import app.word.core.data.HabitRepository
import app.word.core.data.VerseOfDayRepository
import app.word.core.data.launcher.LauncherAccess
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun habit(): HabitRepository
    fun verseOfDay(): VerseOfDayRepository
    fun continues(): ContinueRepository
    fun bible(): BibleRepository
    fun launcherAccess(): LauncherAccess
}

internal fun entryPoint(context: Context): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)

/** A VIEW intent for one of the app's word:// deep links. */
internal fun deepLink(context: Context, uri: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(context.packageName)
