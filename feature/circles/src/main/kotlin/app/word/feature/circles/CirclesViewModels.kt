package app.word.feature.circles

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.circles.Activity
import app.word.core.circles.Circle
import app.word.core.circles.CircleKind
import app.word.core.circles.CirclePrayer
import app.word.core.circles.CirclesRepository
import app.word.core.circles.Invite
import app.word.core.circles.InvitePreview
import app.word.core.circles.Member
import app.word.core.circles.MemberProgress
import app.word.core.circles.PrayerUpdate
import app.word.core.circles.Shares
import app.word.core.sync.Account
import app.word.core.sync.AccountManager
import app.word.core.sync.SignInResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private fun <T> Flow<T>.hot(scope: kotlinx.coroutines.CoroutineScope, initial: T): StateFlow<T> =
    catch { }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), initial)

/** Sign-in, shared by the screens that need an account. Uses the same manager as Settings > Account. */
private suspend fun signIn(accounts: AccountManager, context: Context, busy: MutableStateFlow<Boolean>, error: MutableStateFlow<String?>) {
    busy.value = true; error.value = null
    (accounts.signInWithGoogle(context) as? SignInResult.Failed)?.let { error.value = it.message }
    busy.value = false
}

@HiltViewModel
class CirclesListViewModel @Inject constructor(
    private val repo: CirclesRepository,
    private val accounts: AccountManager,
) : ViewModel() {
    val available = repo.available
    val account: StateFlow<Account?> = repo.account
    /** Null until the first answer arrives. */
    val circles: StateFlow<List<Circle>?> =
        combine<List<Circle>, Account?, List<Circle>?>(repo.circles, repo.account) { c, a -> if (a == null) emptyList() else c }
            .hot(viewModelScope, null)

    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _opened = Channel<String>(Channel.BUFFERED)
    /** The id of a circle that was just created, so the screen can open it. */
    val created = _opened.receiveAsFlow()

    fun signIn(context: Context) { viewModelScope.launch { signIn(accounts, context, busy, error) } }

    fun create(name: String, kind: CircleKind, shareEverything: Boolean) {
        viewModelScope.launch {
            repo.createCircle(name, kind, shareEverything)
                .onSuccess { _opened.send(it) }
                .onFailure { _messages.send(it.message ?: "Couldn't create the circle") }
        }
    }
}

data class CircleHomeState(
    val circle: Circle? = null,
    val loaded: Boolean = false,
    val members: List<Member> = emptyList(),
    val progress: Map<String, MemberProgress> = emptyMap(),
    val prayers: List<CirclePrayer> = emptyList(),
    val activity: List<Activity> = emptyList(),
    val myUid: String? = null,
)

@HiltViewModel
class CircleHomeViewModel @Inject constructor(handle: SavedStateHandle, private val repo: CirclesRepository) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    /** "prayer" when opened from a prayer reminder: the screen scrolls to the prayer list. */
    val section: String? = handle["section"]
    val state: StateFlow<CircleHomeState> = combine(
        repo.circle(cid), repo.members(cid), repo.progress(cid), repo.prayers(cid), repo.activity(cid),
    ) { c, m, p, pr, a ->
        CircleHomeState(c, true, m, p.associateBy { it.uid }, pr, a, repo.me?.uid)
    }.hot(viewModelScope, CircleHomeState(myUid = repo.me?.uid))

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init { viewModelScope.launch { repo.cleanupOldActivity(cid) } }

    private fun report(r: Result<*>) { r.exceptionOrNull()?.let { viewModelScope.launch { _messages.send(it.message ?: "That didn't work") } } }

    fun addPrayer(text: String, forWhom: String?) { viewModelScope.launch { report(repo.addPrayer(cid, text, forWhom)) } }
    fun iPrayed(p: CirclePrayer) { viewModelScope.launch { report(repo.iPrayed(cid, p.id)) } }
    fun react(item: Activity, emoji: String) { viewModelScope.launch { report(repo.react(item, emoji)) } }
}

data class CircleSettingsState(
    val circle: Circle? = null,
    val loaded: Boolean = false,
    val members: List<Member> = emptyList(),
    val invites: List<Invite> = emptyList(),
    val myUid: String? = null,
) {
    val me: Member? get() = members.firstOrNull { it.uid == myUid }
    val isOwner: Boolean get() = circle?.isOwner(myUid) == true
}

@HiltViewModel
class CircleSettingsViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CirclesRepository,
    private val prefs: app.word.core.circles.CirclesPrefs,
    private val reminderStore: app.word.core.circles.CircleReminderStore,
    private val reminderScheduler: app.word.core.circles.CircleReminderScheduler,
) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])

    /** "Pray for the Family list at 9pm" reminders for this circle (kept on this device). */
    val reminders = MutableStateFlow(reminderStore.forCircle(cid))
    private fun refreshReminders() { reminders.value = reminderStore.forCircle(cid).sortedBy { it.minuteOfDay } }
    fun addReminder(minuteOfDay: Int, days: Int) { reminderScheduler.add(cid, state.value.circle?.name ?: "circle", minuteOfDay, days); refreshReminders() }
    fun setReminder(r: app.word.core.circles.CircleReminder, on: Boolean) { reminderScheduler.setEnabled(r, on); refreshReminders() }
    fun removeReminder(r: app.word.core.circles.CircleReminder) { reminderScheduler.remove(r); refreshReminders() }

    /** Background notifications for this circle (on by default). */
    val notify = MutableStateFlow(prefs.notificationsOn(cid))
    fun setNotify(on: Boolean) { prefs.setNotificationsOn(cid, on); notify.value = on }
    val state: StateFlow<CircleSettingsState> = combine(repo.circle(cid), repo.members(cid), repo.invites(cid)) { c, m, i ->
        CircleSettingsState(c, true, m, i, repo.me?.uid)
    }.hot(viewModelScope, CircleSettingsState(myUid = repo.me?.uid))

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _left = Channel<Unit>(Channel.BUFFERED)
    val left = _left.receiveAsFlow()
    /** The link of the invite just created, for the share sheet. */
    val newLink = MutableStateFlow<String?>(null)

    private fun report(r: Result<*>) { r.exceptionOrNull()?.let { viewModelScope.launch { _messages.send(it.message ?: "That didn't work") } } }

    fun rename(name: String) { viewModelScope.launch { report(repo.rename(cid, name)) } }
    fun setShares(old: Shares, new: Shares) { viewModelScope.launch { report(repo.setShares(cid, old, new)) } }
    fun removeMember(uid: String) { state.value.circle?.let { c -> viewModelScope.launch { report(repo.removeMember(c, uid)) } } }
    fun setOwner(uid: String, owner: Boolean) { viewModelScope.launch { report(repo.setOwner(cid, uid, owner)) } }
    fun revoke(token: String) { viewModelScope.launch { report(repo.revokeInvite(cid, token)) } }

    fun createInvite() {
        val c = state.value.circle ?: return
        viewModelScope.launch { repo.createInvite(c).onSuccess { newLink.value = it }.onFailure { report(Result.failure<Unit>(it)) } }
    }

    fun leave() {
        val c = state.value.circle ?: return
        viewModelScope.launch { repo.leave(c).onSuccess { _left.send(Unit) }.onFailure { report(Result.failure<Unit>(it)) } }
    }
}

data class CirclePrayerState(
    val prayer: CirclePrayer? = null,
    val loaded: Boolean = false,
    val updates: List<PrayerUpdate> = emptyList(),
    val myUid: String? = null,
    val isOwner: Boolean = false,
    val names: Map<String, String> = emptyMap(),
)

@HiltViewModel
class CirclePrayerViewModel @Inject constructor(handle: SavedStateHandle, private val repo: CirclesRepository) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    val pid: String = checkNotNull(handle["pid"])
    val state: StateFlow<CirclePrayerState> = combine(repo.prayers(cid), repo.prayerUpdates(cid, pid), repo.circle(cid), repo.members(cid)) { all, ups, c, ms ->
        CirclePrayerState(all.firstOrNull { it.id == pid }, true, ups, repo.me?.uid, c?.isOwner(repo.me?.uid) == true, ms.associate { it.uid to it.displayName })
    }.hot(viewModelScope, CirclePrayerState(myUid = repo.me?.uid))

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _gone = Channel<Unit>(Channel.BUFFERED)
    val gone = _gone.receiveAsFlow()

    private fun report(r: Result<*>) { r.exceptionOrNull()?.let { viewModelScope.launch { _messages.send(it.message ?: "That didn't work") } } }

    fun iPrayed() { viewModelScope.launch { report(repo.iPrayed(cid, pid)) } }
    fun edit(text: String, forWhom: String?) { viewModelScope.launch { report(repo.editPrayer(cid, pid, text, forWhom)) } }
    fun postUpdate(text: String) { state.value.prayer?.let { p -> viewModelScope.launch { report(repo.addPrayerUpdate(cid, p, text)) } } }
    fun answer(praise: String?) { state.value.prayer?.let { p -> viewModelScope.launch { report(repo.markAnswered(cid, p, praise)) } } }
    fun delete() { viewModelScope.launch { repo.deletePrayer(cid, pid).onSuccess { _gone.send(Unit) }.onFailure { report(Result.failure<Unit>(it)) } } }
}

sealed interface JoinState {
    data object Loading : JoinState
    data object NeedsSignIn : JoinState
    data class Ready(val preview: InvitePreview) : JoinState
    data class AlreadyMember(val circleId: String) : JoinState
    data object Invalid : JoinState
    data class Failed(val message: String) : JoinState
}

@HiltViewModel
class CircleJoinViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CirclesRepository,
    private val accounts: AccountManager,
) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    val token: String = checkNotNull(handle["token"])
    val available = repo.available
    val state = MutableStateFlow<JoinState>(JoinState.Loading)
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val _joined = Channel<String>(Channel.BUFFERED)
    val joined = _joined.receiveAsFlow()

    init {
        viewModelScope.launch {
            repo.account.collect { acc ->
                if (acc == null) { state.value = JoinState.NeedsSignIn; return@collect }
                state.value = JoinState.Loading
                state.value = load()
            }
        }
    }

    private suspend fun load(): JoinState {
        val mine = runCatching { repo.circles.first() }.getOrDefault(emptyList())
        if (mine.any { it.id == cid }) return JoinState.AlreadyMember(cid)
        val r = repo.preview(cid, token)
        return r.fold(
            onSuccess = { p -> if (p == null) JoinState.Invalid else JoinState.Ready(p) },
            onFailure = { JoinState.Failed(it.message ?: "Couldn't load the invite") },
        )
    }

    fun signIn(context: Context) { viewModelScope.launch { signIn(accounts, context, busy, error) } }

    fun join() {
        viewModelScope.launch {
            busy.value = true
            repo.join(cid, token)
                .onSuccess { _joined.send(cid) }
                .onFailure { error.value = "Couldn't join. The invite may have expired or been revoked." }
            busy.value = false
        }
    }
}

data class TodayCirclesState(
    val available: Boolean = false,
    val signedIn: Boolean = false,
    val circleCount: Int = 0,
    val items: List<Pair<Circle, Activity>> = emptyList(),
    /** Circle name to the label of its verse of the week. */
    val verses: List<Pair<String, String>> = emptyList(),
    /** Circle name to its question of the week ("Q12. What is...?"). */
    val questions: List<Pair<String, String>> = emptyList(),
)

@HiltViewModel
class CirclesTodayViewModel @Inject constructor(repo: CirclesRepository, labels: app.word.core.circles.VerseLabels) : ViewModel() {
    val state: StateFlow<TodayCirclesState> = (
        if (!repo.available) kotlinx.coroutines.flow.flowOf(TodayCirclesState())
        else combine(repo.account, repo.circles, repo.recentActivity(4)) { a, c, items ->
            TodayCirclesState(
                true, a != null, c.size, if (a == null) emptyList() else items,
                if (a == null) emptyList() else c.mapNotNull { circle -> circle.verseOfWeek?.let { circle.name to labels.label(it.range) } },
                if (a == null) emptyList() else c.mapNotNull { circle -> circle.catechismOfWeek?.let { circle.name to "Q${it.number}. ${it.question}" } },
            )
        }
        ).hot(viewModelScope, TodayCirclesState(available = repo.available))
}

/** Whether this build has Circles at all (play yes, foss no); entries to Circles are left out when false. */
@HiltViewModel
class CirclesAvailabilityViewModel @Inject constructor(repo: CirclesRepository) : ViewModel() {
    val available: Boolean = repo.available
}
