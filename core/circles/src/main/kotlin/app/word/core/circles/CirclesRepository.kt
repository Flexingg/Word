package app.word.core.circles

import app.word.core.data.Catechism
import app.word.core.data.CatechismItem
import app.word.core.data.CatechismRepository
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
import kotlinx.coroutines.flow.first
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
    private val prefs: CirclesPrefs? = null,
    private val drafts: NoteDraftStore? = null,
    private val catechismRepo: CatechismRepository? = null,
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

    /** For each circle where the user shares progress: whether they also share their memory work (`shares.memory`). */
    val progressTargets: Flow<Map<String, Boolean>> = circles.flatMapLatest { list ->
        val uid = me?.uid
        if (list.isEmpty() || uid == null) flowOf(emptyMap())
        else combine(list.map { c -> backend.observeMembers(c.id).map { ms -> c.id to ms.firstOrNull { it.uid == uid }?.shares } }) { pairs ->
            pairs.filter { it.second?.progress == true }.associate { it.first to (it.second?.memory == true) }
        }
    }.distinctUntilChanged()

    /** Memorized item counts of the user's copies of circle catechisms, grouped by circle: `cid -> (circle catechism id -> count)`. */
    val memorizedByCircle: Flow<Map<String, Map<String, Int>>> =
        (catechismRepo?.memorizedBySource() ?: flowOf(emptyMap())).map { m ->
            m.entries.groupBy({ it.key.first }, { it.key.second to it.value }).mapValues { (_, v) -> v.toMap() }
        }.distinctUntilChanged()

    // ----- identity ---------------------------------------------------------------------------------------------

    private fun requireMe(): Account = me ?: throw CirclesException("Sign in to use Circles")

    /** The display name written into docs and activity. */
    val myName: String get() = me?.name() ?: "Someone"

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
        if (old.highlights && !new.highlights) {
            backend.deleteLayer(cid, uid)
            val sharedBooks = runCatching { backend.observeBooks(cid).first() }.getOrDefault(emptyList())
            for (b in sharedBooks) runCatching { backend.deleteBookLayer(cid, b.id, uid) }
        }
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

    // ----- shared notes (S2, S8, C3) ----------------------------------------------------------------------------

    fun notes(cid: String): Flow<List<CircleNote>> = backend.observeNotes(cid)
    fun note(cid: String, nid: String): Flow<CircleNote?> = backend.observeNote(cid, nid)
    fun presence(cid: String, nid: String): Flow<List<Presence>> = backend.observePresence(cid, nid)

    /** A new empty note with a random id; returns the id. */
    suspend fun createNote(cid: String, title: String, kind: String = NoteKinds.NOTE, studyId: String? = null, passage: VerseRange? = null): Result<String> = op {
        val id = randomId()
        ensureAndAnnounce(cid, id, title, ContractMore.newNote(title, kind, requireMe().uid, studyId = studyId, passage = passage))
        id
    }

    /** Creates the note if missing and, only then, writes its `note` activity (the contract: on create). */
    private suspend fun ensureAndAnnounce(cid: String, nid: String, title: String, fields: Map<String, Any?>) {
        val created = backend.ensureNote(cid, nid, fields)
        if (created) {
            runCatching { addActivity(cid, ActivityType.NOTE, "circles/$cid/notes/$nid", "${myName} started the note ${Contract.trim(title, 80)}") }
            prefs?.setLastNoteSave(cid, nid, clock.nowMs())
        }
    }

    /** The couples journal of [day] (`journal-YYYY-MM-DD`), created on first open. */
    suspend fun openJournal(cid: String, day: String = today()): Result<String> = op {
        val id = Extras.journalId(day)
        ensureAndAnnounce(cid, id, "Journal $day", ContractMore.newNote("Journal $day", NoteKinds.JOURNAL, requireMe().uid, day = day))
        id
    }

    /** The meeting-notes note of a study for [day], linked to the study and its current passage. */
    suspend fun openMeeting(cid: String, study: Study, day: String = today()): Result<String> = op {
        val id = Extras.meetingId(study.id, day)
        val passage = study.schedule.getOrNull(study.current)?.range
        ensureAndAnnounce(cid, id, "${study.title} meeting $day", ContractMore.newNote("${study.title} meeting $day", NoteKinds.MEETING, requireMe().uid, studyId = study.id, passage = passage, day = day))
        id
    }

    /** Saves the editor text through the contract's transaction; returns the body and rev that were written. */
    suspend fun saveNote(cid: String, nid: String, baseRev: Int, base: String, local: String, title: String? = null, noteTitle: String? = null): Result<TextMerge.Resolved> = op {
        val resolved = backend.saveNote(cid, nid, requireMe().uid, title) { rev, body -> TextMerge.resolveSave(baseRev, base, local, rev, body) }
        // The contract: a `note` activity on a member's first save after 60 minutes without saving that note.
        val now = clock.nowMs()
        val last = prefs?.lastNoteSave(cid, nid)
        if (prefs != null && (last == null || now - last >= NOTE_ACTIVITY_GAP_MS)) {
            runCatching { addActivity(cid, ActivityType.NOTE, "circles/$cid/notes/$nid", "$myName edited ${Contract.trim(noteTitle ?: title ?: "a note", 80)}") }
        }
        prefs?.setLastNoteSave(cid, nid, now)
        resolved
    }

    /**
     * Retries the saved draft of a note through the same transaction (3-way merge onto the server's body). On success
     * the draft is deleted unless the editor changed it meanwhile (then it is rebased on what was written). A note
     * deleted on the server drops its draft. Returns null when there is nothing to save.
     */
    suspend fun flushDraft(cid: String, nid: String): Result<TextMerge.Resolved?> {
        val d = drafts?.load(cid, nid) ?: return Result.success(null)
        if (!d.dirty) { drafts.delete(cid, nid); return Result.success(null) }
        val r = saveNote(cid, nid, d.baseRev, d.base, d.text, if (d.titleChanged) d.title else null, d.title)
        r.onSuccess { resolved ->
            val now = drafts.load(cid, nid)
            if (now == null || (now.text == d.text && now.title == d.title)) drafts.delete(cid, nid)
            else drafts.save(now.copy(base = resolved.body, baseRev = resolved.rev, savedTitle = if (d.titleChanged) d.title.trim() else now.savedTitle))
        }.onFailure { if (it.message?.contains("deleted") == true) drafts.delete(cid, nid) }
        return r.map { it }
    }

    /** `follow` activity when a member starts leading a study (not on each move). */
    suspend fun announceLeading(cid: String, sid: String, studyTitle: String) {
        runCatching { addActivity(cid, ActivityType.FOLLOW, "circles/$cid/studies/$sid", "$myName is leading ${Contract.trim(studyTitle, 80)}") }
    }

    suspend fun deleteNote(cid: String, nid: String): Result<Unit> = op { backend.deleteNote(cid, nid) }

    suspend fun setPresence(cid: String, nid: String, editing: Boolean) {
        runCatching { backend.setPresence(cid, nid, requireMe().uid, ContractMore.presenceToMap(myName, editing)) }
    }

    suspend fun clearPresence(cid: String, nid: String) { runCatching { backend.clearPresence(cid, nid, requireMe().uid) } }

    // ----- studies (S1, S3) -------------------------------------------------------------------------------------

    fun studies(cid: String): Flow<List<Study>> = backend.observeStudies(cid)
    fun study(cid: String, sid: String): Flow<Study?> = backend.observeStudy(cid, sid)
    fun questions(cid: String, sid: String): Flow<List<Question>> = backend.observeQuestions(cid, sid)
    fun answers(cid: String, sid: String, qid: String): Flow<List<Answer>> = backend.observeAnswers(cid, sid, qid)

    suspend fun createStudy(cid: String, title: String, description: String, schedule: List<StudyItem>): Result<String> = op {
        val acc = requireMe()
        if (title.isBlank()) throw CirclesException("Give the study a title")
        val id = backend.createStudy(cid, ContractMore.newStudy(title, description, schedule, acc.uid))
        runCatching { addActivity(cid, ActivityType.STUDY, "circles/$cid/studies/$id", "${acc.name()} started the study ${Contract.trim(title, 60)}") }
        id
    }

    suspend fun updateStudy(cid: String, study: Study, title: String, description: String, schedule: List<StudyItem>): Result<Unit> = op {
        if (title.isBlank()) throw CirclesException("Give the study a title")
        backend.updateStudy(cid, study.id, ContractMore.studyEdit(title, description, schedule, study.current))
    }

    suspend fun setCurrentWeek(cid: String, sid: String, current: Int): Result<Unit> = op { backend.updateStudy(cid, sid, ContractMore.studyCurrent(current)) }
    suspend fun deleteStudy(cid: String, sid: String): Result<Unit> = op { backend.deleteStudy(cid, sid) }

    suspend fun addQuestion(cid: String, sid: String, text: String, index: Int): Result<Unit> = op {
        val acc = requireMe()
        if (text.isBlank()) throw CirclesException("Write the question first")
        backend.addQuestion(cid, sid, ContractMore.newQuestion(text, index, acc.uid, acc.name(), clock.nowMs().toDouble()))
    }

    /** Moves a question one place up or down in [questions] (display order) by rewriting only its `order`. */
    suspend fun moveQuestion(cid: String, sid: String, questions: List<Question>, index: Int, up: Boolean): Result<Unit> = op {
        val order = Extras.moveOrder(questions.map { it.order }, index, up) ?: return@op
        backend.updateQuestion(cid, sid, questions[index].id, ContractMore.questionOrder(order))
    }

    /**
     * Account deletion, step one (before the cloud data is deleted): leaves every circle the user is in, as the
     * web's delete-account page does. Only the part of [CirclesBackend.leaveAllCircles] that the rules allow.
     */
    suspend fun leaveAllCircles(): Result<Unit> = op { backend.leaveAllCircles(requireMe().uid) }

    suspend fun deleteQuestion(cid: String, sid: String, qid: String): Result<Unit> = op { backend.deleteQuestion(cid, sid, qid) }

    suspend fun addAnswer(cid: String, sid: String, qid: String, text: String): Result<Unit> = op {
        val acc = requireMe()
        if (text.isBlank()) throw CirclesException("Write your answer first")
        backend.addAnswer(cid, sid, qid, ContractMore.newAnswer(text, acc.uid, acc.name()))
    }

    suspend fun editAnswer(cid: String, sid: String, qid: String, aid: String, text: String): Result<Unit> = op {
        backend.updateAnswer(cid, sid, qid, aid, ContractMore.answerEdit(text, requireMe().name()))
    }

    suspend fun deleteAnswer(cid: String, sid: String, qid: String, aid: String): Result<Unit> = op { backend.deleteAnswer(cid, sid, qid, aid) }

    // ----- follow-me (S4) ---------------------------------------------------------------------------------------

    suspend fun writeFollow(cid: String, sid: String, range: VerseRange, verse: Int?): Result<Unit> = op {
        val acc = requireMe()
        backend.updateStudy(cid, sid, ContractMore.followWrite(acc.uid, acc.name(), range, verse))
    }

    suspend fun clearFollow(cid: String, sid: String): Result<Unit> = op { backend.updateStudy(cid, sid, ContractMore.followClear()) }

    // ----- plans together (S7) ----------------------------------------------------------------------------------

    fun plans(cid: String): Flow<List<CirclePlan>> = backend.observePlans(cid)
    fun reflections(cid: String, planId: String): Flow<List<Reflection>> = backend.observeReflections(cid, planId)

    suspend fun createPlan(cid: String, planRef: String, name: String, days: List<String>): Result<String> = op {
        val acc = requireMe()
        val id = backend.createPlan(cid, ContractMore.newPlan(planRef, name, days, today(), acc.uid))
        runCatching { addActivity(cid, ActivityType.PLAN, "circles/$cid/plans/$id", "${acc.name()} started the plan ${Contract.trim(name, 80)}") }
        id
    }

    /** Sets my highest completed day; [announce] posts a "finished day N" activity (when the day moved forward). */
    suspend fun setMyDay(cid: String, plan: CirclePlan, day: Int, announce: Boolean): Result<Unit> = op {
        val acc = requireMe()
        backend.updatePlan(cid, plan.id, ContractMore.planProgress(acc.uid, day))
        if (announce) runCatching { addActivity(cid, ActivityType.PLAN, "circles/$cid/plans/${plan.id}", "${acc.name()} finished day $day of ${Contract.trim(plan.name, 80)}") }
    }

    suspend fun deletePlan(cid: String, planId: String): Result<Unit> = op { backend.deletePlan(cid, planId) }

    suspend fun saveReflection(cid: String, planId: String, day: Int, text: String): Result<Unit> = op {
        val acc = requireMe()
        if (text.isBlank()) throw CirclesException("Write your reflection first")
        backend.saveReflection(cid, planId, Extras.reflectionId(acc.uid, day), ContractMore.newReflection(day, text, acc.uid, acc.name()), ContractMore.reflectionEdit(text, acc.name()))
    }

    // ----- highlights layer (S5) --------------------------------------------------------------------------------

    fun layers(cid: String): Flow<List<MemberLayer>> = backend.observeLayers(cid)

    suspend fun writeLayer(cid: String, items: Map<String, String>, margin: Map<String, String>): Result<Unit> = op {
        backend.writeLayer(cid, requireMe().uid, ContractMore.layerToMap(items, margin))
    }

    /** Circle ids where the user currently shares highlights (drives the layer publisher). */
    val highlightSharingCircles: Flow<Set<String>> = circles.flatMapLatest { list ->
        val uid = me?.uid
        if (list.isEmpty() || uid == null) flowOf(emptySet())
        else combine(list.map { c -> backend.observeMembers(c.id).map { ms -> c.id to (ms.firstOrNull { it.uid == uid }?.shares?.highlights == true) } }) { pairs ->
            pairs.filter { it.second }.map { it.first }.toSet()
        }
    }.distinctUntilChanged()

    // ----- verses (S6, C4) --------------------------------------------------------------------------------------

    /** Share a verse range to a circle with an optional comment; [label] is its reference text ("John 3:16"). */
    suspend fun shareVerse(cid: String, range: VerseRange, comment: String, label: String): Result<Unit> = op {
        val acc = requireMe()
        val summary = "${acc.name()} shared $label" + (if (comment.isNotBlank()) ": ${comment.trim()}" else "")
        backend.addActivity(cid, ContractMore.verseActivity(acc.uid, acc.name(), range, comment, Contract.trim(summary, Caps.SUMMARY)))
    }

    suspend fun setVerseOfWeek(cid: String, range: VerseRange, label: String): Result<Unit> = op {
        val acc = requireMe()
        backend.updateCircle(cid, ContractMore.verseOfWeekWrite(acc.uid, range))
        runCatching { addActivity(cid, ActivityType.VERSE_OF_WEEK, null, "${acc.name()} set the verse of the week: $label") }
    }

    // ----- imported books, book layers & cross-links ------------------------------------------------------------

    fun books(cid: String): Flow<List<CircleBook>> = backend.observeBooks(cid)

    suspend fun shareBook(
        cid: String,
        bookId: String,
        title: String,
        author: String,
        language: String,
        about: String,
        format: String,
        contentHash: String,
        toc: List<CircleBookTocEntry>,
        chapters: List<CircleBookChapter>,
    ): Result<Unit> = op {
        val acc = requireMe()
        val meta = ContractMore.newCircleBook(
            title = title,
            author = author,
            language = language,
            about = about,
            format = format,
            contentHash = contentHash,
            sectionCount = maxOf(1, chapters.size),
            toc = toc,
            uid = acc.uid,
            authorName = acc.name(),
        )
        val chapterDocs = chapters.map { ch -> ch.idx.toString() to ContractMore.circleBookChapterToMap(ch) }
        backend.uploadBook(cid, bookId, meta, chapterDocs)
        runCatching {
            addActivity(cid, ActivityType.BOOK, "circles/$cid/books/$bookId", "${acc.name()} shared the book ${Contract.trim(title, 80)}")
        }
    }

    suspend fun downloadBookChapters(cid: String, bookId: String): Result<List<CircleBookChapter>> = op {
        requireMe()
        backend.downloadBookChapters(cid, bookId)
    }

    suspend fun deleteBook(cid: String, bookId: String): Result<Unit> = op {
        requireMe()
        backend.deleteBook(cid, bookId)
    }

    fun bookLayers(cid: String, bookId: String): Flow<List<MemberLayer>> = backend.observeBookLayers(cid, bookId)

    suspend fun writeBookLayer(cid: String, bookId: String, items: Map<String, String>, margin: Map<String, String> = emptyMap()): Result<Unit> = op {
        backend.writeBookLayer(cid, bookId, requireMe().uid, ContractMore.layerToMap(items, margin))
    }

    suspend fun deleteBookLayer(cid: String, bookId: String): Result<Unit> = op {
        backend.deleteBookLayer(cid, bookId, requireMe().uid)
    }

    fun crossRefs(cid: String): Flow<List<CircleCrossLink>> = backend.observeCrossRefs(cid)

    suspend fun addCrossRef(
        cid: String,
        sourceKind: String,
        sourceBookId: String?,
        sourceSection: Int?,
        sourceStart: Int,
        sourceEnd: Int,
        targetKind: String,
        targetBookId: String?,
        targetSection: Int?,
        targetStart: Int,
        targetEnd: Int,
        sourceLabel: String,
        targetLabel: String,
        note: String,
    ): Result<String> = op {
        val acc = requireMe()
        val id = backend.addCrossRef(
            cid,
            ContractMore.newCrossRef(
                sourceKind = sourceKind,
                sourceBookId = sourceBookId,
                sourceSection = sourceSection,
                sourceStart = sourceStart,
                sourceEnd = sourceEnd,
                targetKind = targetKind,
                targetBookId = targetBookId,
                targetSection = targetSection,
                targetStart = targetStart,
                targetEnd = targetEnd,
                sourceLabel = sourceLabel,
                targetLabel = targetLabel,
                note = note,
                uid = acc.uid,
                authorName = acc.name(),
            ),
        )
        runCatching {
            addActivity(
                cid,
                ActivityType.CROSS_REF,
                "circles/$cid/crossRefs/$id",
                "${acc.name()} linked ${Contract.trim(sourceLabel, 60)} to ${Contract.trim(targetLabel, 60)}",
            )
        }
        id
    }

    suspend fun deleteCrossRef(cid: String, xrefId: String): Result<Unit> = op {
        requireMe()
        backend.deleteCrossRef(cid, xrefId)
    }

    suspend fun createBookNote(cid: String, title: String, bookRef: BookRef, body: String = "", studyId: String? = null): Result<String> = op {
        val id = randomId()
        ensureAndAnnounce(cid, id, title, ContractMore.newNote(title, NoteKinds.NOTE, requireMe().uid, body = body, studyId = studyId, bookRef = bookRef))
        id
    }

    suspend fun shareBookQuote(cid: String, quote: SharedBookQuote): Result<Unit> = op {
        val acc = requireMe()
        val loc = if (quote.sectionTitle.isNotBlank()) "${quote.bookTitle} · ${quote.sectionTitle}" else quote.bookTitle
        val summary = "${acc.name()} shared from $loc" + (if (quote.comment.isNotBlank()) ": ${quote.comment.trim()}" else "")
        backend.addActivity(
            cid,
            ContractMore.bookQuoteActivity(acc.uid, acc.name(), quote, Contract.trim(summary, Caps.SUMMARY), "circles/$cid/books/${quote.bookId}"),
        )
    }

    suspend fun writeBookFollow(cid: String, sid: String, bookId: String, section: Int, block: Int?): Result<Unit> = op {
        val acc = requireMe()
        backend.updateStudy(cid, sid, ContractMore.bookFollowWrite(acc.uid, acc.name(), bookId, section, block))
    }

    private companion object { const val NOTE_ACTIVITY_GAP_MS = 60 * 60_000L }

    private fun randomId(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val r = java.security.SecureRandom()
        return buildString(20) { repeat(20) { append(alphabet[r.nextInt(alphabet.length)]) } }
    }

    // ----- catechisms (docs/catechism.md) -----------------------------------------------------------------------

    fun catechisms(cid: String): Flow<List<CircleCatechism>> = backend.observeCatechisms(cid)

    /** The user's own catechisms, to publish one or to tell which circle catechisms they already learned. */
    val myCatechisms: Flow<List<Catechism>> get() = catechismRepo?.catechisms ?: flowOf(emptyList())

    private fun catechismsRepo(): CatechismRepository = catechismRepo ?: throw CirclesException("Catechisms are not available")

    /** What [publishCatechism] did. */
    sealed interface Published {
        data class New(val id: String) : Published
        data class Updated(val rev: Int) : Published
        data object Unchanged : Published
    }

    /**
     * Publishes the user's catechism [localId] to [cid]. The first time it is a new doc (rev 1) with a `catechism`
     * activity, and the local copy remembers where it went, so its progress counts. Afterwards the same call publishes
     * an update of that doc (rev + 1, another activity), or does nothing when nothing changed. Only the publisher or an
     * owner may update; the rules enforce it.
     */
    suspend fun publishCatechism(cid: String, localId: String): Result<Published> = op {
        val acc = requireMe()
        val repo = catechismsRepo()
        val local = repo.get(localId) ?: throw CirclesException("That catechism is gone")
        if (local.items.isEmpty()) throw CirclesException("Add a question before sharing it")
        val content = repo.content(localId)!!
        val sourceId = local.sourceId
        if (local.sourceCircle == cid && sourceId != null) {
            val rev = backend.updateCatechism(cid, sourceId) { cur ->
                if (cur.title == content.title.trim() && cur.description == content.description.trim() && sameItems(cur.items, content.items)) null
                else ContractCatechism.catechismUpdate(content, cur.rev + 1)
            }
            if (rev == null) Published.Unchanged else {
                repo.setSource(localId, cid, sourceId, rev)
                runCatching { addActivity(cid, ActivityType.CATECHISM, "circles/$cid/catechisms/$sourceId", ActivityText.catechismUpdated(acc.name(), content.title)) }
                Published.Updated(rev)
            }
        } else {
            val id = backend.publishCatechism(cid, ContractCatechism.newCatechism(content, acc.uid, acc.name()))
            if (!local.fromCircle) repo.setSource(localId, cid, id, 1)
            runCatching { addActivity(cid, ActivityType.CATECHISM, "circles/$cid/catechisms/$id", ActivityText.catechismShared(acc.name(), content.title)) }
            Published.New(id)
        }
    }

    private fun sameItems(a: List<CatechismItem>, b: List<CatechismItem>) =
        a.map { Triple(it.id, it.number, it.question.trim() to it.answerMd.trim()) } == b.map { Triple(it.id, it.number, it.question.trim() to it.answerMd.trim()) }

    /** "Learn this": copies the circle catechism into the user's own, with a card per question, remembering the source and rev. */
    suspend fun learnCatechism(cid: String, cat: CircleCatechism): Result<String> = op {
        requireMe()
        catechismsRepo().learnFromCircle(cid, cat.id, cat.rev, cat.content())
    }

    /** "Catechism updated, apply?": brings the user's copy to the circle's current revision. */
    suspend fun applyCatechismUpdate(localId: String, cat: CircleCatechism): Result<Unit> = op {
        requireMe()
        catechismsRepo().applyCircleUpdate(localId, cat.rev, cat.content())
    }

    suspend fun deleteCatechism(cid: String, id: String): Result<Unit> = op { backend.deleteCatechism(cid, id) }

    /** Sets the circle's question of the week to [item] of circle catechism [catechismId], and announces it. */
    suspend fun setCatechismOfWeek(cid: String, catechismId: String, item: CatechismItem): Result<Unit> = op {
        val acc = requireMe()
        backend.updateCircle(cid, ContractCatechism.ofWeekWrite(acc.uid, catechismId, item))
        runCatching { addActivity(cid, ActivityType.CATECHISM_OF_WEEK, null, ActivityText.catechismOfWeek(acc.name(), item.number, item.question)) }
    }

    // ----- progress ---------------------------------------------------------------------------------------------

    suspend fun writeProgress(cid: String, summary: ProgressSummary): Result<Unit> = op {
        backend.writeProgress(cid, requireMe().uid, Contract.progressToMap(summary))
    }

}
