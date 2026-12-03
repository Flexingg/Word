package app.word.play

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.firestoreSettings

/** Lazy, single initialisation of Firebase from [FirebaseConfig]; nothing is touched until the first call. */
internal object PlayFirebase {
    private var app: FirebaseApp? = null
    lateinit var auth: FirebaseAuth
        private set
    lateinit var firestore: FirebaseFirestore
        private set

    @Synchronized
    fun init(context: Context) {
        if (app != null) return
        val debug = DebugHook.config(context)
        val options = FirebaseOptions.Builder()
            .setApplicationId(FirebaseConfig.APP_ID)
            .setApiKey(FirebaseConfig.API_KEY)
            .setProjectId(debug?.projectId ?: FirebaseConfig.PROJECT_ID)
            .setStorageBucket(FirebaseConfig.STORAGE_BUCKET)
            .build()
        val a = FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(context, options)!!
        auth = FirebaseAuth.getInstance(a)
        firestore = FirebaseFirestore.getInstance(a)
        // Offline persistence: reads and queued writes survive going offline and restarts.
        firestore.firestoreSettings = firestoreSettings { setLocalCacheSettings(PersistentCacheSettings.newBuilder().build()) }
        if (debug != null) { // debug builds only: DebugHook.config is always null in release
            auth.useEmulator(debug.host, debug.authPort)
            firestore.useEmulator(debug.host, debug.firestorePort)
        }
        app = a
    }
}
