package app.word

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Cold start: boots the real [WordApp] (Hilt graph, the bundled Bible database, a fresh user database) and
 * [MainActivity] the way a launcher tap does, then runs the first few seconds of frames (intro included). A
 * startup crash from a new dependency, a bad Hilt binding or a database problem fails CI here instead of on a phone.
 *
 * Needs the real tools/pipeline/out/bible.db, like BibleDatabaseAssetTest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xxhdpi")
class LaunchTest {
    @Test fun coldStartDoesNotCrash() {
        val crashes = CopyOnWriteArrayList<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crashes += e }
        val app = ApplicationProvider.getApplicationContext<Application>()
        // Robolectric hands onServiceConnected a null name for the media session service; skip that fake bind.
        shadowOf(app).declareComponentUnbindable(ComponentName("com.cor925.word", "app.word.core.media.PlaybackService"))

        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        Robolectric.buildActivity(MainActivity::class.java, launch).setup()
        val looper = shadowOf(Looper.getMainLooper())
        repeat(40) {
            looper.idleFor(Duration.ofMillis(100))
            Thread.sleep(25) // let background work (database, view-models) run too
        }

        // Robolectric does not run androidx.startup, so WorkManager reports itself uninitialised. That is a
        // test-environment artefact (the real manifest registers its initializer), not an app crash.
        val real = crashes.filterNot { "WorkManager is not initialized" in it.message.orEmpty() }
        assertTrue("App crashed on cold start: $real", real.isEmpty())
    }
}
