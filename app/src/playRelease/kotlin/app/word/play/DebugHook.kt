package app.word.play

import android.content.Context
import com.google.firebase.auth.FirebaseAuth

/** Release builds have no debug hook: this stub keeps the emulator-sign-in code out of the shipped app. */
internal object DebugHook {
    fun config(context: Context): DebugConfig? = null
    suspend fun autoSignIn(context: Context, auth: FirebaseAuth) = Unit
}
