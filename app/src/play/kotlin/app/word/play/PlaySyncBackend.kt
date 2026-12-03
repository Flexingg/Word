package app.word.play

import android.content.Context
import app.word.core.database.user.UserDatabase
import app.word.core.sync.Account
import app.word.core.sync.AppForeground
import app.word.core.sync.CloudSyncFactory
import app.word.core.sync.CloudSyncSession
import app.word.core.sync.DocStore
import app.word.core.sync.Profile
import app.word.core.sync.SyncBackend
import app.word.core.sync.SyncScheduler
import app.word.core.sync.SyncStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Binds auth state to a [CloudSyncSession]: sign in -> profile doc, full merge, listeners while in the foreground,
 * debounced pushes, background catch-up via WorkManager. Sign out -> stop and forget the bookkeeping (local data
 * stays). Everything runs off the main thread.
 */
@Singleton
internal class PlaySyncBackend @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accounts: PlayAccountManager,
    private val factory: CloudSyncFactory,
    private val db: UserDatabase,
) : SyncBackend {
    override val isAvailable = true
    private val _status = MutableStateFlow(SyncStatus())
    override val status: StateFlow<SyncStatus> = _status

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var session: CloudSyncSession? = null
    private var sessionUid: String? = null
    @Volatile private var foreground = false
    @Volatile private var started = false

    override fun start() {
        if (started) return
        started = true
        AppForeground.observe(
            onForeground = { foreground = true; scope.launch { lock.withLock { session?.let { it.syncNow(); it.startLive() } } } },
            onBackground = { foreground = false; scope.launch { lock.withLock { session?.stopLive() } } },
        )
        scope.launch {
            try {
                PlayFirebase.init(context)
                accounts.attach { account -> scope.launch { onAccount(account) } }
                DebugHook.autoSignIn(context, PlayFirebase.auth) // debug builds only; a no-op in release
            } catch (t: Throwable) {
                _status.value = _status.value.copy(error = t.message ?: t.javaClass.simpleName)
            }
        }
    }

    private suspend fun onAccount(account: Account?) = lock.withLock {
        if (account?.uid == sessionUid && session != null) return@withLock
        session?.stop()
        session = null
        if (account == null) {
            if (sessionUid != null || DocStore(db).meta("uid") != null) {
                DocStore(db).resetBookkeeping() // sign-out: local data stays, the next sign-in merges again
            }
            sessionUid = null
            SyncScheduler.cancelAll(context)
            _status.value = SyncStatus()
            return@withLock
        }
        sessionUid = account.uid
        val remote = FirestoreRemoteStore(PlayFirebase.firestore, account.uid)
        val s = factory.create(
            uid = account.uid, remote = remote, scope = scope,
            onStatus = { _status.value = it },
            onOffline = { SyncScheduler.requestCatchUp(context) },
        )
        session = s
        runCatching { remote.ensureProfile(Profile(account.displayName, account.email, account.photoUrl)) }
        SyncScheduler.schedulePeriodic(context)
        s.syncNow()
        if (foreground) s.startLive()
    }

    override suspend fun syncNow() {
        val s = lock.withLock { session } ?: return
        s.syncNow()
    }
}
