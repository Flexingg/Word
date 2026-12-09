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

    // ----- round two (defaults keep the foss no-op and test fakes small; the play backend overrides all) -----------

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Circles is not part of this build")

    fun observeNotes(cid: String): Flow<List<CircleNote>> = flowOf(emptyList())
    fun observeNote(cid: String, nid: String): Flow<CircleNote?> = flowOf(null)

    /** Creates the note at rev 0 only if it does not exist yet (a transaction, safe for two people at once); true if it was created. */
    suspend fun ensureNote(cid: String, nid: String, fields: Map<String, Any?>): Boolean { unsupported() }

    /**
     * The contract's save transaction: read the doc, let [resolve] decide the body and rev from the server's current
     * values (3-way merge when someone else saved meanwhile), write them with `updatedBy` and `updated`.
     */
    suspend fun saveNote(cid: String, nid: String, uid: String, title: String?, resolve: (serverRev: Int, serverBody: String) -> TextMerge.Resolved): TextMerge.Resolved { unsupported() }
    suspend fun deleteNote(cid: String, nid: String) { unsupported() }
    fun observePresence(cid: String, nid: String): Flow<List<Presence>> = flowOf(emptyList())
    suspend fun setPresence(cid: String, nid: String, uid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun clearPresence(cid: String, nid: String, uid: String) { unsupported() }

    fun observeStudies(cid: String): Flow<List<Study>> = flowOf(emptyList())
    fun observeStudy(cid: String, sid: String): Flow<Study?> = flowOf(null)
    suspend fun createStudy(cid: String, fields: Map<String, Any?>): String { unsupported() }
    suspend fun updateStudy(cid: String, sid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun deleteStudy(cid: String, sid: String) { unsupported() }
    fun observeQuestions(cid: String, sid: String): Flow<List<Question>> = flowOf(emptyList())
    suspend fun addQuestion(cid: String, sid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun deleteQuestion(cid: String, sid: String, qid: String) { unsupported() }
    /** Any member may change a question's `order` (and nothing else of someone else's question). */
    suspend fun updateQuestion(cid: String, sid: String, qid: String, fields: Map<String, Any?>) { unsupported() }

    /** Leave circles for account deletion (docs/circles-schema.md, "Account deletion"); see [CirclesRepository.leaveAllCircles]. */
    suspend fun leaveAllCircles(uid: String) { unsupported() }
    fun observeAnswers(cid: String, sid: String, qid: String): Flow<List<Answer>> = flowOf(emptyList())
    suspend fun addAnswer(cid: String, sid: String, qid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun updateAnswer(cid: String, sid: String, qid: String, aid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun deleteAnswer(cid: String, sid: String, qid: String, aid: String) { unsupported() }

    fun observePlans(cid: String): Flow<List<CirclePlan>> = flowOf(emptyList())
    suspend fun createPlan(cid: String, fields: Map<String, Any?>): String { unsupported() }
    suspend fun updatePlan(cid: String, planId: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun deletePlan(cid: String, planId: String) { unsupported() }
    fun observeReflections(cid: String, planId: String): Flow<List<Reflection>> = flowOf(emptyList())

    /** Creates the reflection `{uid}_{day}`, or when it exists only updates its text (the rules allow just that). */
    suspend fun saveReflection(cid: String, planId: String, rid: String, create: Map<String, Any?>, edit: Map<String, Any?>) { unsupported() }
    suspend fun deleteReflection(cid: String, planId: String, rid: String) { unsupported() }

    fun observeLayers(cid: String): Flow<List<MemberLayer>> = flowOf(emptyList())
    suspend fun writeLayer(cid: String, uid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun deleteLayer(cid: String, uid: String) { unsupported() }

    // ----- imported books & cross-links -------------------------------------------------------------------------

    fun observeBooks(cid: String): Flow<List<CircleBook>> = flowOf(emptyList())
    suspend fun uploadBook(cid: String, bookId: String, bookFields: Map<String, Any?>, chapters: List<Pair<String, Map<String, Any?>>>) { unsupported() }
    suspend fun downloadBookChapters(cid: String, bookId: String): List<CircleBookChapter> { unsupported() }
    suspend fun deleteBook(cid: String, bookId: String) { unsupported() }

    fun observeBookLayers(cid: String, bookId: String): Flow<List<MemberLayer>> = flowOf(emptyList())
    suspend fun writeBookLayer(cid: String, bookId: String, uid: String, fields: Map<String, Any?>) { unsupported() }
    suspend fun deleteBookLayer(cid: String, bookId: String, uid: String) { unsupported() }

    fun observeCrossRefs(cid: String): Flow<List<CircleCrossLink>> = flowOf(emptyList())
    suspend fun addCrossRef(cid: String, fields: Map<String, Any?>): String { unsupported() }
    suspend fun deleteCrossRef(cid: String, xrefId: String) { unsupported() }
    // ----- catechisms (docs/catechism.md) -----------------------------------------------------------------------

    fun observeCatechisms(cid: String): Flow<List<CircleCatechism>> = flowOf(emptyList())

    /** Creates `circles/{cid}/catechisms/{id}` with [fields] (see [ContractCatechism.newCatechism]); returns the new id. */
    suspend fun publishCatechism(cid: String, fields: Map<String, Any?>): String { unsupported() }

    /**
     * Updates a published catechism in a transaction: reads the doc, lets [build] make the fields (from the server's
     * current `rev`; null means nothing changed), and writes them. Returns the new rev, or null if nothing was written.
     */
    suspend fun updateCatechism(cid: String, id: String, build: (current: CircleCatechism) -> Map<String, Any?>?): Int? { unsupported() }
    suspend fun deleteCatechism(cid: String, id: String) { unsupported() }

    /** One-shot read of the activity docs written since [sinceMs] (the background notification check). */
    suspend fun fetchChanges(cid: String, sinceMs: Long): CircleChanges { unsupported() }
}

/** The activity docs written since a point in time; notifications are built from these. */
data class CircleChanges(val activity: List<Activity>)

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

