@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.reader

import app.word.core.designsystem.FluidSpring
import androidx.compose.foundation.shape.CircleShape
import app.word.core.designsystem.fluid.SegmentedButton
import app.word.core.designsystem.fluid.SingleChoiceSegmentedButtonRow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.word.core.data.PassageIndex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.model.Book
import app.word.core.model.Testament
import app.word.core.modules.ModuleInfo

/** Expressive bottom sheet: OT/NT/Books tabs, a book grid, then a chapter grid. */
@Composable
fun BookPickerSheet(
    books: List<Book>,
    currentBook: Int,
    currentChapter: Int,
    onPick: (book: Int, chapter: Int) -> Unit,
    onDismiss: () -> Unit,
    /** Notes by chapter; chapters and books that have notes get a dot. */
    passage: PassageIndex = PassageIndex.EMPTY,
    importedBooks: List<ModuleInfo> = emptyList(),
    onOpenImportedBook: ((String) -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by rememberSaveable { mutableIntStateOf(if (currentBook > 39) 1 else 0) }
    var chosenBook by rememberSaveable { mutableStateOf<Int?>(null) }
    val chosen = books.firstOrNull { it.id == chosenBook }
    val showBooksTab = onOpenImportedBook != null

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.navigationBarsPadding().heightIn(min = 420.dp)) {
            AnimatedContent(
                targetState = chosen,
                transitionSpec = {
                    val forward = targetState != null
                    (slideInHorizontally(FluidSpring.morph()) { if (forward) it / 4 else -it / 4 } + fadeIn(FluidSpring.gentle())) togetherWith
                        (slideOutHorizontally(FluidSpring.morph()) { if (forward) -it / 4 else it / 4 } + fadeOut(FluidSpring.calm())) using
                        SizeTransform(clip = false)
                },
                label = "picker",
            ) { book ->
                if (book == null) {
                    Column {
                        val tabs = if (showBooksTab) listOf("OT", "NT", "Books") else listOf("Old Testament", "New Testament")
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            tabs.forEachIndexed { i, label ->
                                SegmentedButton(selected = tab == i, onClick = { tab = i }, shape = CircleShape) { Text(label) }
                            }
                        }
                        if (tab == 2 && showBooksTab) {
                            ImportedBookGrid(
                                books = importedBooks,
                                onOpenBook = onOpenImportedBook!!,
                                onOpenLibrary = onOpenLibrary,
                            )
                        } else {
                            val list = books.filter { (it.testament == Testament.NT) == (tab == 1) }
                            BookGrid(list, currentBook, passage) { chosenBook = it.id }
                        }
                    }
                } else {
                    ChapterGrid(
                        book = book,
                        currentChapter = if (book.id == currentBook) currentChapter else -1,
                        notesIn = passage.chaptersWithNotes(book.id),
                        onBack = { chosenBook = null },
                        onPick = { onPick(book.id, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportedBookGrid(
    books: List<ModuleInfo>,
    onOpenBook: (String) -> Unit,
    onOpenLibrary: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (books.isEmpty()) {
            Text(
                "No imported books yet. Add .epub, .txt, or .md files in Library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(140.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            ) {
                items(books, key = { it.id }) { b ->
                    Surface(
                        onClick = { onOpenBook(b.id) },
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(b.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (b.author.isNotBlank()) {
                                Text(
                                    b.author,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (onOpenLibrary != null) {
            OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
                Text("Manage Library & Import")
            }
        }
    }
}

@Composable
private fun BookGrid(books: List<Book>, currentBook: Int, passage: PassageIndex, onClick: (Book) -> Unit) {
    val state = rememberLazyGridState()
    LaunchedEffect(books) {
        val i = books.indexOfFirst { it.id == currentBook }
        if (i > 0) state.scrollToItem(i)
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        state = state,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(books, key = { it.id }) { b ->
            val selected = b.id == currentBook
            Surface(
                onClick = { onClick(b) },
                shape = if (selected) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.aspectRatio(1.35f),
            ) {
                Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        b.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (passage.chaptersWithNotes(b.id).isNotEmpty()) NoteDot(selected, Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

@Composable
private fun ChapterGrid(book: Book, currentChapter: Int, notesIn: Set<Int>, onBack: () -> Unit, onPick: (Int) -> Unit) {
    Column {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to books")
            }
            Text(book.name, style = MaterialTheme.typography.titleLarge)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(64.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items((1..book.chapterCount).toList(), key = { it }) { ch ->
                val selected = ch == currentChapter
                Surface(
                    onClick = { onPick(ch) },
                    shape = if (selected) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.aspectRatio(1f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(ch.toString(), style = MaterialTheme.typography.titleMedium)
                        if (ch in notesIn) NoteDot(selected, Modifier.align(Alignment.TopEnd).padding(6.dp))
                    }
                }
            }
        }
    }
}

/** A small dot showing that notes reach this book or chapter. */
@Composable
private fun NoteDot(onPrimary: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(7.dp)
            .background(if (onPrimary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.tertiary, CircleShape)
            .semantics { contentDescription = "Has notes" },
    )
}
