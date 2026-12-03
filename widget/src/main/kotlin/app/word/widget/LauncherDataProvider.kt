package app.word.widget

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import app.word.core.data.launcher.LauncherSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Word's reading habit, verse of the day and where to continue, for launchers, as Omalauncher's
 * `android.app("com.cor925.word")` reads them: its contract is docs/APP_DATA.md in Omalauncher's repository.
 * call("read") answers `ask` until the user allows the calling launcher in Settings → Launchers, and otherwise `ok`
 * with [LauncherSummary]'s JSON, from what's on the phone (the same data Word's own widgets show). Word has no app
 * lock, so it never answers `locked`.
 */
class LauncherDataProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "read") return null
        val context = context ?: return null
        // Android checks the package against the caller's uid.
        val caller = callingPackage ?: return null
        val ep = entryPoint(context)
        val out = Bundle().apply {
            putInt("contract", CONTRACT)
            putString("allow", ALLOW_LINK)
        }
        val access = ep.launcherAccess()
        if (!access.allowed(caller)) {
            access.asked(caller)
            return out.apply { putString("status", "ask") }
        }
        val json = runBlocking {
            val stats = ep.habit().snapshot()
            val verse = runCatching { ep.verseOfDay().forDate(stats.today) }.getOrNull()
            val target = ep.continues().target.first()
            val book = runCatching { ep.bible().book(target.book)?.name }.getOrNull()
            LauncherSummary.json(stats, verse, target, book)
        }
        return out.apply {
            putString("status", "ok")
            putString("json", json)
        }
    }

    // Answers call() alone: there are no rows to query or change.
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val CONTRACT = 1
        const val ALLOW_LINK = "word://settings"
    }
}
