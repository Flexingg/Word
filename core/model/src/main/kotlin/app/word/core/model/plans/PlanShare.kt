package app.word.core.model.plans

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Reading together without a server. Two small messages travel by whatever the two people already use (text,
 * WhatsApp, email): an [Invite] ("read this plan with me, starting on this date") and a [CheckIn] ("this is how far
 * I have got"). Each is a short code, `WORD1.` followed by gzip-compressed JSON in URL-safe base64, which can also
 * be wrapped in a `word://join?code=` link. The recipient opens the link or pastes the code.
 *
 * Everything here is pure so it can be tested without Android. Decoding takes text from other people, so it is
 * strict: unknown versions, oversized or malformed payloads, impossible dates and out-of-range days all return null.
 */
object PlanShare {
    const val PREFIX = "WORD1."
    const val LINK_BASE = "word://join?code="

    /** Invites carrying a custom plan can get large; anything over this is refused rather than sent half-readable. */
    const val MAX_CODE_CHARS = 24_000

    private const val MAX_DECODED_BYTES = 512 * 1024
    private const val MAX_DAYS = 3_650
    private const val MAX_NAME = 40
    private const val MAX_PLAN_NAME = 80
    private const val MAX_ID = 64
    private const val VERSION = 1

    /** Who sent a message. [id] stays the same across everything one person sends, so a newer check-in replaces an older one. */
    data class Sender(val id: String, val name: String)

    sealed interface Message {
        val from: Sender
        val planId: String
        val planName: String
        val startDate: LocalDate
    }

    /**
     * "Read this plan with me." [customPlanJson] is the plan itself (WordWideWeb plan JSON) when it is one the sender
     * built; plans that ship with the app are found by [planId] alone.
     */
    data class Invite(
        override val from: Sender,
        override val planId: String,
        override val planName: String,
        override val startDate: LocalDate,
        val customPlanJson: String? = null,
    ) : Message

    /** "Here is how far I have got." [completed] holds the 1-based plan days that are done. */
    data class CheckIn(
        override val from: Sender,
        override val planId: String,
        override val planName: String,
        override val startDate: LocalDate,
        val totalDays: Int,
        val completed: Set<Int>,
        val sentAt: Long,
    ) : Message

    // ----- encode ------------------------------------------------------------------------------------------------

    /** The shareable code for [message], or null when it would be too large to send (a very long custom plan). */
    fun encode(message: Message): String? {
        val json = buildJsonObject {
            put("v", VERSION)
            put("id", message.from.id.take(MAX_ID))
            put("n", message.from.name.trim().take(MAX_NAME))
            put("p", message.planId.take(MAX_ID))
            put("pn", message.planName.trim().take(MAX_PLAN_NAME))
            put("s", message.startDate.toString())
            when (message) {
                is Invite -> {
                    put("t", "invite")
                    message.customPlanJson?.let { put("plan", it) }
                }
                is CheckIn -> {
                    put("t", "checkin")
                    put("d", message.totalDays)
                    put("x", daysToRanges(message.completed))
                    put("at", message.sentAt)
                }
            }
        }
        val code = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(gzip(json.toString().toByteArray(Charsets.UTF_8)))
        return code.takeIf { it.length <= MAX_CODE_CHARS }
    }

    /** `word://join?code=<code>`. */
    fun link(code: String): String = LINK_BASE + code

    // ----- decode ------------------------------------------------------------------------------------------------

    /**
     * Reads a message out of [text]: a bare code, a `word://join?code=` link, or a whole chat message that contains
     * either. Returns null for anything that is not a valid, supported message.
     */
    /** The `WORD1.` code inside [text], or null when there is none (it may still not be a valid code). */
    fun extractCode(text: String): String? = CODE.find(text)?.value

    fun decode(text: String): Message? {
        val code = CODE.find(text)?.value ?: return null
        return runCatching { read(code.removePrefix(PREFIX)) }.getOrNull()
    }

    private fun read(payload: String): Message? {
        val bytes = gunzip(Base64.getUrlDecoder().decode(payload)) ?: return null
        val obj = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        if (obj.int("v") != VERSION) return null
        val sender = Sender(
            id = obj.str("id")?.takeIf { it.isNotBlank() && it.length <= MAX_ID } ?: return null,
            name = obj.str("n")?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NAME) ?: "A friend",
        )
        val planId = obj.str("p")?.takeIf { PLAN_ID.matches(it) } ?: return null
        val planName = obj.str("pn")?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_PLAN_NAME) ?: return null
        val start = obj.str("s")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        return when (obj.str("t")) {
            "invite" -> Invite(sender, planId, planName, start, obj.str("plan")?.takeIf { it.isNotBlank() })
            "checkin" -> {
                val total = obj.int("d")?.takeIf { it in 1..MAX_DAYS } ?: return null
                val days = rangesToDays(obj.str("x").orEmpty(), total) ?: return null
                val sentAt = obj.long("at") ?: return null
                CheckIn(sender, planId, planName, start, total, days, sentAt)
            }
            else -> null
        }
    }

    // ----- day sets ----------------------------------------------------------------------------------------------

    /** `{1,2,3,5,8,9}` as `"1-3,5,8-9"`. */
    fun daysToRanges(days: Set<Int>): String {
        val sorted = days.filter { it >= 1 }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = ArrayList<String>()
        var start = sorted[0]
        var prev = start
        fun flush() { parts += if (start == prev) "$start" else "$start-$prev" }
        for (d in sorted.drop(1)) {
            if (d == prev + 1) prev = d else { flush(); start = d; prev = d }
        }
        flush()
        return parts.joinToString(",")
    }

    /** The inverse of [daysToRanges]; null when the text is malformed or names a day outside `1..total`. */
    fun rangesToDays(text: String, total: Int): Set<Int>? {
        if (text.isBlank()) return emptySet()
        val out = LinkedHashSet<Int>()
        for (part in text.split(',')) {
            val m = RANGE.matchEntire(part.trim()) ?: return null
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toIntOrNull() ?: a
            if (a < 1 || b < a || b > total) return null
            for (d in a..b) out += d
        }
        return out
    }

    // ----- how a partner is doing ---------------------------------------------------------------------------------

    /** What a check-in says about how someone is doing today. */
    data class Standing(
        val done: Int,
        val total: Int,
        /** Days before today that are not done. */
        val missed: Int,
        val todayDay: Int,
        val started: Boolean,
        val finished: Boolean,
    ) {
        val progress: Float get() = if (total == 0) 0f else done.toFloat() / total
        val behind: Boolean get() = missed >= PlanSchedule.BEHIND_THRESHOLD
    }

    /**
     * Where someone stands on [today], from their check-in. This is as of the check-in: if they have read since,
     * they are further along than it shows, so the wording around it should say when it was sent.
     */
    fun standing(startDate: LocalDate, totalDays: Int, completed: Set<Int>, today: LocalDate): Standing {
        val todayDay = PlanSchedule.dayNumber(startDate, today)
        val total = totalDays.coerceAtLeast(0)
        val upTo = (todayDay - 1).coerceIn(0, total)
        val missed = (1..upTo).count { it !in completed }
        val done = completed.count { it in 1..total }
        return Standing(done, total, missed, todayDay, started = todayDay >= 1, finished = total > 0 && done >= total)
    }

    // ----- message text -------------------------------------------------------------------------------------------

    /** "12 of 365 days done, 2 days behind". */
    fun summary(standing: Standing): String = buildString {
        append(standing.done).append(" of ").append(standing.total).append(" days done")
        when {
            standing.finished -> append(" - finished!")
            !standing.started -> append(" - not started yet")
            standing.missed == 1 -> append(", 1 day behind")
            standing.missed > 1 -> append(", ").append(standing.missed).append(" days behind")
            else -> append(", on track")
        }
    }

    /** The text shared with an invite: a plain sentence, the tappable link and the code to paste if the link is not tappable. */
    fun inviteText(invite: Invite, code: String, startLabel: String): String = buildString {
        append("Read ").append(invite.planName).append(" with me in the Word app, starting ").append(startLabel).append(".\n\n")
        append("Tap to join: ").append(link(code)).append("\n\n")
        append("If the link does not open, copy this code and paste it in Word under Plans > Join with a code:\n").append(code)
    }

    /** The text shared with a check-in. */
    fun checkInText(checkIn: CheckIn, code: String, summary: String): String = buildString {
        val who = checkIn.from.name.trim().takeIf { it.isNotEmpty() }?.let { "$it's" } ?: "My"
        append(who).append(' ').append(checkIn.planName).append(" check-in: ").append(summary).append("\n\n")
        append("Tap to see it in Word: ").append(link(code)).append("\n\n")
        append("If the link does not open, copy this code and paste it in Word under Plans > Join with a code:\n").append(code)
    }

    // ----- helpers -----------------------------------------------------------------------------------------------

    private val CODE = Regex("WORD1\\.[A-Za-z0-9_-]+")
    private val PLAN_ID = Regex("[A-Za-z0-9._-]{1,$MAX_ID}")
    private val RANGE = Regex("(\\d{1,4})(?:-(\\d{1,4}))?")

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    /** Decompresses with a size cap, so a tiny hostile code cannot expand into memory. */
    private fun gunzip(bytes: ByteArray): ByteArray? {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > MAX_DECODED_BYTES) return null
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull
}
