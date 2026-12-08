package app.word.core.circles

import app.word.core.data.HabitClock
import app.word.core.sync.Account
import app.word.core.sync.AccountManager
import app.word.core.sync.SignInResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeAccounts(acc: Account?) : AccountManager {
    override val isAvailable = true
    override val account: StateFlow<Account?> = MutableStateFlow(acc)
    override suspend fun signInWithGoogle(activityContext: android.content.Context) = SignInResult.Cancelled
    override suspend fun signOut() = Unit
}

private class FakePrayers(private val p: PersonalPrayer?) : PersonalPrayerSource {
    override suspend fun prayer(id: String) = p
}

private class FixedClock(private val ms: Long) : HabitClock() {
    override fun nowMs() = ms
    override fun zone(): java.time.ZoneId = java.time.ZoneOffset.UTC
}

/** Records every call so tests can assert on what would be written. */
private class Recorder : CirclesBackend {
    override val isAvailable = true
    val calls = mutableListOf<String>()
    val activity = mutableListOf<Map<String, Any?>>()
    var lastPrayerFields: Map<String, Any?>? = null
    var lastUpdate: Map<String, Any?>? = null
    var invite: Invite? = null
    override fun observeMyCircles(uid: String): Flow<List<Circle>> = flowOf(emptyList())
    override fun observeCircle(cid: String): Flow<Circle?> = flowOf(null)
    override fun observeMembers(cid: String): Flow<List<Member>> = flowOf(emptyList())
    override fun observeProgress(cid: String): Flow<List<MemberProgress>> = flowOf(emptyList())
    override fun observeInvites(cid: String): Flow<List<Invite>> = flowOf(emptyList())
    override fun observePrayers(cid: String): Flow<List<CirclePrayer>> = flowOf(emptyList())
    override fun observePrayerUpdates(cid: String, pid: String): Flow<List<PrayerUpdate>> = flowOf(emptyList())
    override fun observeActivity(cid: String, limit: Int): Flow<List<Activity>> = flowOf(emptyList())
    override suspend fun createCircle(circle: Map<String, Any?>, uid: String, member: Map<String, Any?>): String { calls += "create"; lastUpdate = member; return "cid1" }
    override suspend fun updateCircle(cid: String, fields: Map<String, Any?>) { calls += "updateCircle"; lastUpdate = fields }
    override suspend fun removeMember(cid: String, uid: String, wasOwner: Boolean) { calls += "remove:$uid:$wasOwner" }
    override suspend fun deleteCircle(cid: String) { calls += "deleteCircle" }
    override suspend fun setShares(cid: String, uid: String, shares: Shares) { calls += "setShares" }
    override suspend fun createInvite(cid: String, token: String, fields: Map<String, Any?>) { calls += "invite"; lastUpdate = fields }
    override suspend fun revokeInvite(cid: String, token: String) { calls += "revoke" }
    override suspend fun getInvite(cid: String, token: String) = invite
    override suspend fun join(cid: String, uid: String, member: Map<String, Any?>, circleUpdate: Map<String, Any?>) { calls += "join"; lastUpdate = circleUpdate }
    override suspend fun writeProgress(cid: String, uid: String, fields: Map<String, Any?>) { calls += "writeProgress" }
    override suspend fun deleteProgress(cid: String, uid: String) { calls += "deleteProgress" }
    override suspend fun addPrayer(cid: String, fields: Map<String, Any?>): String { calls += "addPrayer"; lastPrayerFields = fields; return "p1" }
    override suspend fun updatePrayer(cid: String, pid: String, fields: Map<String, Any?>) { calls += "updatePrayer"; lastUpdate = fields }
    override suspend fun deletePrayer(cid: String, pid: String) { calls += "deletePrayer" }
    override suspend fun addPrayerUpdate(cid: String, pid: String, fields: Map<String, Any?>) { calls += "addPrayerUpdate" }
    override suspend fun addActivity(cid: String, fields: Map<String, Any?>) { calls += "activity"; activity += fields }
    override suspend fun react(cid: String, activityId: String, uid: String, emoji: String?) { calls += "react:$emoji" }
    var serverRev = 0
    var serverBody = ""
    var failSave: Throwable? = null
    override suspend fun saveNote(cid: String, nid: String, uid: String, title: String?, resolve: (Int, String) -> TextMerge.Resolved): TextMerge.Resolved {
        failSave?.let { throw it }
        calls += "saveNote"
        return resolve(serverRev, serverBody).also { serverRev = it.rev; serverBody = it.body }
    }
    var leftAll = false
    override suspend fun leaveAllCircles(uid: String) { calls += "leaveAll:$uid"; leftAll = true }
    override suspend fun updateQuestion(cid: String, sid: String, qid: String, fields: Map<String, Any?>) { calls += "question:$qid"; lastUpdate = fields }
    var noteExists = false
    override suspend fun ensureNote(cid: String, nid: String, fields: Map<String, Any?>): Boolean { calls += "ensureNote:$nid"; return !noteExists }
    override suspend fun deleteActivityBefore(cid: String, beforeMs: Long, limit: Int): Int { calls += "cleanup:$beforeMs:$limit"; return 0 }
}

class CirclesRepositoryTest {
    private val me = Account("me", "Randall", "r@x.com", null)
    private val day = 24 * 3_600_000L
    private fun repo(b: Recorder, acc: Account? = me, prayer: PersonalPrayer? = null) =
        CirclesRepository(FakeAccounts(acc), b, FakePrayers(prayer), FixedClock(100 * day))
    private fun circle(members: List<String>, owners: List<String>) = Circle("c1", "Us", CircleKind.GROUP, owners, members, null, null)

    @Test fun signedOutUsersCannotWrite() = runBlocking {
        val b = Recorder()
        val r = repo(b, acc = null).createCircle("Us", CircleKind.GROUP, false)
        assertTrue(r.isFailure); assertTrue(b.calls.isEmpty())
    }

    @Test fun coupleCanShareEverything() = runBlocking {
        val b = Recorder()
        repo(b).createCircle("Us", CircleKind.COUPLE, shareEverything = true)
        assertEquals(mapOf("progress" to true, "highlights" to true, "memory" to true), b.lastUpdate!!["shares"])
        val g = Recorder()
        repo(g).createCircle("Study", CircleKind.GROUP, shareEverything = true) // the preset is only for couples
        assertEquals(mapOf("progress" to true, "highlights" to false, "memory" to false), g.lastUpdate!!["shares"])
    }

    @Test fun inviteExpiresInSevenDaysByDefault() = runBlocking {
        val b = Recorder()
        val link = repo(b).createInvite(circle(listOf("me"), listOf("me"))).getOrThrow()
        assertEquals(100 * day + 7 * day, b.lastUpdate!!["expires"])
        assertTrue(link.startsWith("https://word.cor925.com/j/c1/"))
        assertEquals("Us", b.lastUpdate!!["circleName"]); assertEquals("Randall", b.lastUpdate!!["inviterName"])
    }

    @Test fun joinWritesTheBatchThenAJoinedActivity() = runBlocking {
        val b = Recorder()
        assertTrue(repo(b).join("c1", "tok").isSuccess)
        assertEquals(listOf("join", "activity"), b.calls)
        assertEquals("joined", b.activity[0]["type"])
        assertEquals(setOf("members", "lastJoin", "updated"), b.lastUpdate!!.keys)
    }

    @Test fun previewFlagsExpiredInvites() = runBlocking {
        val b = Recorder()
        b.invite = Invite("t", "o", 99 * day, null, "Us", "Randall")
        assertTrue(repo(b).preview("c1", "t").getOrThrow()!!.expired)
        b.invite = null
        assertEquals(null, repo(b).preview("c1", "t").getOrThrow())
    }

    @Test fun onlyOwnerCannotLeaveACircleWithOthers() = runBlocking {
        val b = Recorder()
        val r = repo(b).leave(circle(listOf("me", "you"), listOf("me")))
        assertTrue(r.isFailure); assertTrue(b.calls.isEmpty())
    }

    @Test fun memberLeavesAndLastMemberDeletes() = runBlocking {
        val b = Recorder()
        repo(b).leave(circle(listOf("me", "you"), listOf("you")))
        repo(b).leave(circle(listOf("me"), listOf("me")))
        assertEquals(listOf("remove:me:false", "deleteCircle"), b.calls)
    }

    @Test fun ownerRemovalNeedsOwner() = runBlocking {
        val b = Recorder()
        assertTrue(repo(b).removeMember(circle(listOf("me", "you"), listOf("you")), "you").isFailure)
        assertTrue(repo(b).removeMember(circle(listOf("me", "you"), listOf("me")), "you").isSuccess)
        assertEquals(listOf("remove:you:false"), b.calls)
    }

    @Test fun turningProgressOffDeletesTheDoc() = runBlocking {
        val b = Recorder()
        repo(b).setShares("c1", Shares(true, false, false), Shares(false, false, false))
        repo(b).setShares("c1", Shares(false, false, false), Shares(true, false, false))
        assertEquals(listOf("setShares", "deleteProgress", "setShares"), b.calls)
    }

    @Test fun iPrayedWritesOwnKeyWithToday() = runBlocking {
        val b = Recorder()
        repo(b).iPrayed("c1", "p1")
        assertEquals(mapOf("prayedBy.me" to "1970-04-11", "prayedCount" to Increment(1), "updated" to ServerTime), b.lastUpdate)
    }

    @Test fun addingAPrayerPostsActivity() = runBlocking {
        val b = Recorder()
        assertEquals("p1", repo(b).addPrayer("c1", "Heal Mom", "Mom").getOrThrow())
        assertEquals("Mom", b.lastPrayerFields!!["forWhom"])
        assertEquals("prayer", b.activity[0]["type"]); assertEquals("circles/c1/prayers/p1", b.activity[0]["ref"])
        assertTrue(repo(Recorder()).addPrayer("c1", "  ", null).isFailure)
    }

    @Test fun sharingAPersonalPrayerKeepsSourceId() = runBlocking {
        val b = Recorder()
        repo(b, prayer = PersonalPrayer("pp9", "Mom", "Surgery", "Mom W")).sharePersonalPrayer("c1", "pp9")
        assertEquals("pp9", b.lastPrayerFields!!["sourceId"]); assertEquals("Mom\n\nSurgery", b.lastPrayerFields!!["text"]); assertEquals("Mom W", b.lastPrayerFields!!["forWhom"])
        assertTrue(repo(Recorder(), prayer = null).sharePersonalPrayer("c1", "gone").isFailure)
    }

    @Test fun answeringAndUpdatingPostActivity() = runBlocking {
        val b = Recorder()
        val p = Contract.prayerFromMap("p1", mapOf("text" to "Heal Mom"))
        repo(b).addPrayerUpdate("c1", p, "Better today")
        repo(b).markAnswered("c1", p, "Thank God")
        assertEquals(listOf("prayerUpdate", "answered"), b.activity.map { it["type"] })
        assertEquals(listOf("addPrayerUpdate", "activity", "updatePrayer", "activity"), b.calls)
    }

    @Test fun reactingTwiceWithTheSameEmojiClears() = runBlocking {
        val b = Recorder()
        val a = Activity("a1", "c1", ActivityType.PRAYER, "you", "You", null, "x", mapOf("me" to "amen"), 1L)
        repo(b).react(a, "amen"); repo(b).react(a, "❤️")
        assertEquals(listOf("react:null", "react:❤️"), b.calls)
    }

    @Test fun cleanupDeletesAtMostFiftyOlderThanSixtyDays() = runBlocking {
        val b = Recorder()
        repo(b).cleanupOldActivity("c1")
        assertEquals(listOf("cleanup:${40 * day}:50"), b.calls)
    }

    @Test fun creatingANoteWritesNoteActivityButReopeningDoesNot() = runBlocking {
        val b = Recorder()
        val r = repo(b)
        val id = r.openJournal("c1", "2026-12-08").getOrThrow()
        assertEquals("journal-2026-12-08", id)
        assertEquals(listOf("ensureNote:journal-2026-12-08", "activity"), b.calls)
        assertEquals("note", b.activity[0]["type"]); assertEquals("circles/c1/notes/journal-2026-12-08", b.activity[0]["ref"])
        b.calls.clear(); b.activity.clear(); b.noteExists = true
        r.openJournal("c1", "2026-12-08")
        assertEquals(listOf("ensureNote:journal-2026-12-08"), b.calls)
    }

    @Test fun leadingWritesOneFollowActivity() = runBlocking {
        val b = Recorder()
        repo(b).announceLeading("c1", "s1", "Romans")
        assertEquals("follow", b.activity[0]["type"]); assertEquals("circles/c1/studies/s1", b.activity[0]["ref"])
    }

    private fun withDrafts(b: Recorder, store: NoteDraftStore) = CirclesRepository(FakeAccounts(me), b, FakePrayers(null), FixedClock(100 * day), null, store)

    private fun tmpStore() = NoteDraftStore(java.nio.file.Files.createTempDirectory("drafts").toFile())

    @Test fun aDraftIsSavedThroughTheMergeAndThenCleared() = runBlocking {
        val store = tmpStore(); val b = Recorder(); b.serverRev = 7; b.serverBody = "ONE two"
        store.save(NoteDraft("c1", "n1", base = "one two", baseRev = 4, text = "one TWO", title = "T", savedTitle = "T"))
        val r = withDrafts(b, store).flushDraft("c1", "n1").getOrThrow()!!
        assertEquals("ONE TWO", r.body); assertEquals(8, r.rev)
        assertNull(store.load("c1", "n1"))
    }

    @Test fun aFailedSaveKeepsTheDraft() = runBlocking {
        val store = tmpStore(); val b = Recorder(); b.failSave = java.io.IOException("offline")
        store.save(NoteDraft("c1", "n1", "a", 1, "a b", "T", "T"))
        assertTrue(withDrafts(b, store).flushDraft("c1", "n1").isFailure)
        assertEquals("a b", store.load("c1", "n1")!!.text)
    }

    @Test fun aNoteDeletedOnTheServerDropsItsDraft() = runBlocking {
        val store = tmpStore(); val b = Recorder(); b.failSave = IllegalStateException("This note was deleted")
        store.save(NoteDraft("c1", "n1", "a", 1, "a b", "T", "T"))
        withDrafts(b, store).flushDraft("c1", "n1")
        assertNull(store.load("c1", "n1"))
    }

    @Test fun noDraftMeansNothingToSave() = runBlocking {
        val b = Recorder()
        assertNull(withDrafts(b, tmpStore()).flushDraft("c1", "none").getOrThrow())
        assertTrue(b.calls.isEmpty())
    }

    @Test fun movingAQuestionWritesOnlyItsOrder() = runBlocking {
        val b = Recorder()
        val qs = listOf(10.0, 20.0, 30.0).mapIndexed { i, o -> Question("q$i", "t", 0, "u", "U", o, null) }
        repo(b).moveQuestion("c1", "s1", qs, 2, up = true)
        assertEquals(listOf("question:q2"), b.calls)
        assertEquals(mapOf("order" to 15.0), b.lastUpdate)
        b.calls.clear(); repo(b).moveQuestion("c1", "s1", qs, 0, up = true)
        assertTrue(b.calls.isEmpty())
    }

    @Test fun accountDeletionLeavesCirclesAndNeedsSignIn() = runBlocking {
        val b = Recorder()
        assertTrue(repo(b).leaveAllCircles().isSuccess)
        assertEquals(listOf("leaveAll:me"), b.calls)
        assertTrue(repo(Recorder(), acc = null).leaveAllCircles().isFailure)
    }
}
