package app.word.core.markdown

import java.security.MessageDigest
import java.text.Normalizer

object Slugs {
    private val COMBINING = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")

    /**
     * File-name safe slug: accents stripped, lower case, runs of anything else collapsed to `-`,
     * at most [maxLength] characters (cut at a dash when possible). Never empty: returns [fallback].
     */
    fun slugify(input: String, maxLength: Int = 60, fallback: String = "note"): String {
        val ascii = Normalizer.normalize(input, Normalizer.Form.NFKD).replace(COMBINING, "")
        var s = ascii.lowercase().replace(NON_ALNUM, "-").trim('-')
        if (s.length > maxLength) {
            val cut = s.lastIndexOf('-', maxLength)
            s = (if (cut >= maxLength / 2) s.substring(0, cut) else s.substring(0, maxLength)).trim('-')
        }
        return s.ifEmpty { fallback }
    }

    /** First 8 hex characters of a uuid (dashes removed). */
    fun shortId(id: String): String {
        val hex = id.filter { it.isLetterOrDigit() }.lowercase()
        return hex.take(8).ifEmpty { "00000000" }
    }

    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Replaces characters that are illegal in file names on common file systems; keeps spaces. */
    fun safeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "-").trim().trim('.').ifEmpty { "untitled" }
}
