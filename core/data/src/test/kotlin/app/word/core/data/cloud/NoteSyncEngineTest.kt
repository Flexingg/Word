package app.word.core.data.cloud

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoteSyncEngineTest {
    private fun note(id: String, updated: Long, title: String = "t", body: String = "b", deleted: Boolean = false) =
        SyncNote(id, "free", title, body, null, null, emptyList(), created = 1, updated = updated, deleted = deleted)

    private class FakeLocal(initial: List<SyncNote> = emptyList()) : LocalNotes {
        val state = MutableStateFlow(initial)
        override val all: Flow<List<SyncNote>> = state
        val applied = mutableListOf<SyncNote>()

        override suspend fun applyRemote(note: SyncNote): Boolean {
            val cur = state.value.firstOrNull { it.id == note.id }
            if (cur != null && cur.updated >= note.updated) return false
            if (cur == null && note.deleted) return false
            applied += note
            state.value = state.value.filterNot { it.id == note.id } + note
            return true
        }

        fun edit(n: SyncNote) { state.value = state.value.filterNot { it.id == n.id } + n }
        fun get(id: String) = state.value.firstOrNull { it.id == id }
    }

    private class FakeRemote : RemoteNotes {
        val feed = MutableSharedFlow<List<SyncNote>>(replay = 1, extraBufferCapacity = 64)
        val pushed = mutableListOf<SyncNote>()
        var result = PushResult.OK
        override fun changes(): Flow<List<SyncNote>> = feed
        override suspend fun push(note: SyncNote): PushResult { pushed += note; return result }
        override suspend fun deleteAll() {}
    }

    /** A cloud that several devices share, refusing writes older than what it holds like the real rules do. */
    private class FakeServer {
        val docs = HashMap<String, SyncNote>()
        private val feeds = mutableListOf<MutableSharedFlow<List<SyncNote>>>()

        fun connect(): RemoteNotes {
            val feed = MutableSharedFlow<List<SyncNote>>(replay = 1, extraBufferCapacity = 64)
            feed.tryEmit(docs.values.toList())
            feeds += feed
            return object : RemoteNotes {
                override fun changes(): Flow<List<SyncNote>> = feed
                override suspend fun push(note: SyncNote): PushResult {
                    val cur = docs[note.id]
                    if (cur != null && cur.updated > note.updated) return PushResult.REJECTED_STALE
                    docs[note.id] = note
                    feeds.filter { it !== feed }.forEach { it.tryEmit(listOf(note)) }
                    return PushResult.OK
                }
                override suspend fun deleteAll() {}
            }
        }
    }

    // ----- one device ------------------------------------------------------------------------------------------------

    @Test fun nothingIsSentBeforeTheCloudHasBeenSeen() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote()
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        assertTrue("an old copy must not overwrite what the cloud may hold", remote.pushed.isEmpty())
        remote.feed.emit(emptyList())
        advanceUntilIdle()
        assertEquals(listOf("a"), remote.pushed.map { it.id })
        job.cancel()
    }

    @Test fun newAndEditedNotesAreSent() = runTest {
        val local = FakeLocal()
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        local.edit(note("a", 10))
        advanceUntilIdle()
        local.edit(note("a", 20, title = "edited"))
        advanceUntilIdle()
        assertEquals(listOf(10L, 20L), remote.pushed.map { it.updated })
        assertEquals("edited", remote.pushed.last().title)
        job.cancel()
    }

    @Test fun whatTheCloudAlreadyHasIsNotSentBack() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(listOf(note("a", 10))) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        assertTrue(remote.pushed.isEmpty())
        job.cancel()
    }

    @Test fun aNoteFromTheCloudIsStoredAndNotEchoedBack() = runTest {
        val local = FakeLocal()
        val remote = FakeRemote().also { it.feed.tryEmit(listOf(note("a", 10, title = "from the cloud"))) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        assertEquals("from the cloud", local.get("a")?.title)
        assertTrue("applying a remote note is not an edit", remote.pushed.isEmpty())
        // ...and a later change from the cloud is picked up the same way.
        remote.feed.emit(listOf(note("a", 30, title = "newer")))
        advanceUntilIdle()
        assertEquals("newer", local.get("a")?.title)
        assertTrue(remote.pushed.isEmpty())
        job.cancel()
    }

    @Test fun anOlderCloudCopyNeverReplacesANewerLocalOne() = runTest {
        val local = FakeLocal(listOf(note("a", 50, title = "local, newer")))
        val remote = FakeRemote().also { it.feed.tryEmit(listOf(note("a", 10, title = "cloud, older"))) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        assertEquals("local, newer", local.get("a")?.title)
        assertEquals("the newer local copy goes up", listOf(50L), remote.pushed.map { it.updated })
        job.cancel()
    }

    // ----- deletion --------------------------------------------------------------------------------------------------

    @Test fun aDeletionIsSentAsATombstone() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(listOf(note("a", 10))) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        local.edit(note("a", 20, deleted = true))
        advanceUntilIdle()
        assertEquals(listOf(true), remote.pushed.map { it.deleted })
        job.cancel()
    }

    @Test fun aNoteDeletedBeforeItEverSyncedIsNotSent() = runTest {
        val local = FakeLocal(listOf(note("ghost", 10, deleted = true)))
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        assertTrue(remote.pushed.isEmpty())
        job.cancel()
    }

    @Test fun aDeletionFromTheCloudReachesThisDevice() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(listOf(note("a", 10))) }
        val job = launch { NoteSyncEngine(local, remote).run() }
        advanceUntilIdle()
        remote.feed.emit(listOf(note("a", 20, deleted = true)))
        advanceUntilIdle()
        assertTrue(local.get("a")!!.deleted)
        assertTrue(remote.pushed.isEmpty())
        job.cancel()
    }

    // ----- trouble ---------------------------------------------------------------------------------------------------

    @Test fun aRefusedStaleWriteIsNotRetriedAndIsNotAnError() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()); it.result = PushResult.REJECTED_STALE }
        val engine = NoteSyncEngine(local, remote)
        val job = launch { engine.run() }
        advanceUntilIdle()
        advanceTimeBy(120_000)
        assertEquals(1, remote.pushed.size)
        assertNull(engine.status.value.problem)
        job.cancel()
    }

    @Test fun aFailedSendIsRetriedLater() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()); it.result = PushResult.FAILED }
        val engine = NoteSyncEngine(local, remote, retryAfterMs = 30_000)
        val job = launch { engine.run() }
        // Step time by hand: running "until idle" would skip straight through every retry timer.
        runCurrent()
        assertEquals(1, remote.pushed.size)
        assertNotNull(engine.status.value.problem)
        remote.result = PushResult.OK
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals("sent again once the cloud is reachable", 2, remote.pushed.size)
        assertNull("the problem clears after a good send", engine.status.value.problem)
        assertEquals(0, engine.status.value.pending)
        job.cancel()
    }

    @Test fun aRefusedWriteSaysTheRulesAreWrongAndIsRetried() = runTest {
        val local = FakeLocal(listOf(note("a", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()); it.result = PushResult.DENIED }
        val engine = NoteSyncEngine(local, remote, retryAfterMs = 30_000)
        val job = launch { engine.run() }
        runCurrent()
        assertEquals("The cloud refused the sync. Check the Firestore rules in the setup guide.", engine.status.value.problem)
        remote.result = PushResult.OK
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(2, remote.pushed.size)
        assertNull(engine.status.value.problem)
        job.cancel()
    }

    @Test fun aTooLargeNoteIsSkippedWithAMessage() = runTest {
        val huge = note("big", 10, body = "x".repeat(NoteSyncEngine.MAX_CHARS + 1))
        val local = FakeLocal(listOf(huge, note("small", 10)))
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()) }
        val engine = NoteSyncEngine(local, remote)
        val job = launch { engine.run() }
        advanceUntilIdle()
        assertEquals(listOf("small"), remote.pushed.map { it.id })
        assertEquals("A note is too large to sync", engine.status.value.problem)
        job.cancel()
    }

    @Test fun aSuccessfulSendDoesNotHideAnUnrelatedProblem() = runTest {
        // The big note stays too large for as long as it exists, even while other notes sync fine.
        val big = note("big", 10, body = "x".repeat(NoteSyncEngine.MAX_CHARS + 1))
        val local = FakeLocal(listOf(big))
        val remote = FakeRemote().also { it.feed.tryEmit(emptyList()) }
        val engine = NoteSyncEngine(local, remote)
        val job = launch { engine.run() }
        advanceUntilIdle()
        local.edit(note("small", 20))
        advanceUntilIdle()
        assertEquals(listOf("small"), remote.pushed.map { it.id })
        assertEquals("A note is too large to sync", engine.status.value.problem)
        // Making the note smaller clears it.
        local.edit(note("big", 30, body = "short"))
        advanceUntilIdle()
        assertNull(engine.status.value.problem)
        job.cancel()
    }

    @Test fun statusSaysItIsRunningUntilCancelled() = runTest {
        val engine = NoteSyncEngine(FakeLocal(), FakeRemote().also { it.feed.tryEmit(emptyList()) })
        assertFalse(engine.status.value.running)
        val job = launch { engine.run() }
        advanceUntilIdle()
        assertTrue(engine.status.value.running)
        assertNotNull(engine.status.value.lastSyncedAt)
        job.cancel()
        advanceUntilIdle()
        assertFalse(engine.status.value.running)
    }

    // ----- two devices -----------------------------------------------------------------------------------------------

    @Test fun twoDevicesConvergeIncludingAtTheSameTime() = runTest {
        val server = FakeServer()
        val a = FakeLocal(listOf(note("n", 10, title = "made on A")))
        val b = FakeLocal()
        val jobA = launch { NoteSyncEngine(a, server.connect()).run() }
        val jobB = launch { NoteSyncEngine(b, server.connect()).run() }
        advanceUntilIdle()
        assertEquals("a note made on A reaches B", "made on A", b.get("n")?.title)

        b.edit(note("n", 20, title = "edited on B"))
        advanceUntilIdle()
        assertEquals("edited on B", a.get("n")?.title)

        // Both edit before either has heard from the other: the later edit wins on both.
        a.edit(note("n", 30, title = "A at 30"))
        b.edit(note("n", 40, title = "B at 40"))
        advanceUntilIdle()
        assertEquals("B at 40", a.get("n")?.title)
        assertEquals("B at 40", b.get("n")?.title)
        assertEquals("B at 40", server.docs["n"]?.title)

        // A deletion travels too.
        a.edit(note("n", 50, title = "B at 40", deleted = true))
        advanceUntilIdle()
        assertTrue(b.get("n")!!.deleted)
        assertTrue(server.docs["n"]!!.deleted)
        jobA.cancel(); jobB.cancel()
    }

    @Test fun aDeviceComingBackWithAnOldCopyDoesNotWinOverANewerNote() = runTest {
        val server = FakeServer()
        server.docs["n"] = note("n", 100, title = "newest, from another device")
        val stale = FakeLocal(listOf(note("n", 40, title = "old copy")))
        val job = launch { NoteSyncEngine(stale, server.connect()).run() }
        advanceUntilIdle()
        assertEquals("newest, from another device", stale.get("n")?.title)
        assertEquals(100L, server.docs["n"]?.updated)
        job.cancel()
    }
}
