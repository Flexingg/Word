package app.word.core.data

import app.word.core.database.dao.LexiconDao
import app.word.core.database.dao.LexiconHead
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

/** Lexicon entry hit returned by [LexiconSearchIndex.search]. */
data class LexiconHit(val strongs: String, val lemma: String, val translit: String)

/** Pure matching and ranking logic for lexicon lemma and transliteration search. */
object LexiconMatcher {
    private val DIACRITICS = Regex("\\p{Mn}+")

    /**
     * Normalizes [s] to NFD, strips combining marks, lowercases, and trims.
     * Also folds 'ç' / 'Ç' to 's' to match common Hebrew transliteration conventions (e.g. cheçed -> chesed).
     */
    fun fold(s: String): String {
        val mapped = s.replace('ç', 's').replace('Ç', 's').replace("c\u0327", "s").replace("C\u0327", "s")
        val nfd = Normalizer.normalize(mapped, Normalizer.Form.NFD)
        return DIACRITICS.replace(nfd, "").lowercase().trim()
    }

    /**
     * Ranks [heads] against [query]: exact (0) < prefix (1) < substring (2).
     * Ties broken by shorter transliteration, then Strong's code. Queries shorter than 2 folded chars return empty.
     */
    fun rank(heads: List<LexiconHead>, query: String, limit: Int = 20): List<LexiconHit> {
        val q = fold(query)
        if (q.length < 2) return emptyList()

        return heads.mapNotNull { head ->
            val matchRank = score(head, q) ?: return@mapNotNull null
            ScoredHit(head, matchRank)
        }
            .sortedWith(
                compareBy<ScoredHit> { it.rank }
                    .thenBy { it.head.translit.length }
                    .thenBy { it.head.strongs },
            )
            .take(limit)
            .map { LexiconHit(it.head.strongs, it.head.lemma, it.head.translit) }
    }

    private fun score(head: LexiconHead, q: String): Int? {
        val t = fold(head.translit)
        val l = fold(head.lemma)
        val rt = matchScore(t, q)
        val rl = matchScore(l, q)
        return when {
            rt != null && rl != null -> minOf(rt, rl)
            rt != null -> rt
            rl != null -> rl
            else -> null
        }
    }

    private fun matchScore(target: String, q: String): Int? = when {
        target == q -> 0
        target.startsWith(q) -> 1
        target.contains(q) -> 2
        else -> null
    }

    private class ScoredHit(val head: LexiconHead, val rank: Int)
}

/** In-memory index over lexicon lemmas and transliterations. */
@Singleton
class LexiconSearchIndex @Inject constructor(
    private val lexiconDao: LexiconDao,
) {
    private val io: CoroutineDispatcher = Dispatchers.IO
    private val lock = Mutex()
    private var headsCache: List<LexiconHead>? = null

    private suspend fun heads(): List<LexiconHead> {
        headsCache?.let { return it }
        return lock.withLock {
            headsCache ?: withContext(io) { lexiconDao.allHeads() }.also { headsCache = it }
        }
    }

    /** Searches lexicon heads by lemma or transliteration, ranked best-first up to [limit]. */
    suspend fun search(query: String, limit: Int = 20): List<LexiconHit> {
        val heads = heads()
        return withContext(io) {
            LexiconMatcher.rank(heads, query, limit)
        }
    }
}
