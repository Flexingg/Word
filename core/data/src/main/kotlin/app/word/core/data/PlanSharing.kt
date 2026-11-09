package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.word.core.database.user.PartnerDao
import app.word.core.database.user.PartnerEntity
import app.word.core.model.plans.PlanShare
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Who the user is when sharing: a name partners see, and a random id that stays the same on every message so a newer
 * check-in replaces the older one. Kept in the habit store, which is part of backups, so partners survive a new phone.
 */
@Singleton
class SharingProfileRepository @Inject constructor(@HabitStore private val store: DataStore<Preferences>) {
    val name: Flow<String> = store.data.map { it[NAME].orEmpty() }

    suspend fun setName(value: String) = store.edit { it[NAME] = value.trim().take(40) }

    /** The id partners know this person by; created on first use. */
    suspend fun id(): String {
        store.data.first()[ID]?.let { return it }
        var made = ""
        store.edit { prefs ->
            made = prefs[ID] ?: UUID.randomUUID().toString().also { prefs[ID] = it }
        }
        return made
    }

    suspend fun sender(): PlanShare.Sender = PlanShare.Sender(id(), name.first())

    private companion object {
        val NAME = stringPreferencesKey("share_name")
        val ID = stringPreferencesKey("share_id")
    }
}

/** A reading partner's latest check-in on one plan. [asOf] is 0 for a partner who has joined but not checked in yet. */
data class Partner(
    val partnerId: String,
    val planId: String,
    val name: String,
    val planName: String,
    val startDate: LocalDate,
    val totalDays: Int,
    val completed: Set<Int>,
    val asOf: Long,
    val updated: Long,
) {
    val hasCheckIn: Boolean get() = asOf > 0
    fun standing(today: LocalDate): PlanShare.Standing = PlanShare.standing(startDate, totalDays, completed, today)
}

/** Text ready to hand to the system share sheet, or why there is nothing to share. */
sealed interface ShareResult {
    data class Ready(val text: String, val code: String) : ShareResult

    /** A custom plan too long to fit in a message. */
    data object TooLarge : ShareResult

    /** The user is not following this plan, so there is nothing to invite to or report. */
    data object NotFollowing : ShareResult
}

/** What a pasted or tapped code means for this user, for the screen that confirms it. */
sealed interface SharePreview {
    /**
     * [planKnown]: the plan can be followed (it ships with the app, is already here, or came with the invite).
     * [following]: the user already follows it, with [myStart] as day 1.
     */
    data class InviteFrom(
        val invite: PlanShare.Invite,
        val planKnown: Boolean,
        val following: Boolean,
        val myStart: LocalDate?,
    ) : SharePreview

    data class CheckInFrom(
        val checkIn: PlanShare.CheckIn,
        val standing: PlanShare.Standing,
        val following: Boolean,
        /** True when the plan is on this phone, so the user could follow it too. */
        val planKnown: Boolean,
        /** True when this person is already in the partner list for this plan. */
        val known: Boolean,
    ) : SharePreview

    data object Invalid : SharePreview
}

/**
 * Reading together without a server: builds invites and check-ins to send, understands the ones received, and keeps
 * partners' latest check-ins. See [PlanShare] for the wire format.
 */
@Singleton
class PlanSharingRepository @Inject constructor(
    private val partnerDao: PartnerDao,
    private val plans: PlanRepository,
    private val profile: SharingProfileRepository,
    private val clock: HabitClock,
) {
    val partners: Flow<List<Partner>> = partnerDao.observeAll().map { rows -> rows.mapNotNull { it.toPartner() } }

    fun partnersOf(planId: String): Flow<List<Partner>> = partners.map { list -> list.filter { it.planId == planId } }

    // ----- sending -----------------------------------------------------------------------------------------------

    /** An invite to follow [planId] with the same day 1 as the user's own. */
    suspend fun invite(planId: String): ShareResult {
        val sub = plans.subscriptions.first().firstOrNull { it.plan.id == planId } ?: return ShareResult.NotFollowing
        val custom = if (sub.plan.custom) plans.encodePlan(sub.plan) else null
        val invite = PlanShare.Invite(profile.sender(), sub.plan.id, sub.plan.name, sub.startDate, custom)
        val code = PlanShare.encode(invite) ?: return ShareResult.TooLarge
        return ShareResult.Ready(PlanShare.inviteText(invite, code, label(sub.startDate)), code)
    }

    /** A check-in with the user's finished days on [planId]. */
    suspend fun checkIn(planId: String): ShareResult {
        val sub = plans.subscriptions.first().firstOrNull { it.plan.id == planId } ?: return ShareResult.NotFollowing
        val checkIn = PlanShare.CheckIn(
            profile.sender(), sub.plan.id, sub.plan.name, sub.startDate, sub.plan.totalDays, sub.completedDays, clock.nowMs(),
        )
        val code = PlanShare.encode(checkIn) ?: return ShareResult.TooLarge
        val standing = PlanShare.standing(sub.startDate, sub.plan.totalDays, sub.completedDays, clock.today())
        return ShareResult.Ready(PlanShare.checkInText(checkIn, code, PlanShare.summary(standing)), code)
    }

    /** A friendly nudge for [partner]; it carries no code, since it is just a message. */
    fun nudgeText(partner: Partner): String =
        "Hi ${partner.name}, how is ${partner.planName} going? I'd love to hear. Whenever you get a moment, " +
            "send me a check-in from the plan in Word."

    // ----- receiving ---------------------------------------------------------------------------------------------

    /** Reads [text] (a code, link or whole chat message) and works out what it would do here. */
    suspend fun preview(text: String): SharePreview {
        val message = PlanShare.decode(text) ?: return SharePreview.Invalid
        val subs = plans.subscriptions.first()
        val mine = subs.firstOrNull { it.plan.id == message.planId }
        return when (message) {
            is PlanShare.Invite -> {
                val shipped = message.customPlanJson
                val known = mine != null || plans.plan(message.planId) != null ||
                    (shipped != null && plans.parseCustom(shipped) != null)
                SharePreview.InviteFrom(message, known, mine != null, mine?.startDate)
            }
            is PlanShare.CheckIn -> SharePreview.CheckInFrom(
                message,
                message.standing(clock.today()),
                following = mine != null,
                planKnown = mine != null || plans.plan(message.planId) != null,
                known = partnerDao.get(message.from.id, message.planId) != null,
            )
        }
    }

    /**
     * Follows the invited plan starting on [startDate] (the sender's day 1 by default, so both read the same day
     * together) and adds the sender as a partner. A custom plan that came with the invite is added to the catalog.
     * Returns false when the plan cannot be found.
     */
    suspend fun join(invite: PlanShare.Invite, startDate: LocalDate = invite.startDate): Boolean {
        if (plans.plan(invite.planId) == null) {
            val json = invite.customPlanJson ?: return false
            val plan = plans.parseCustom(json) ?: return false
            plans.importCustom(plan.copy(id = invite.planId))
        }
        plans.subscribe(invite.planId, startDate)
        // The sender is a partner from now on; their first check-in fills in the progress.
        if (partnerDao.get(invite.from.id, invite.planId) == null) {
            partnerDao.put(
                PartnerEntity(
                    invite.from.id, invite.planId, invite.from.name, invite.planName, invite.startDate.toString(),
                    totalDays = plans.plan(invite.planId)?.totalDays ?: 1, completed = "", asOf = 0, updated = clock.nowMs(),
                ),
            )
        }
        return true
    }

    /** Follows a plan seen in a partner's check-in, with [startDate] as day 1. */
    suspend fun follow(planId: String, startDate: LocalDate) = plans.subscribe(planId, startDate)

    /** Stores a partner's check-in, replacing their previous one for that plan. */
    suspend fun saveCheckIn(checkIn: PlanShare.CheckIn) {
        // An older check-in arriving late must not overwrite a newer one.
        partnerDao.putIfNewer(
            PartnerEntity(
                checkIn.from.id, checkIn.planId, checkIn.from.name, checkIn.planName, checkIn.startDate.toString(),
                checkIn.totalDays, PlanShare.daysToRanges(checkIn.completed), checkIn.sentAt, clock.nowMs(),
            ),
        )
    }

    suspend fun remove(partner: Partner) = partnerDao.delete(partner.partnerId, partner.planId)

    // ----- text --------------------------------------------------------------------------------------------------

    private fun label(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    private fun PlanShare.CheckIn.standing(today: LocalDate) = PlanShare.standing(startDate, totalDays, completed, today)

    private fun PartnerEntity.toPartner(): Partner? {
        val start = runCatching { LocalDate.parse(startDate) }.getOrNull() ?: return null
        return Partner(
            partnerId, planId, name, planName, start, totalDays,
            PlanShare.rangesToDays(completed, totalDays) ?: emptySet(), asOf, updated,
        )
    }
}
