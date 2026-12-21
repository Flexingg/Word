package app.word

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.word.core.data.AppearanceSettings
import app.word.core.data.AppearanceSettingsRepository
import app.word.core.designsystem.WordTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.media.PlaybackEvent
import app.word.core.media.PlaybackEvents
import app.word.nav.WordApp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var playbackEvents: PlaybackEvents
    @Inject lateinit var appearance: AppearanceSettingsRepository

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* playback works either way */ }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(shareToSearch(intent))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        setIntent(shareToSearch(intent))
        super.onCreate(savedInstanceState)
        // POST_NOTIFICATIONS is requested on first play (Android 13+).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                playbackEvents.events.collect { e ->
                    if (e is PlaybackEvent.RequestNotificationPermission && Build.VERSION.SDK_INT >= 33) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
        // Android 12+: the system splash is a plain black frame with no icon, identical to the intro's first frame, so drop it
        // at once and let WordIntro be the only launch animation.
        if (Build.VERSION.SDK_INT >= 31) splashScreen.setOnExitAnimationListener { it.remove() }
        val playIntro = savedInstanceState == null && intent.action == Intent.ACTION_MAIN
        setContent {
            val look by appearance.settings.collectAsStateWithLifecycle(AppearanceSettings())
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val darkTheme = when (look.themeMode) {
                app.word.core.model.ThemeMode.SYSTEM -> systemDark
                app.word.core.model.ThemeMode.LIGHT -> false
                app.word.core.model.ThemeMode.DARK, app.word.core.model.ThemeMode.AMOLED -> true
            }
            val amoled = look.themeMode == app.word.core.model.ThemeMode.AMOLED
            WordTheme(
                darkTheme = darkTheme,
                amoled = amoled,
                themeColor = look.themeColor,
                colorStyle = look.colorStyle,
                uiSize = look.uiSize,
                reduceTransparency = look.reduceTransparency,
            ) {
                var intro by rememberSaveable { mutableStateOf(playIntro) }
                Box {
                    WordApp()
                    if (intro) WordIntro(onDone = { intro = false })
                }
            }
        }
    }
}

/** Max characters of shared text carried into Search. */
private const val MAX_SHARED_QUERY = 200

/**
 * Share target: ACTION_SEND text/plain becomes a `word://search?query=` view intent, so navigation's deep-link
 * handling opens Search prefilled. Anything else is returned untouched.
 */
internal fun shareToSearch(intent: Intent): Intent {
    if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return intent
    val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.take(MAX_SHARED_QUERY)
    val uri = Uri.Builder().scheme("word").authority("search")
        .apply { if (!text.isNullOrEmpty()) appendQueryParameter("query", text) }.build()
    return Intent(intent).setAction(Intent.ACTION_VIEW).setData(uri).setType(null)
}
