package app.word.play

/**
 * Firebase project `cor-1-9-25` (Cor925), Android app `com.cor925.word`. These are public identifiers (they ship in
 * every APK and in google-services.json), so they are plain constants: no google-services Gradle plugin is needed,
 * which also keeps the foss variant free of it.
 */
internal object FirebaseConfig {
    const val PROJECT_ID = "cor-1-9-25"
    const val APP_ID = "1:83345790157:android:d2d813719b0104d7208584"
    const val API_KEY = "AIzaSyD8ueK7mQ3ayu3yOiunLRHPOBoFy4qfmwc"
    const val STORAGE_BUCKET = "cor-1-9-25.firebasestorage.app"

    /** The web OAuth client (client_type 3): the `serverClientId` of Sign in with Google. */
    const val WEB_CLIENT_ID = "83345790157-6ogmjulner6bk7g85mu2q0h96h69fg4f.apps.googleusercontent.com"
}

/** Points the debug build at local Firebase emulators (see DebugHook in the playDebug source set). */
internal data class DebugConfig(
    val host: String,
    val authPort: Int,
    val firestorePort: Int,
    val projectId: String,
    val email: String,
    val password: String,
)
