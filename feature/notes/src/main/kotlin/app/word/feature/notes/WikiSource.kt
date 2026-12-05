package app.word.feature.notes

import app.word.core.data.BibleRepository
import app.word.core.data.Note
import app.word.core.data.UserRepository
import app.word.core.markdown.WikiIndex
import app.word.core.markdown.WikiNote
import app.word.core.model.ReferenceParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * The wiki's view of the user's notes: a [WikiIndex] rebuilt in memory whenever a note changes. Nothing is stored,
 * so it adds no database schema; building a few hundred notes takes milliseconds off the main thread.
 */
class WikiSource @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
) {
    private val parser: Flow<ReferenceParser> = flow { emit(bible.referenceParser()) }

    val index: Flow<WikiIndex> = combine(users.observeNotes(), parser) { notes, p -> notes.map(::wikiNote) to p }
        .conflate()
        .map { (notes, p) -> WikiIndex.build(notes, p) }
        .flowOn(Dispatchers.Default)

    suspend fun bookNames(): Map<Int, String> = bible.books().associate { it.id to it.name }
}

internal fun wikiNote(n: Note) = WikiNote(n.id, n.title, n.body, n.tags, n.updated)

/** What to call a note in lists: its title, else the start of its text. */
internal fun WikiNote.displayTitle(): String = title.trim().ifEmpty {
    body.lineSequence().map { it.trim().trimStart('#', ' ') }.firstOrNull { it.isNotEmpty() }?.take(60) ?: "Untitled"
}
