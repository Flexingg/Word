package app.word.play

import android.content.Context
import android.util.Log
import app.word.core.circles.Activity
import app.word.core.circles.Answer
import app.word.core.circles.CircleBook
import app.word.core.circles.CircleBookChapter
import app.word.core.circles.CircleChanges
import app.word.core.circles.CircleCrossLink
import app.word.core.circles.CircleCatechism
import app.word.core.circles.ContractCatechism
import app.word.core.circles.CircleNote
import app.word.core.circles.CirclePlan
import app.word.core.circles.ContractMore
import app.word.core.circles.MemberLayer
import app.word.core.circles.Presence
import app.word.core.circles.Question
import app.word.core.circles.Reflection
import app.word.core.circles.Study
import app.word.core.circles.TextMerge
import app.word.core.circles.ArrayRemove
import app.word.core.circles.ArrayUnion
import app.word.core.circles.Circle
import app.word.core.circles.CirclePrayer
import app.word.core.circles.CirclesBackend
import app.word.core.circles.Contract
import app.word.core.circles.Increment
import app.word.core.circles.Invite
import app.word.core.circles.Member
import app.word.core.circles.MemberProgress
import app.word.core.circles.PrayerUpdate
import app.word.core.circles.ServerTime
import app.word.core.circles.Shares
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Circles over Firestore, exactly docs/circles-schema.md: top-level `circles/{cid}` and its subcollections. Live data
 * comes from snapshot listeners (local persistence is on, see [PlayFirebase]); writes are committed with a short wait
 * so that an offline write is queued and reported as done instead of hanging the screen.
 */
@Singleton
internal class FirestoreCirclesBackend @Inject constructor(
    @ApplicationContext private val context: Context,
) : CirclesBackend {
    override val isAvailable = true

    private val fs: FirebaseFirestore get() { PlayFirebase.init(context); return PlayFirebase.firestore }
    private fun circles(): CollectionReference = fs.collection("circles")
    private fun circle(cid: String): DocumentReference = circles().document(cid)
    private fun sub(cid: String, name: String): CollectionReference = circle(cid).collection(name)

    // ----- reading ----------------------------------------------------------------------------------------------

    /** Document data with timestamps as epoch ms (pending server timestamps estimated, so they are never null). */
    private fun DocumentSnapshot.map(): Map<String, Any?>? = getData(ServerTimestampBehavior.ESTIMATE)?.let(::fromFirestore)

    private fun <T> listen(query: Query, convert: (DocumentSnapshot) -> T?): Flow<List<T>> = callbackFlow {
        val reg = query.addSnapshotListener { snap, err ->
            if (err != null) { Log.w(TAG, "listener ended: ${err.message}"); trySend(emptyList()); return@addSnapshotListener }
            if (snap != null) trySend(snap.documents.mapNotNull(convert))
        }
        awaitClose { reg.remove() }
    }.flowOn(Dispatchers.IO)

    override fun observeMyCircles(uid: String): Flow<List<Circle>> =
        listen(circles().whereArrayContains("members", uid)) { d -> d.map()?.let { Contract.circleFromMap(d.id, it) } }

    override fun observeCircle(cid: String): Flow<Circle?> = callbackFlow {
        val reg = circle(cid).addSnapshotListener { snap, err ->
            if (err != null) { trySend(null); return@addSnapshotListener }
            trySend(snap?.map()?.let { Contract.circleFromMap(snap.id, it) })
        }
        awaitClose { reg.remove() }
    }.flowOn(Dispatchers.IO)

    override fun observeMembers(cid: String): Flow<List<Member>> =
        listen(sub(cid, "members")) { d -> d.map()?.let { Contract.memberFromMap(d.id, it) } }

    override fun observeProgress(cid: String): Flow<List<MemberProgress>> =
        listen(sub(cid, "progress")) { d -> d.map()?.let { Contract.progressFromMap(d.id, it) } }

    override fun observeInvites(cid: String): Flow<List<Invite>> =
        listen(sub(cid, "invites")) { d -> d.map()?.let { Contract.inviteFromMap(d.id, it) } }

    override fun observePrayers(cid: String): Flow<List<CirclePrayer>> =
        listen(sub(cid, "prayers").orderBy("created", Query.Direction.DESCENDING)) { d -> d.map()?.let { Contract.prayerFromMap(d.id, it) } }

    override fun observePrayerUpdates(cid: String, pid: String): Flow<List<PrayerUpdate>> =
        listen(sub(cid, "prayers").document(pid).collection("updates").orderBy("created")) { d -> d.map()?.let { Contract.prayerUpdateFromMap(d.id, it) } }

    override fun observeActivity(cid: String, limit: Int): Flow<List<Activity>> =
        listen(sub(cid, "activity").orderBy("at", Query.Direction.DESCENDING).limit(limit.toLong())) { d ->
            d.map()?.let { Contract.activityFromMap(cid, d.id, it) }
        }

    override suspend fun getInvite(cid: String, token: String): Invite? = withContext(Dispatchers.IO) {
        val d = sub(cid, "invites").document(token).get().await()
        if (d.exists()) d.map()?.let { Contract.inviteFromMap(token, it) } else null
    }

    // ----- writing ----------------------------------------------------------------------------------------------

    override suspend fun createCircle(circle: Map<String, Any?>, uid: String, member: Map<String, Any?>): String = withContext(Dispatchers.IO) {
        val ref = circles().document()
        val batch = fs.batch()
        batch.set(ref, toFirestore(circle))
        batch.set(ref.collection("members").document(uid), toFirestore(member))
        commit(batch.commit())
        ref.id
    }

    override suspend fun updateCircle(cid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(circle(cid).update(toFirestore(fields)))
    }

    override suspend fun removeMember(cid: String, uid: String, wasOwner: Boolean) = withContext(Dispatchers.IO) {
        val batch = fs.batch()
        val update = mutableMapOf<String, Any>("members" to FieldValue.arrayRemove(uid), "updated" to FieldValue.serverTimestamp())
        if (wasOwner) update["owners"] = FieldValue.arrayRemove(uid)
        batch.update(circle(cid), update)
        batch.delete(sub(cid, "members").document(uid))
        batch.delete(sub(cid, "progress").document(uid)) // a no-op if there is none; owners may delete a removed member's doc
        commit(batch.commit())
    }

    override suspend fun deleteCircle(cid: String) = withContext(Dispatchers.IO) {
        // Subcollections first (the rules need the circle doc to still list the caller), then the circle.
        for ((name, nested) in SUBCOLLECTIONS) deleteCollection(sub(cid, name), nested)
        circle(cid).delete().await()
        Unit
    }

    override suspend fun setShares(cid: String, uid: String, shares: Shares) = withContext(Dispatchers.IO) {
        commit(sub(cid, "members").document(uid).update("shares", Contract.sharesToMap(shares)))
    }

    override suspend fun createInvite(cid: String, token: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(sub(cid, "invites").document(token).set(toFirestore(fields)))
    }

    override suspend fun revokeInvite(cid: String, token: String) = withContext(Dispatchers.IO) {
        commit(sub(cid, "invites").document(token).delete())
    }

    override suspend fun join(cid: String, uid: String, member: Map<String, Any?>, circleUpdate: Map<String, Any?>) = withContext(Dispatchers.IO) {
        val batch = fs.batch()
        batch.set(sub(cid, "members").document(uid), toFirestore(member))
        batch.update(circle(cid), toFirestore(circleUpdate))
        // A join needs the server to check the invite: wait for it (no offline "success").
        batch.commit().await()
        Unit
    }

    override suspend fun writeProgress(cid: String, uid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(sub(cid, "progress").document(uid).set(toFirestore(fields)))
    }

    override suspend fun deleteProgress(cid: String, uid: String) = withContext(Dispatchers.IO) {
        commit(sub(cid, "progress").document(uid).delete())
    }

    override suspend fun addPrayer(cid: String, fields: Map<String, Any?>): String = withContext(Dispatchers.IO) {
        val ref = sub(cid, "prayers").document()
        commit(ref.set(toFirestore(fields)))
        ref.id
    }

    override suspend fun updatePrayer(cid: String, pid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(sub(cid, "prayers").document(pid).update(toFirestore(fields)))
    }

    override suspend fun deletePrayer(cid: String, pid: String) = withContext(Dispatchers.IO) {
        deleteCollection(sub(cid, "prayers").document(pid).collection("updates"), emptyList())
        commit(sub(cid, "prayers").document(pid).delete())
    }

    override suspend fun addPrayerUpdate(cid: String, pid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(sub(cid, "prayers").document(pid).collection("updates").document().set(toFirestore(fields)))
    }

    override suspend fun addActivity(cid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(sub(cid, "activity").document().set(toFirestore(fields)))
    }

    override suspend fun react(cid: String, activityId: String, uid: String, emoji: String?) = withContext(Dispatchers.IO) {
        commit(sub(cid, "activity").document(activityId).update("reactions.$uid", emoji ?: FieldValue.delete()))
    }

    override suspend fun deleteActivityBefore(cid: String, beforeMs: Long, limit: Int): Int = withContext(Dispatchers.IO) {
        val docs = sub(cid, "activity").whereLessThan("at", Timestamp(Date(beforeMs))).orderBy("at").limit(limit.toLong()).get().await().documents
        if (docs.isEmpty()) return@withContext 0
        val batch = fs.batch()
        docs.forEach { batch.delete(it.reference) }
        commit(batch.commit())
        docs.size
    }

    // ----- round two: notes -------------------------------------------------------------------------------------

    private fun notes(cid: String) = sub(cid, "notes")

    override fun observeNotes(cid: String): Flow<List<CircleNote>> =
        listen(notes(cid).orderBy("updated", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractMore.noteFromMap(d.id, it) } }

    override fun observeNote(cid: String, nid: String): Flow<CircleNote?> = callbackFlow {
        val reg = notes(cid).document(nid).addSnapshotListener { snap, err ->
            if (err != null) { trySend(null); return@addSnapshotListener }
            // A snapshot with pending local writes is our own typing coming back: skip it, it is not the server's rev.
            if (snap != null && !snap.metadata.hasPendingWrites()) trySend(if (snap.exists()) snap.map()?.let { ContractMore.noteFromMap(snap.id, it) } else null)
        }
        awaitClose { reg.remove() }
    }.flowOn(Dispatchers.IO)

    override suspend fun ensureNote(cid: String, nid: String, fields: Map<String, Any?>): Boolean = withContext(Dispatchers.IO) {
        val ref = notes(cid).document(nid)
        fs.runTransaction { tx ->
            if (tx.get(ref).exists()) false else { tx.set(ref, toFirestore(fields)); true }
        }.await()
    }

    override suspend fun saveNote(cid: String, nid: String, uid: String, title: String?, resolve: (Int, String) -> TextMerge.Resolved): TextMerge.Resolved =
        withContext(Dispatchers.IO) {
            val ref = notes(cid).document(nid)
            fs.runTransaction { tx ->
                val d = tx.get(ref).data ?: throw IllegalStateException("This note was deleted")
                val r = resolve((d["rev"] as? Number)?.toInt() ?: 0, d["body"] as? String ?: "")
                tx.update(ref, toFirestore(ContractMore.noteSave(r.body, r.rev, uid, title)))
                r
            }.await()
        }

    override suspend fun deleteNote(cid: String, nid: String) = withContext(Dispatchers.IO) {
        deleteCollection(notes(cid).document(nid).collection("presence"), emptyList())
        commit(notes(cid).document(nid).delete())
    }

    override fun observePresence(cid: String, nid: String): Flow<List<Presence>> =
        listen(notes(cid).document(nid).collection("presence")) { d -> d.map()?.let { ContractMore.presenceFromMap(d.id, it) } }

    override suspend fun setPresence(cid: String, nid: String, uid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(notes(cid).document(nid).collection("presence").document(uid).set(toFirestore(fields)))
    }

    override suspend fun clearPresence(cid: String, nid: String, uid: String) = withContext(Dispatchers.IO) {
        commit(notes(cid).document(nid).collection("presence").document(uid).delete())
    }

    // ----- round two: studies -----------------------------------------------------------------------------------

    private fun studies(cid: String) = sub(cid, "studies")

    override fun observeStudies(cid: String): Flow<List<Study>> =
        listen(studies(cid).orderBy("created", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractMore.studyFromMap(d.id, it) } }

    override fun observeStudy(cid: String, sid: String): Flow<Study?> = callbackFlow {
        val reg = studies(cid).document(sid).addSnapshotListener { snap, err ->
            if (err != null) { trySend(null); return@addSnapshotListener }
            if (snap != null) trySend(if (snap.exists()) snap.map()?.let { ContractMore.studyFromMap(snap.id, it) } else null)
        }
        awaitClose { reg.remove() }
    }.flowOn(Dispatchers.IO)

    override suspend fun createStudy(cid: String, fields: Map<String, Any?>): String = withContext(Dispatchers.IO) {
        val ref = studies(cid).document()
        commit(ref.set(toFirestore(fields)))
        ref.id
    }

    override suspend fun updateStudy(cid: String, sid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(studies(cid).document(sid).update(toFirestore(fields)))
    }

    override suspend fun deleteStudy(cid: String, sid: String) = withContext(Dispatchers.IO) {
        val ref = studies(cid).document(sid)
        for (q in ref.collection("questions").get().await().documents) {
            deleteCollection(q.reference.collection("answers"), emptyList())
            q.reference.delete().await()
        }
        commit(ref.delete())
    }

    override fun observeQuestions(cid: String, sid: String): Flow<List<Question>> =
        listen(studies(cid).document(sid).collection("questions").orderBy("order")) { d -> d.map()?.let { ContractMore.questionFromMap(d.id, it) } }

    override suspend fun updateQuestion(cid: String, sid: String, qid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(studies(cid).document(sid).collection("questions").document(qid).update(toFirestore(fields)))
    }

    /**
     * Mirrors cor925/site/delete-account/delete.js `leaveCircles`: for every circle the user is in, the last member
     * clears every subcollection and the circle; otherwise delete own progress, highlights and presence docs, remove
     * own `prayedBy`/reaction keys (best effort, bounded), promote an heir if the sole owner, delete the member doc and
     * leave. Each write waits for the server (this runs before the account data is deleted).
     */
    override suspend fun leaveAllCircles(uid: String) = withContext(Dispatchers.IO) {
        suspend fun quietly(block: suspend () -> Unit) { try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } }
        for (d in circles().whereArrayContains("members", uid).get().await().documents) {
            val cid = d.id
            val members = (d.get("members") as? List<*>).orEmpty().filterIsInstance<String>()
            val owners = (d.get("owners") as? List<*>).orEmpty().filterIsInstance<String>()
            if (members.size <= 1) { deleteCircle(cid); continue }
            quietly { sub(cid, "progress").document(uid).delete().await() }
            quietly { sub(cid, "highlights").document(uid).delete().await() }
            quietly { for (b in sub(cid, "books").get().await().documents) quietly { b.reference.collection("highlights").document(uid).delete().await() } }
            quietly { for (n in notes(cid).get().await().documents) quietly { n.reference.collection("presence").document(uid).delete().await() } }
            quietly {
                for (p in sub(cid, "prayers").limit(500).get().await().documents) {
                    if ((p.get("prayedBy") as? Map<*, *>)?.containsKey(uid) == true) {
                        quietly { p.reference.update(mapOf<String, Any>("prayedBy.$uid" to FieldValue.delete(), "updated" to FieldValue.serverTimestamp())).await() }
                    }
                }
            }
            quietly {
                for (a in sub(cid, "activity").limit(500).get().await().documents) {
                    if ((a.get("reactions") as? Map<*, *>)?.containsKey(uid) == true) quietly { a.reference.update("reactions.$uid", FieldValue.delete()).await() }
                }
            }
            val isOwner = uid in owners
            if (isOwner && owners.size <= 1) {
                val heir = members.first { it != uid }
                circle(cid).update(mapOf<String, Any>("owners" to listOf(uid, heir), "updated" to FieldValue.serverTimestamp())).await()
            }
            sub(cid, "members").document(uid).delete().await()
            val patch = mutableMapOf<String, Any>("members" to FieldValue.arrayRemove(uid), "updated" to FieldValue.serverTimestamp())
            if (isOwner) patch["owners"] = FieldValue.arrayRemove(uid)
            circle(cid).update(patch).await()
        }
    }

    override suspend fun addQuestion(cid: String, sid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(studies(cid).document(sid).collection("questions").document().set(toFirestore(fields)))
    }

    override suspend fun deleteQuestion(cid: String, sid: String, qid: String) = withContext(Dispatchers.IO) {
        val ref = studies(cid).document(sid).collection("questions").document(qid)
        deleteCollection(ref.collection("answers"), emptyList())
        commit(ref.delete())
    }

    private fun answers(cid: String, sid: String, qid: String) = studies(cid).document(sid).collection("questions").document(qid).collection("answers")

    override fun observeAnswers(cid: String, sid: String, qid: String): Flow<List<Answer>> =
        listen(answers(cid, sid, qid).orderBy("created")) { d -> d.map()?.let { ContractMore.answerFromMap(d.id, it) } }

    override suspend fun addAnswer(cid: String, sid: String, qid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(answers(cid, sid, qid).document().set(toFirestore(fields)))
    }

    override suspend fun updateAnswer(cid: String, sid: String, qid: String, aid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(answers(cid, sid, qid).document(aid).update(toFirestore(fields)))
    }

    override suspend fun deleteAnswer(cid: String, sid: String, qid: String, aid: String) = withContext(Dispatchers.IO) {
        commit(answers(cid, sid, qid).document(aid).delete())
    }

    // ----- round two: plans together ----------------------------------------------------------------------------

    private fun plans(cid: String) = sub(cid, "plans")

    override fun observePlans(cid: String): Flow<List<CirclePlan>> =
        listen(plans(cid).orderBy("created", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractMore.planFromMap(d.id, it) } }

    override suspend fun createPlan(cid: String, fields: Map<String, Any?>): String = withContext(Dispatchers.IO) {
        val ref = plans(cid).document()
        commit(ref.set(toFirestore(fields)))
        ref.id
    }

    override suspend fun updatePlan(cid: String, planId: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(plans(cid).document(planId).update(toFirestore(fields)))
    }

    override suspend fun deletePlan(cid: String, planId: String) = withContext(Dispatchers.IO) {
        deleteCollection(plans(cid).document(planId).collection("reflections"), emptyList())
        commit(plans(cid).document(planId).delete())
    }

    override fun observeReflections(cid: String, planId: String): Flow<List<Reflection>> =
        listen(plans(cid).document(planId).collection("reflections").orderBy("created", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractMore.reflectionFromMap(d.id, it) } }

    override suspend fun saveReflection(cid: String, planId: String, rid: String, create: Map<String, Any?>, edit: Map<String, Any?>) = withContext(Dispatchers.IO) {
        val ref = plans(cid).document(planId).collection("reflections").document(rid)
        if (ref.get().await().exists()) commit(ref.update(toFirestore(edit))) else commit(ref.set(toFirestore(create)))
    }

    override suspend fun deleteReflection(cid: String, planId: String, rid: String) = withContext(Dispatchers.IO) {
        commit(plans(cid).document(planId).collection("reflections").document(rid).delete())
    }

    // ----- round two: highlights layer --------------------------------------------------------------------------

    override fun observeLayers(cid: String): Flow<List<MemberLayer>> =
        listen(sub(cid, "highlights")) { d -> d.map()?.let { ContractMore.layerFromMap(d.id, it) } }

    override suspend fun writeLayer(cid: String, uid: String, fields: Map<String, Any?>) = withContext(Dispatchers.IO) {
        commit(sub(cid, "highlights").document(uid).set(toFirestore(fields)))
    }

    override suspend fun deleteLayer(cid: String, uid: String) = withContext(Dispatchers.IO) {
        commit(sub(cid, "highlights").document(uid).delete())
    }

    // ----- round two+: imported books, book layers & cross-links ------------------------------------------------

    override fun observeBooks(cid: String): Flow<List<CircleBook>> =
        listen(sub(cid, "books").orderBy("updated", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractMore.circleBookFromMap(d.id, it) } }

    override suspend fun uploadBook(
        cid: String,
        bookId: String,
        bookFields: Map<String, Any?>,
        chapters: List<Pair<String, Map<String, Any?>>>,
    ) {
        withContext(Dispatchers.IO) {
            val bookRef = sub(cid, "books").document(bookId)
            commit(bookRef.set(toFirestore(bookFields)))
            for (chunk in chapters.chunked(20)) {
                val batch = fs.batch()
                for ((chapId, fields) in chunk) {
                    batch.set(bookRef.collection("chapters").document(chapId), toFirestore(fields))
                }
                commit(batch.commit())
            }
        }
    }

    override suspend fun downloadBookChapters(cid: String, bookId: String): List<CircleBookChapter> = withContext(Dispatchers.IO) {
        sub(cid, "books").document(bookId).collection("chapters").orderBy("idx").get().await().documents
            .mapNotNull { d -> d.map()?.let { ContractMore.circleBookChapterFromMap(it) } }
    }

    override suspend fun deleteBook(cid: String, bookId: String) {
        withContext(Dispatchers.IO) {
            val bookRef = sub(cid, "books").document(bookId)
            deleteCollection(bookRef.collection("chapters"), emptyList())
            deleteCollection(bookRef.collection("highlights"), emptyList())
            commit(bookRef.delete())
        }
    }

    override fun observeBookLayers(cid: String, bookId: String): Flow<List<MemberLayer>> =
        listen(sub(cid, "books").document(bookId).collection("highlights")) { d -> d.map()?.let { ContractMore.layerFromMap(d.id, it) } }

    override suspend fun writeBookLayer(cid: String, bookId: String, uid: String, fields: Map<String, Any?>) {
        withContext(Dispatchers.IO) {
            commit(sub(cid, "books").document(bookId).collection("highlights").document(uid).set(toFirestore(fields)))
        }
    }

    override suspend fun deleteBookLayer(cid: String, bookId: String, uid: String) {
        withContext(Dispatchers.IO) {
            commit(sub(cid, "books").document(bookId).collection("highlights").document(uid).delete())
        }
    }

    override fun observeCrossRefs(cid: String): Flow<List<CircleCrossLink>> =
        listen(sub(cid, "crossRefs").orderBy("created", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractMore.crossRefFromMap(d.id, it) } }

    override suspend fun addCrossRef(cid: String, fields: Map<String, Any?>): String = withContext(Dispatchers.IO) {
        val ref = sub(cid, "crossRefs").document()
        commit(ref.set(toFirestore(fields)))
        ref.id
    }

    override suspend fun deleteCrossRef(cid: String, xrefId: String) {
        withContext(Dispatchers.IO) {
            commit(sub(cid, "crossRefs").document(xrefId).delete())
        }
    }

    // ----- catechisms (docs/catechism.md) -----------------------------------------------------------------------

    private fun catechisms(cid: String) = sub(cid, "catechisms")

    override fun observeCatechisms(cid: String): Flow<List<CircleCatechism>> =
        listen(catechisms(cid).orderBy("created", Query.Direction.DESCENDING)) { d -> d.map()?.let { ContractCatechism.catechismFromMap(d.id, it) } }

    override suspend fun publishCatechism(cid: String, fields: Map<String, Any?>): String = withContext(Dispatchers.IO) {
        val ref = catechisms(cid).document()
        commit(ref.set(toFirestore(fields)))
        ref.id
    }

    override suspend fun updateCatechism(cid: String, id: String, build: (CircleCatechism) -> Map<String, Any?>?): Int? = withContext(Dispatchers.IO) {
        val ref = catechisms(cid).document(id)
        fs.runTransaction { tx ->
            val d = tx.get(ref)
            if (!d.exists()) throw IllegalStateException("This catechism was removed from the circle")
            val current = ContractCatechism.catechismFromMap(id, fromFirestore(d.data.orEmpty()))
            val fields = build(current) ?: return@runTransaction null
            tx.update(ref, toFirestore(fields))
            (fields["rev"] as? Number)?.toInt()
        }.await()
    }

    override suspend fun deleteCatechism(cid: String, id: String) = withContext(Dispatchers.IO) {
        commit(catechisms(cid).document(id).delete())
    }

    // ----- round two: background check --------------------------------------------------------------------------

    override suspend fun fetchChanges(cid: String, sinceMs: Long): CircleChanges = withContext(Dispatchers.IO) {
        val activity = sub(cid, "activity").whereGreaterThan("at", Timestamp(Date(sinceMs))).orderBy("at").limit(30).get().await().documents
            .mapNotNull { d -> d.map()?.let { Contract.activityFromMap(cid, d.id, it) } }
        CircleChanges(activity)
    }

    // ----- helpers ----------------------------------------------------------------------------------------------

    /**
     * Waits for the server to acknowledge a write, but not for long: offline, Firestore keeps the write in its
     * persistent queue and applies it to the local cache at once, so a timeout is "queued", not "failed". A rejected
     * write (rules, bad data) completes with an exception and is thrown.
     */
    private suspend fun commit(task: com.google.android.gms.tasks.Task<Void>) {
        withTimeoutOrNull(WRITE_WAIT_MS) { task.await() }
    }

    private suspend fun deleteCollection(ref: CollectionReference, nested: List<String>) {
        while (true) {
            val docs = ref.limit(200).get().await().documents
            if (docs.isEmpty()) return
            for (d in docs) for (name in nested) deleteCollection(d.reference.collection(name), emptyList())
            val batch = fs.batch()
            docs.forEach { batch.delete(it.reference) }
            batch.commit().await()
            if (docs.size < 200) return
        }
    }

    private companion object {
        const val TAG = "Circles"
        const val WRITE_WAIT_MS = 6_000L

        /** Every subcollection the contract defines, with the nested ones that go first. */
        val SUBCOLLECTIONS: List<Pair<String, List<String>>> = listOf(
            "activity" to emptyList(), "progress" to emptyList(), "highlights" to emptyList(), "invites" to emptyList(),
            "crossRefs" to emptyList(),
            "books" to listOf("chapters", "highlights"),
            "prayers" to listOf("updates"),
            "notes" to listOf("presence"),
            "studies" to listOf("questions"),
            "plans" to listOf("reflections"),
            "catechisms" to emptyList(),
            "members" to emptyList(),
        )
    }
}

/** Marker values to Firestore values; epoch-ms `expires` becomes a Timestamp. */
@Suppress("UNCHECKED_CAST")
internal fun toFirestore(m: Map<String, Any?>): Map<String, Any> = m.mapValues { (k, v) -> toFirestoreValue(k, v) } as Map<String, Any>

private fun toFirestoreValue(key: String, v: Any?): Any? = when (v) {
    ServerTime -> FieldValue.serverTimestamp()
    is Increment -> FieldValue.increment(v.by)
    is ArrayUnion -> FieldValue.arrayUnion(*v.values.toTypedArray())
    is ArrayRemove -> FieldValue.arrayRemove(*v.values.toTypedArray())
    is Map<*, *> -> v.entries.associate { (k, x) -> k.toString() to toFirestoreValue(k.toString(), x) }
    is List<*> -> v.map { toFirestoreValue(key, it) }
    is Long -> if (key == "expires") Timestamp(Date(v)) else v
    else -> v
}

/** Firestore values to the plain maps of core:circles: every Timestamp becomes epoch ms. */
internal fun fromFirestore(m: Map<String, Any?>): Map<String, Any?> = m.mapValues { (_, v) -> fromFirestoreValue(v) }

private fun fromFirestoreValue(v: Any?): Any? = when (v) {
    is Timestamp -> v.toDate().time
    is Map<*, *> -> v.entries.associate { (k, x) -> k.toString() to fromFirestoreValue(x) }
    is List<*> -> v.map(::fromFirestoreValue)
    else -> v
}
