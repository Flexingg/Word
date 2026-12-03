package app.word.play

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.File

/**
 * DEBUG BUILDS ONLY (this file lives in the playDebug source set; playRelease has a no-op stub).
 *
 * Real Google sign-in cannot be automated, so for end-to-end tests the app can be pointed at the local Firebase
 * emulators and signed in with an emulator email/password test account. Opt in by writing
 * `files/debug-sync.json` into the app's private storage before launching it:
 *
 *   adb shell run-as com.cor925.word sh -c 'cat > files/debug-sync.json' <<< \
 *     '{"host":"10.0.2.2","authPort":9600,"firestorePort":9601,"projectId":"demo-cor925","email":"a@b.test","password":"pw12345"}'
 *
 * Without that file the debug build behaves like release (real Firebase, real Google sign-in).
 */
internal object DebugHook {
    private const val FILE = "debug-sync.json"

    fun config(context: Context): DebugConfig? = runCatching {
        val f = File(context.filesDir, FILE)
        if (!f.isFile) return null
        val o = JSONObject(f.readText())
        DebugConfig(
            host = o.optString("host", "10.0.2.2"),
            authPort = o.getInt("authPort"),
            firestorePort = o.getInt("firestorePort"),
            projectId = o.optString("projectId", "demo-cor925"),
            email = o.getString("email"),
            password = o.getString("password"),
        )
    }.getOrNull()

    suspend fun autoSignIn(context: Context, auth: FirebaseAuth) {
        val c = config(context) ?: return
        if (auth.currentUser != null) return
        try {
            auth.signInWithEmailAndPassword(c.email, c.password).await()
        } catch (_: Exception) {
            auth.createUserWithEmailAndPassword(c.email, c.password).await()
        }
    }
}
