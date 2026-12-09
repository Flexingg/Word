package app.word.core.circles

import app.word.core.data.BookStudyRepository
import app.word.core.data.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * S5: while the user shares highlights with a circle, keeps `circles/{cid}/highlights/{uid}` and per-book
 * `circles/{cid}/books/{bookId}/highlights/{uid}` current. Like [ProgressPublisher] it is event driven, debounced
 * so a burst of edits is one write, and collects nothing while no circle has highlight sharing on.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@Singleton
class HighlightsPublisher @Inject constructor(
    private val repo: CirclesRepository,
    private val users: UserRepository,
    private val bookStudy: BookStudyRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var started = false

    fun start() {
        if (started || !repo.available) return
        started = true
        scope.launch {
            repo.highlightSharingCircles.flatMapLatest { set ->
                if (set.isEmpty()) emptyFlow()
                else users.highlights.map { list -> set to Extras.layerItems(list.map { Triple(it.start, it.end, it.color.id) }) }.distinctUntilChanged().debounce(3_000)
            }.catch { }.collect { (set, items) ->
                for (cid in set) repo.writeLayer(cid, items, emptyMap())
            }
        }
        scope.launch {
            repo.highlightSharingCircles.flatMapLatest { set ->
                if (set.isEmpty()) emptyFlow()
                else bookStudy.observeAllHighlights().map { list -> set to list.groupBy { it.bookId } }.distinctUntilChanged().debounce(3_000)
            }.catch { }.collect { (set, byBook) ->
                for (cid in set) {
                    val sharedBooks = runCatching { repo.books(cid).first() }.getOrDefault(emptyList())
                    for (b in sharedBooks) {
                        val items = Extras.bookLayerItems(
                            byBook[b.id].orEmpty().map { h -> Triple(h.section, h.blockStart, h.blockEnd) to h.color.id },
                        )
                        repo.writeBookLayer(cid, b.id, items, emptyMap())
                    }
                }
            }
        }
    }
}
