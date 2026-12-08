package app.word.core.circles

import app.word.core.data.HabitClock
import app.word.core.sync.Account
import app.word.core.sync.AccountManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown for a failure the user can act on; its message is shown as is. */
class CirclesException(message: String) : Exception(message)

/**
 * Everything the Circles screens do, on top of a [CirclesBackend]: who "me" is, the activity docs that go with each
 * action, the owner and last-member rules for leaving, the personal-prayer copy and the opportunistic activity
 * clean-up. Flavor-neutral; in the foss build [available] is false and nothing here is reachable from the UI.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class CirclesRepository @Inject constructor(
    private val accounts: AccountManager,
    private val backend: CirclesBackend,
    private val personalPrayers: PersonalPrayerSource,
    private val clock: HabitClock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val available: Boolean get() = backend.isAvailable
    val account: StateFlow<Account?> get() = accounts.account
    val me: Account? get() = accounts.account.value

    /** The circles the signed-in user is in (empty when signed out). Shared, so many screens cost one listener. */
    val circles: Flow<List<Circle>> = accounts.account.map { it?.uid }.distinctUntilChanged()
        .flatMapLatest { uid -> if (uid == null || !backend.isAvailable) flowOf(emptyList()) else backend.observeMyCircles(uid) }
        .shareIn(scope, SharingStarted.WhileSubscribed(30_000), replay = 1)

    fun circle(cid: String): Flow<Circle?> = backend.observeCircle(cid)
    fun members(cid: String): Flow<List<Member>> = backend.observeMembers(cid)
    fun progress(cid: String): Flow<List<MemberProgress>> = backend.observeProgress(cid)
    fun invites(cid: String): Flow<List<Invite>> = backend.observeInvites(cid)
    fun prayers(cid: String): Flow<List<CirclePrayer>> = backend.observePrayers(cid)
    fun prayerUpdates(cid: String, pid: String): Flow<List<PrayerUpdate>> = backend.observePrayerUpdates(cid, pid)
    fun activity(cid: String, limit: Int = Caps.ACTIVITY_LIMIT): Flow<List<Activity>> = backend.observeActivity(cid, limit)

    /** The newest [limit] activity items across every circle, for the Today card. */
    fun recentActivity(limit: Int = 4): Flow<List<Pair<Circle, Activity>>> = circles.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList())
        else combine(list.map { c -> backend.observeActivity(c.id, limit).map { items -> items.map { c to it } } }) { parts ->
            parts.toList().flatten().sortedByDescending { it.second.at ?: Long.MAX_VALUE }.take(limit)
        }
    }

    /** Circle ids where the user currently shares progress (drives [ProgressPublisher]). */
    val progressSharingCircles: Flow<Set<String>> = circles.flatMapLatest { list ->
        val uid = me?.uid
        if (list.isEmpty() || uid == null) flowOf(emptySet())
        else combine(list.map { c -> backend.observeMembers(c.id).map { ms -> c.id to (ms.firstOrNull { it.uid == uid }?.shares?.progress == true) } }) { pairs ->
            pairs.filter { it.second }.map { it.first }.toSet()
        }
    }.distinctUntilChanged()

    // ----- identity ---------------------------------------------------------------------------------------------

    private fun requireMe(): Account = me ?: throw CirclesException("Sign in to use Circles")

    private fun Account.name(): String =
        displayName?.trim()?.takeIf { it.isNotEmpty() } ?: email?.substringBefore('@')?.takeIf { it.isNotEmpty() } ?: "Someone"

    private fun today(): String = clock.today().toString()

    private suspend fun <T> op(block: suspend () -> T): Result<T> =
        try { Result.success(block()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (t: Throwable) { Result.failure(t) }

    // ----- circles ----------------------------------------------------------------------------------------------

    /** Creates a circle with the caller as sole owner and member. Couples can start with "Share everything". */
    suspend fun createCircle(name: String, kind: CircleKind, shareEverything: Boolean): Result<String> = op {
        val acc = requireMe()
        if (name.isBlank()) throw CirclesException("Give the circle a name")
        val shares = if (kind == CircleKind.COUPLE && shareEverything) Shares.EVERYTHING else Shares()
        val member = Contract.memberToMap(Member(acc.uid, acc.name(), acc.photoUrl, shares, null))
        backend.createCircle(Contract.newCircle(name, kind, acc.uid), acc.uid, member)
    }

    suspend fun rename(cid: String, name: String): Result<Unit> = op {
        if (name.isBlank()) throw CirclesException("Give the circle a name")
        backend.updateCircle(cid, mapOf("name" to Contract.trim(name, Caps.CIRCLE_NAME), "updated" to ServerTime))
    }

    /**
     * Leaves a circle. The last member deletes it; an only owner must hand over ownership first (the rules would
     * refuse the write otherwise).
     */
    suspend fun leave(circle: Circle): Result<Unit> = op {
        val uid = requireMe().uid
        when {
            circle.members.size <= 1 -> backend.deleteCircle(circle.id)
            circle.isOwner(uid) && circle.owners.size <= 1 ->
                throw CirclesException("You are the only owner. Make someone else an owner before you leave.")
            else -> backend.removeMember(circle.id, uid, wasOwner = circle.isOwner(uid))
        }
    }

    suspend fun removeMember(circle: Circle, uid: String): Result<Unit> = op {
        if (!circle.isOwner(requireMe().uid)) throw CirclesException("Only an owner can remove members")
        backend.removeMember(circle.id, uid, wasOwner = circle.isOwner(uid))
    }

    suspend fun setOwner(cid: String, uid: String, owner: Boolean): Result<Unit> = op {
        val field = if (owner) ArrayUnion(listOf(uid)) else ArrayRemove(listOf(uid))
        backend.updateCircle(cid, mapOf("owners" to field, "updated" to ServerTime))
    }

    /** Changes what the user shares with [cid]; turning progress off deletes the progress doc at once. */
    suspend fun setShares(cid: String, old: Shares, new: Shares): Result<Unit> = op {
        val uid = requireMe().uid
        backend.setShares(cid, uid, new)
        if (old.progress && !new.progress) backend.deleteProgress(cid, uid)
    }

    // ----- invites ----------------------------------------------------------------------------------------------

    /** Creates an invite (owners only, by the rules) and returns its link. */
    suspend fun createInvite(circle: Circle, days: Int = Caps.DEFAULT_INVITE_DAYS): Result<String> = op {
        val acc = requireMe()
        val token = InviteLinks.newToken()
        val expires = clock.nowMs() + Contract.clampInviteDays(days) * 86_400_000L
        backend.createInvite(circle.id, token, Contract.inviteToMap(acc.uid, expires, circle.name, acc.name()))
        InviteLinks.build(circle.id, token)
    }

    suspend fun revokeInvite(cid: String, token: String): Result<Unit> = op { backend.revokeInvite(cid, token) }

    /** Loads the preview shown before joining; null when the invite does not exist (revoked or never valid). */
    suspend fun preview(cid: String, token: String): Result<InvitePreview?> = op {
        requireMe()
        backend.getInvite(cid, token)?.let {
            InvitePreview(cid, token, it.circleName, it.inviterName, it.isExpired(clock.nowMs()))
        }
    }

    /** The join batch of the contract, then the "joined" activity doc. */
    suspend fun join(cid: String, token: String): Result<Unit> = op {
        val acc = requireMe()
        val member = Contract.memberToMap(Member(acc.uid, acc.name(), acc.photoUrl, Shares(), null, token))
        backend.join(cid, acc.uid, member, Contract.joinCircleUpdate(acc.uid, token))
        runCatching { addActivity(cid, ActivityType.JOINED, null, ActivityText.joined(acc.name())) }
    }

    // ----- activity ---------------------------------------------------------------------------------------------

    private suspend fun addActivity(cid: String, type: ActivityType, ref: String?, summary: String) {
        val acc = requireMe()
        backend.addActivity(cid, Contract.activityToMap(type, acc.uid, acc.name(), ref, summary))
    }

    /** Sets the user's reaction on an activity item; tapping the same emoji again clears it. */
    suspend fun react(item: Activity, emoji: String): Result<Unit> = op {
        val uid = requireMe().uid
        backend.react(item.circleId, item.id, uid, if (item.reactions[uid] == emoji) null else emoji)
    }

    /** Deletes up to 50 activity docs older than 60 days; run when a circle is opened. Errors are ignored. */
    suspend fun cleanupOldActivity(cid: String) {
        runCatching {
            backend.deleteActivityBefore(cid, clock.nowMs() - Caps.ACTIVITY_KEEP_DAYS * 86_400_000L, Caps.ACTIVITY_CLEAN_BATCH)
        }
    }

    // ----- prayers ----------------------------------------------------------------------------------------------

    private suspend fun createPrayer(cid: String, text: String, forWhom: String?, isPrivate: Boolean, sourceId: String?): String {
        val acc = requireMe()
        if (text.isBlank()) throw CirclesException("Write the request first")
        val pid = backend.addPrayer(cid, Contract.newPrayer(text, forWhom, acc.uid, acc.name(), isPrivate, sourceId))
        runCatching { addActivity(cid, ActivityType.PRAYER, "circles/$cid/prayers/$pid", ActivityText.prayer(acc.name(), text)) }
        return pid
    }

    suspend fun addPrayer(cid: String, text: String, forWhom: String?, isPrivate: Boolean = false): Result<String> =
        op { createPrayer(cid, text, forWhom, isPrivate, null) }

    /** "Share to circle…" from a personal prayer: copies title and details, remembering the personal prayer's id. */
    suspend fun sharePersonalPrayer(cid: String, personalPrayerId: String): Result<String> = op {
        val p = personalPrayers.prayer(personalPrayerId) ?: throw CirclesException("That prayer is gone")
        createPrayer(cid, PrayerShare.text(p.title, p.details), p.forWhom, false, personalPrayerId)
    }

    suspend fun editPrayer(cid: String, pid: String, text: String, forWhom: String?): Result<Unit> = op {
        if (text.isBlank()) throw CirclesException("A request needs some text")
        backend.updatePrayer(cid, pid, Contract.prayerEdit(text, forWhom))
    }

    suspend fun deletePrayer(cid: String, pid: String): Result<Unit> = op { backend.deletePrayer(cid, pid) }

    /** "I prayed": the user's own `prayedBy` key and `prayedCount + 1` in one write. */
    suspend fun iPrayed(cid: String, pid: String): Result<Unit> = op {
        backend.updatePrayer(cid, pid, Contract.prayerPrayed(requireMe().uid, today()))
    }

    suspend fun addPrayerUpdate(cid: String, prayer: CirclePrayer, text: String): Result<Unit> = op {
        val acc = requireMe()
        if (text.isBlank()) throw CirclesException("Write the update first")
        backend.addPrayerUpdate(cid, prayer.id, Contract.prayerUpdateToMap(text, acc.uid, acc.name()))
        runCatching { addActivity(cid, ActivityType.PRAYER_UPDATE, "circles/$cid/prayers/${prayer.id}", ActivityText.prayerUpdate(acc.name(), prayer.text)) }
    }

    /** Marks a prayer answered with an optional praise note (any member may). */
    suspend fun markAnswered(cid: String, prayer: CirclePrayer, praise: String?): Result<Unit> = op {
        val acc = requireMe()
        backend.updatePrayer(cid, prayer.id, Contract.prayerAnswered(praise))
        runCatching { addActivity(cid, ActivityType.ANSWERED, "circles/$cid/prayers/${prayer.id}", ActivityText.answered(acc.name(), prayer.text)) }
    }

    // ----- progress ---------------------------------------------------------------------------------------------

    suspend fun writeProgress(cid: String, summary: ProgressSummary): Result<Unit> = op {
        backend.writeProgress(cid, requireMe().uid, Contract.progressToMap(summary))
    }

}
