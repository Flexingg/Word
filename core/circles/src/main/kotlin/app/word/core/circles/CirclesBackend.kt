package app.word.core.circles

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * The Circles cloud store, one method per operation of docs/circles-schema.md. The `play` flavor binds a Firestore
 * implementation (snapshot listeners for the `observe` flows), `foss` binds [NoopCirclesBackend]. It is a thin
 * adapter: rules about who may do what, activity docs and the personal-prayer copy live in [CirclesRepository].
 *
 * Every `observe` flow emits again on each remote change and completes only when collection stops. Failures
 * (offline writes aside, which Firestore queues) are thrown from the suspend functions.
 */
interface CirclesBackend {
    /** False in the foss build: Circles shows "not available in this build". */
    val isAvailable: Boolean

    fun observeMyCircles(uid: String): Flow<List<Circle>>
    fun observeCircle(cid: String): Flow<Circle?>
    fun observeMembers(cid: String): Flow<List<Member>>
    fun observeProgress(cid: String): Flow<List<MemberProgress>>
    fun observeInvites(cid: String): Flow<List<Invite>>
    fun observePrayers(cid: String): Flow<List<CirclePrayer>>
    fun observePrayerUpdates(cid: String, pid: String): Flow<List<PrayerUpdate>>

    /** The newest [limit] activity docs, newest first. */
    fun observeActivity(cid: String, limit: Int): Flow<List<Activity>>

    /** Creates `circles/{cid}` and `members/{uid}` in one batch; returns the new id. */
    suspend fun createCircle(circle: Map<String, Any?>, uid: String, member: Map<String, Any?>): String
    suspend fun updateCircle(cid: String, fields: Map<String, Any?>)

    /**
     * Leave or removal, one batch: delete `members/{uid}` and their progress doc, update the circle with
     * `members: arrayRemove(uid)`, `updated`, and `owners: arrayRemove(uid)` only when [wasOwner].
     */
    suspend fun removeMember(cid: String, uid: String, wasOwner: Boolean)

    /** The last member leaves: deletes every subcollection, then the circle doc. */
    suspend fun deleteCircle(cid: String)

    suspend fun setShares(cid: String, uid: String, shares: Shares)

    suspend fun createInvite(cid: String, token: String, fields: Map<String, Any?>)
    suspend fun revokeInvite(cid: String, token: String)

    /** `get` of one invite by its exact path (what a non-member may do); null if it does not exist. */
    suspend fun getInvite(cid: String, token: String): Invite?

    /** The join batch: create `members/{uid}` and update the circle doc ([Contract.joinCircleUpdate]). */
    suspend fun join(cid: String, uid: String, member: Map<String, Any?>, circleUpdate: Map<String, Any?>)

    suspend fun writeProgress(cid: String, uid: String, fields: Map<String, Any?>)
    suspend fun deleteProgress(cid: String, uid: String)

    suspend fun addPrayer(cid: String, fields: Map<String, Any?>): String

    /** `update` with [fields]; keys are field paths (`prayedBy.<uid>`), values may be markers. */
    suspend fun updatePrayer(cid: String, pid: String, fields: Map<String, Any?>)
    suspend fun deletePrayer(cid: String, pid: String)
    suspend fun addPrayerUpdate(cid: String, pid: String, fields: Map<String, Any?>)

    suspend fun addActivity(cid: String, fields: Map<String, Any?>)

    /** Sets (or, with a null [emoji], clears) the caller's own key in `reactions`. */
    suspend fun react(cid: String, activityId: String, uid: String, emoji: String?)

    /** Deletes up to [limit] activity docs older than [beforeMs]; returns how many. */
    suspend fun deleteActivityBefore(cid: String, beforeMs: Long, limit: Int): Int
}

object NoopCirclesBackend : CirclesBackend {
    override val isAvailable = false
    private fun none(): Nothing = throw UnsupportedOperationException("Circles is not part of this build")
    override fun observeMyCircles(uid: String): Flow<List<Circle>> = flowOf(emptyList())
    override fun observeCircle(cid: String): Flow<Circle?> = flowOf(null)
    override fun observeMembers(cid: String): Flow<List<Member>> = flowOf(emptyList())
    override fun observeProgress(cid: String): Flow<List<MemberProgress>> = flowOf(emptyList())
    override fun observeInvites(cid: String): Flow<List<Invite>> = flowOf(emptyList())
    override fun observePrayers(cid: String): Flow<List<CirclePrayer>> = flowOf(emptyList())
    override fun observePrayerUpdates(cid: String, pid: String): Flow<List<PrayerUpdate>> = flowOf(emptyList())
    override fun observeActivity(cid: String, limit: Int): Flow<List<Activity>> = flowOf(emptyList())
    override suspend fun createCircle(circle: Map<String, Any?>, uid: String, member: Map<String, Any?>): String = none()
    override suspend fun updateCircle(cid: String, fields: Map<String, Any?>) = none()
    override suspend fun removeMember(cid: String, uid: String, wasOwner: Boolean) = none()
    override suspend fun deleteCircle(cid: String) = none()
    override suspend fun setShares(cid: String, uid: String, shares: Shares) = none()
    override suspend fun createInvite(cid: String, token: String, fields: Map<String, Any?>) = none()
    override suspend fun revokeInvite(cid: String, token: String) = none()
    override suspend fun getInvite(cid: String, token: String): Invite? = none()
    override suspend fun join(cid: String, uid: String, member: Map<String, Any?>, circleUpdate: Map<String, Any?>) = none()
    override suspend fun writeProgress(cid: String, uid: String, fields: Map<String, Any?>) = none()
    override suspend fun deleteProgress(cid: String, uid: String) = none()
    override suspend fun addPrayer(cid: String, fields: Map<String, Any?>): String = none()
    override suspend fun updatePrayer(cid: String, pid: String, fields: Map<String, Any?>) = none()
    override suspend fun deletePrayer(cid: String, pid: String) = none()
    override suspend fun addPrayerUpdate(cid: String, pid: String, fields: Map<String, Any?>) = none()
    override suspend fun addActivity(cid: String, fields: Map<String, Any?>) = none()
    override suspend fun react(cid: String, activityId: String, uid: String, emoji: String?) = none()
    override suspend fun deleteActivityBefore(cid: String, beforeMs: Long, limit: Int): Int = none()
}

