package app.word.core.sync

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The signed-in cloud account (play builds only). */
data class Account(
    val uid: String,
    val displayName: String?,
    val email: String?,
    val photoUrl: String?,
)

sealed interface SignInResult {
    data object Success : SignInResult
    data object Cancelled : SignInResult
    data class Failed(val message: String) : SignInResult
}

/**
 * Sign-in state and actions. Flavor-neutral: the `play` flavor binds a Firebase Auth + Credential Manager
 * implementation, the `foss` flavor [NoopAccountManager].
 */
interface AccountManager {
    /** False in the foss build: there is no account to manage and the UI shows a single explanatory line. */
    val isAvailable: Boolean

    /** The signed-in account, or null. */
    val account: StateFlow<Account?>

    /** Shows the Google account chooser (Credential Manager) over [activityContext] and signs in to Firebase. */
    suspend fun signInWithGoogle(activityContext: Context): SignInResult

    /** Signs out. Local data stays; sync stops and its bookkeeping is cleared so the next sign-in merges again. */
    suspend fun signOut()

    /** Where the user deletes the account and its cloud data. */
    val deleteAccountUrl: String get() = DELETE_ACCOUNT_URL

    companion object {
        const val DELETE_ACCOUNT_URL = "https://cor925.com/delete-account"
    }
}

data class SyncStatus(
    val syncing: Boolean = false,
    /** Epoch ms of the last completed sync, or null. */
    val lastSyncedAt: Long? = null,
    /** A short message about the last failure, or null. */
    val error: String? = null,
    /** Local changes still waiting to be uploaded. */
    val pending: Int = 0,
)

/** Keeps Room and the cloud in step. `play` binds the Firestore implementation, `foss` [NoopSyncBackend]. */
interface SyncBackend {
    val isAvailable: Boolean
    val status: StateFlow<SyncStatus>

    /** Called once from Application.onCreate. Must be cheap and never block the main thread. */
    fun start()

    /** Pull remote changes and push local ones now. Does nothing when signed out. */
    suspend fun syncNow()
}

object NoopAccountManager : AccountManager {
    override val isAvailable = false
    override val account: StateFlow<Account?> = MutableStateFlow(null)
    override suspend fun signInWithGoogle(activityContext: Context): SignInResult = SignInResult.Failed("Cloud sync is not part of this build")
    override suspend fun signOut() = Unit
}

object NoopSyncBackend : SyncBackend {
    override val isAvailable = false
    override val status: StateFlow<SyncStatus> = MutableStateFlow(SyncStatus())
    override fun start() = Unit
    override suspend fun syncNow() = Unit
}

// ----- the remote side, implemented over Firestore in the play flavor ---------------------------------------------

/**
 * A Firestore document as the engine sees it. [fields] are the data fields only (timestamps already converted:
 * `created`, `updated` and `deleted` are separate). Numbers are Long or Double, lists are List, maps are Map.
 */
data class RemoteDoc(
    val id: String,
    val fields: Map<String, Any?>,
    val created: Long?,
    val updated: Long,
    val deleted: Boolean,
)

/**
 * One document write. The store merges [fields] into the document (`set` with `mergeFields`), sets
 * `updated = serverTimestamp()` and `deleted`, and `created` when [created] is non-null. A null value in [fields]
 * deletes that field.
 */
data class RemoteWrite(
    val collection: String,
    val id: String,
    val fields: Map<String, Any?>,
    val deleted: Boolean,
    val created: Long?,
)

data class Profile(val displayName: String?, val email: String?, val photoUrl: String?)

interface RemoteStore {
    /** Documents of [collection] with `updated > sinceMs`, oldest first (single-field order, no composite index). */
    suspend fun fetchChanged(collection: String, sinceMs: Long): List<RemoteDoc>

    /** Commits the writes (batched). Throws if any fails. */
    suspend fun write(writes: List<RemoteWrite>)

    /** Live changes of documents with `updated > sinceMs`; the callback gets each new or changed batch. */
    fun listen(collection: String, sinceMs: Long, onDocs: (List<RemoteDoc>) -> Unit, onError: (Throwable) -> Unit): AutoCloseable

    /** The `users/{uid}/apps/word` document's raw fields, or null if it does not exist yet. */
    suspend fun readSettings(): Map<String, Any?>?
    fun listenSettings(onChange: (Map<String, Any?>) -> Unit, onError: (Throwable) -> Unit): AutoCloseable

    /** Deep merge of [fields] into the settings document (nested maps merge, other fields are never touched). */
    suspend fun mergeSettings(fields: Map<String, Any?>)

    /** Creates `users/{uid}` (createdAt only on create) or refreshes the profile fields; `apps.word = true`. */
    suspend fun ensureProfile(profile: Profile)
}

/** Process-level foreground/background callbacks (main thread registration is handled here). */
object AppForeground {
    fun observe(onForeground: () -> Unit, onBackground: () -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = onForeground()
                override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = onBackground()
            })
        }
    }
}
