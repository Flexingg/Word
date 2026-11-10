@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.reader

import app.word.core.designsystem.FluidSpring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.word.core.data.PassageIndex
import app.word.core.data.PassageNote
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.Surface
import app.word.core.model.NoteKind
import app.word.core.model.ReferenceFormatter

/**
 * The notes that reach the book being read: a tab for the current chapter and one for the whole book. A note counts
 * when it is attached to a passage here (a verse, a chapter, a run such as Genesis 1-9) or mentions one in its text.
 */
@Composable
fun BookNotesSheet(
    bookName: String,
    book: Int,
    chapter: Int,
    index: PassageIndex,
    onOpenNote: (noteId: String) -> Unit,
    onNewChapterNote: () -> Unit,
    onDismiss: () -> Unit,
) {
    val inChapter = index.notesIn(book, chapter)
    val inBook = remember(index, book) { bookEntries(index, book) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Notes in $bookName", style = MaterialTheme.typography.titleLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("This chapter (${inChapter.size})", "Whole book (${inBook.size})").forEachIndexed { i, label ->
                    SegmentedButton(selected = tab == i, onClick = { tab = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) {
                        Text(label)
                    }
                }
            }
            if (tab == 0) {
                if (inChapter.isEmpty()) {
                    EmptyNotes("No notes on $bookName $chapter yet.", onNewChapterNote)
                } else {
                    LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(inChapter, key = { it.id }) { n -> NoteRow(n, reach = null, onClick = { onOpenNote(n.id) }, modifier = Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) }
                    }
                }
            } else {
                if (inBook.isEmpty()) {
                    EmptyNotes("No notes in $bookName yet.", onNewChapterNote)
                } else {
                    LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(inBook, key = { it.note.id }) { e -> NoteRow(e.note, reach = e.reach, onClick = { onOpenNote(e.note.id) }, modifier = Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) }
                    }
                }
            }
        }
    }
}

/** A note of the book with the chapters it reaches, e.g. "Chapters 1-9". */
internal data class BookEntry(val note: PassageNote, val firstChapter: Int, val reach: String)

/** Each note once, in chapter order, with a compact description of the chapters it reaches. */
internal fun bookEntries(index: PassageIndex, book: Int): List<BookEntry> {
    val reach = LinkedHashMap<String, Pair<PassageNote, MutableList<Int>>>()
    for ((chapter, notes) in index.notesIn(book).map { it.chapter to it.notes }) {
        for (n in notes) reach.getOrPut(n.id) { n to mutableListOf() }.second += chapter
    }
    return reach.values
        .map { (note, chapters) ->
            val list = ReferenceFormatter.verseList(chapters)
            BookEntry(note, chapters.min(), (if (chapters.size == 1) "Chapter " else "Chapters ") + list)
        }
        .sortedWith(compareBy<BookEntry> { it.firstChapter }.thenByDescending { it.note.anchored }.thenByDescending { it.note.updated })
}

@Composable
private fun EmptyNotes(text: String, onNew: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(onClick = onNew) {
            Icon(Icons.Outlined.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Add a chapter note", Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun NoteRow(note: PassageNote, reach: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    note.title.ifBlank { note.snippet.ifBlank { "Untitled note" } },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(kindLabel(note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (note.title.isNotBlank() && note.snippet.isNotBlank()) {
                Text(
                    note.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (reach != null) {
                Text(reach, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** "Attached" for a note on this passage, otherwise how the note is filed ("Mentions", "Daily", "Plan"). */
private fun kindLabel(n: PassageNote): String = when {
    n.anchored -> "Attached"
    n.kind == NoteKind.DAY -> "Daily note"
    n.kind == NoteKind.PLAN -> "Plan note"
    else -> "Mentions"
}
