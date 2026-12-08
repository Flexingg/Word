package app.word.core.circles

import java.security.SecureRandom

/** `https://word.cor925.com/j/{cid}/{token}`: the App Link and the web route. */
object InviteLinks {
    const val HOST = "word.cor925.com"
    const val TOKEN_LENGTH = 32
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val CID = Regex("[A-Za-z0-9_-]{8,40}")
    private val TOKEN = Regex("[A-Za-z0-9_-]{16,64}")

    fun build(circleId: String, token: String) = "https://$HOST/j/$circleId/$token"

    /** A parsed link, or null when [text] is not a Circles invite link (or has a malformed id or token). */
    data class Parsed(val circleId: String, val token: String)

    /**
     * Accepts the https link (with or without scheme, trailing slash, query or fragment) anywhere in [text], so a
     * pasted message works too ("Join us: https://word.cor925.com/j/...").
     */
    fun parse(text: String?): Parsed? {
        if (text.isNullOrBlank()) return null
        val m = Regex("""(?:https?://)?${Regex.escape(HOST)}/j/([^/\s?#]+)/([^/\s?#]+)""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val cid = m.groupValues[1]
        val token = m.groupValues[2]
        if (!CID.matches(cid) || !TOKEN.matches(token)) return null
        return Parsed(cid, token)
    }

    /** From an already-split path (`/j/{cid}/{token}`), as navigation hands it over. */
    fun fromPath(cid: String?, token: String?): Parsed? =
        if (cid != null && token != null && CID.matches(cid) && TOKEN.matches(token)) Parsed(cid, token) else null

    /** 32 URL-safe random characters from a secure source (about 190 bits). */
    fun newToken(random: java.util.Random = SecureRandom()): String =
        buildString(TOKEN_LENGTH) { repeat(TOKEN_LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
}
