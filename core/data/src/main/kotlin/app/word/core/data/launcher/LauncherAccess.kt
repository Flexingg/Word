package app.word.core.data.launcher

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A launcher that asked to read Word's summary: [label] is its name on the phone, or its package when it has none. */
data class LauncherApp(val pkg: String, val label: String, val allowed: Boolean)

/**
 * Which launchers may read Word's summary, like Omalauncher's `android.app("com.cor925.word")` widgets. None may until
 * the user allows it in Settings → Launchers; one that tries is remembered as having asked, so it can be listed there
 * by name. Kept in the app's private storage (the app opts out of backups).
 */
@Singleton
class LauncherAccess @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("launchers", Context.MODE_PRIVATE)
    private val _apps = MutableStateFlow(load())

    /** Every launcher that asked or was allowed, with whether it's allowed. */
    val apps: StateFlow<List<LauncherApp>> = _apps.asStateFlow()

    /** Whether [pkg] may read the summary. Called from the provider's binder thread: never suspends. */
    fun allowed(pkg: String): Boolean = pkg in set(ALLOWED)

    /** [pkg] asked without being allowed: remembered, to list it. */
    fun asked(pkg: String) {
        synchronized(this) {
            val asked = set(ASKED)
            if (pkg in asked) return
            prefs.edit().putStringSet(ASKED, asked + pkg).apply()
        }
        _apps.value = load()
    }

    fun setAllowed(pkg: String, allowed: Boolean) {
        synchronized(this) {
            val set = set(ALLOWED)
            prefs.edit()
                .putStringSet(ALLOWED, if (allowed) set + pkg else set - pkg)
                .putStringSet(ASKED, set(ASKED) + pkg)
                .apply()
        }
        _apps.value = load()
        launcherDataChanged(context)
    }

    private fun set(key: String): Set<String> = prefs.getStringSet(key, emptySet()).orEmpty().toSet()

    private fun load(): List<LauncherApp> {
        val allowed = set(ALLOWED)
        return (allowed + set(ASKED)).sorted().map { LauncherApp(it, label(it), it in allowed) }
    }

    /** A launcher that used the provider is visible to this app, so its name can be shown. */
    private fun label(pkg: String): String = try {
        context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() }
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    private companion object {
        const val ALLOWED = "allowed"
        const val ASKED = "asked"
    }
}

/** Launchers showing Word's summary read it again: after reading or listening, a new day, or an allowed launcher. */
fun launcherDataChanged(context: Context) {
    runCatching { context.contentResolver.notifyChange(Uri.parse("content://${context.packageName}.omalauncher/data"), null) }
}
