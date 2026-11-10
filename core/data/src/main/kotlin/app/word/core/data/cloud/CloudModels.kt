package app.word.core.data.cloud

import kotlinx.coroutines.flow.Flow

/**
 * A note as it travels between devices. Mirrors the stored note, including [deleted] (a deleted note stays as a
 * tombstone so the deletion reaches every device) and [updated], which decides which copy wins.
 */
data class SyncNote(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val anchorStart: Int?,
    val anchorEnd: Int?,
    val tags: List<String>,
    val created: Long,
    val updated: Long,
    val deleted: Boolean,
    val day: String? = null,
    val planId: String? = null,
    val planDay: Int? = null,
)

// ----- accounts ----------------------------------------------------------------------------------------------------

sealed interface AuthState {
    /** This build has no Firebase project behind it, so there is nothing to sign in to. */
    data object NotConfigured : AuthState

    data object SignedOut : AuthState

    data class SignedIn(val uid: String, val email: String?, val emailVerified: Boolean) : AuthState
}

/** Why an account action failed, in terms the screen can explain. */
enum class AuthProblem {
    WRONG_CREDENTIALS, INVALID_EMAIL, WEAK_PASSWORD, EMAIL_IN_USE, NO_ACCOUNT, NETWORK, TOO_MANY_ATTEMPTS,
    NEEDS_RECENT_SIGN_IN, NOT_CONFIGURED,

    /** The email already has an account that signs in another way (for example a password). */
    USE_OTHER_SIGN_IN,
    OTHER,
}

sealed interface AuthResult {
    data object Ok : AuthResult
    data class Failed(val problem: AuthProblem) : AuthResult
}

/** Email-and-password accounts. Implemented on Firebase Auth; see core:cloud. */
interface CloudAuth {
    val state: Flow<AuthState>

    suspend fun signIn(email: String, password: String): AuthResult
    suspend fun signUp(email: String, password: String): AuthResult

    /** Signs in with the ID token Google gave the app (see [GoogleSignIn]); creates the account on first use. */
    suspend fun signInWithGoogle(idToken: String): AuthResult
    suspend fun sendPasswordReset(email: String): AuthResult
    suspend fun sendVerificationEmail(): AuthResult

    /** Re-reads the signed-in user (for example after they confirmed their email) and publishes the new [state]. */
    suspend fun refresh()
    fun signOut()

    /** Deletes the account itself. Fails with [AuthProblem.NEEDS_RECENT_SIGN_IN] if the sign-in is too old. */
    suspend fun deleteAccount(): AuthResult
}

/** What came of asking the user to pick a Google account. */
sealed interface GoogleSignInResult {
    data class Token(val idToken: String) : GoogleSignInResult

    /** The user closed the account chooser. Not an error. */
    data object Cancelled : GoogleSignInResult

    /** The Firebase project has no web client ID for this app yet (no SHA-1 registered, or an old google-services.json). */
    data object NotSetUp : GoogleSignInResult

    data class Failed(val message: String) : GoogleSignInResult
}

/** Shows Google's account chooser and returns the signed ID token. Needs an Activity [Context]. */
interface GoogleSignIn {
    suspend fun requestIdToken(context: android.content.Context): GoogleSignInResult

    /** Forgets the chosen account so the chooser appears again next time (on sign out). */
    suspend fun clear()
}

// ----- notes -------------------------------------------------------------------------------------------------------

/** The user's notes in the cloud. One instance per signed-in user. */
interface RemoteNotes {
    /**
     * Every note in the cloud, then each change as it happens. A batch holds the notes that changed; the first batch is
     * the current state. Notes this device has written but the server has not yet confirmed are left out, so a device
     * never treats its own pending edit as news.
     */
    fun changes(): Flow<List<SyncNote>>

    suspend fun push(note: SyncNote): PushResult

    /** Removes every note in the cloud (when the account is deleted). */
    suspend fun deleteAll()
}

fun interface RemoteNotesFactory {
    fun create(uid: String): RemoteNotes
}

enum class PushResult {
    /** Written, or queued by the SDK to be written when the device is back online. */
    OK,

    /** The cloud holds a newer copy; it arrives through [RemoteNotes.changes], so there is nothing to do. */
    REJECTED_STALE,

    /** Something went wrong that is worth retrying later (usually no connection). */
    FAILED,

    /** The cloud refused the write outright, which means the project's access rules are not set up as the app expects. */
    DENIED,
}

/** This device's side of the sync. */
interface LocalNotes {
    /** Every note on this device including deleted ones, re-emitted whenever any of them changes. */
    val all: Flow<List<SyncNote>>

    /** Stores [note] if it is newer than what is here; returns whether it changed anything. */
    suspend fun applyRemote(note: SyncNote): Boolean
}

/** What the sync is doing, for the Account screen. */
data class SyncStatus(
    val running: Boolean = false,
    /** Edits sent but not yet confirmed. */
    val pending: Int = 0,
    val lastSyncedAt: Long? = null,
    /** Set when something needs attention; null when all is well. */
    val problem: String? = null,
)

// ----- backups -----------------------------------------------------------------------------------------------------

/** Describes the single backup kept per account. */
data class BackupMeta(val createdAt: Long, val appVersion: String, val rawBytes: Int, val packedBytes: Int, val chunks: Int)

/** Where the account's backup lives. Implemented on Firestore; see core:cloud. */
interface CloudBackupStore {
    suspend fun upload(uid: String, meta: BackupMeta, chunks: List<String>)
    suspend fun meta(uid: String): BackupMeta?

    /** The chunks of the stored backup in order, or null if there is none. */
    suspend fun download(uid: String): List<String>?
    suspend fun deleteAll(uid: String)
}
