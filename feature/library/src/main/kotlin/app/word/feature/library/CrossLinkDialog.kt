@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.word.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.word.core.circles.Circle
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SegmentedButton
import app.word.core.designsystem.fluid.SingleChoiceSegmentedButtonRow
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.TextButton
import app.word.core.model.BibleRef
import app.word.core.model.BookAnchor
import app.word.core.model.LinkEndpoint
import app.word.core.model.LinkEndpointKind
import app.word.core.model.ReferenceFormatter
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import app.word.core.modules.BookBlock
import app.word.core.modules.BookSection
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleType
import kotlinx.coroutines.delay

/** Payload emitted when creating a cross-link from [CrossLinkDialog]. */
data class CrossLinkDraft(
    val target: LinkEndpoint,
    val targetLabel: String,
    val note: String,
    val circleId: String?,
)

/**
 * Reusable bottom sheet to link a Bible passage or book paragraph to either a Bible verse range or an
 * imported book section/paragraph, optionally publishing it to a Circle.
 */
@Composable
fun CrossLinkDialog(
    sourceLabel: String,
    installedBooks: List<ModuleInfo>,
    parser: ReferenceParser?,
    bookNames: Map<Int, String>,
    loadSections: suspend (bookId: String) -> List<BookSection>,
    loadBlocks: suspend (bookId: String, sectionIdx: Int) -> List<BookBlock>,
    loadVersePreview: suspend (BibleRef) -> String,
    onSave: (CrossLinkDraft) -> Unit,
    onDismiss: () -> Unit,
    initialTab: Int = 0,
    circles: List<Circle> = emptyList(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val books = remember(installedBooks) { installedBooks.filter { it.type == ModuleType.BOOK } }
    var tab by remember { mutableIntStateOf(if (initialTab == 1 && books.isNotEmpty()) 1 else 0) }
    var note by remember { mutableStateOf("") }
    var selectedCircleId by remember { mutableStateOf<String?>(null) }

    // Tab 0: Bible target
    var bibleQuery by remember { mutableStateOf("") }
    val parsedRef = remember(bibleQuery, parser) {
        if (bibleQuery.isBlank()) null else parser?.parse(bibleQuery.trim())
    }
    var biblePreview by remember { mutableStateOf("") }
    LaunchedEffect(parsedRef) {
        val ref = parsedRef
        biblePreview = if (ref == null) "" else {
            delay(150)
            runCatching { loadVersePreview(ref) }.getOrDefault("")
        }
    }

    // Tab 1: Book target
    var pickedBook by remember(books) { mutableStateOf(books.firstOrNull()) }
    var showBookMenu by remember { mutableStateOf(false) }
    var sections by remember { mutableStateOf<List<BookSection>>(emptyList()) }
    var pickedSection by remember { mutableIntStateOf(0) }
    var showSectionMenu by remember { mutableStateOf(false) }
    var blocks by remember { mutableStateOf<List<BookBlock>>(emptyList()) }
    var pickedBlock by remember { mutableIntStateOf(0) } // 0 = whole section

    LaunchedEffect(pickedBook?.id) {
        val b = pickedBook
        if (b == null) {
            sections = emptyList()
            pickedSection = 0
        } else {
            sections = runCatching { loadSections(b.id) }.getOrDefault(emptyList())
            pickedSection = sections.firstOrNull()?.index ?: 0
        }
        pickedBlock = 0
    }
    LaunchedEffect(pickedBook?.id, pickedSection) {
        val b = pickedBook
        blocks = if (b == null || sections.isEmpty()) emptyList()
        else runCatching { loadBlocks(b.id, pickedSection) }.getOrDefault(emptyList())
        pickedBlock = 0
    }

    val bibleDraft = remember(parsedRef, bookNames) {
        parsedRef?.let { ref ->
            val name = bookNames[ref.book] ?: "Book ${ref.book}"
            val label = ReferenceFormatter.format(name, ref.chapter, ref.verseStart, ref.verseEnd)
            val start = ref.startId
            val end = ref.endId ?: VerseId.of(ref.book, ref.lastChapter, VerseId.END_OF_CHAPTER)
            LinkEndpoint(LinkEndpointKind.BIBLE, start = start.value, end = end.value) to label
        }
    }
    val bookDraft = remember(pickedBook, sections, pickedSection, pickedBlock) {
        val b = pickedBook ?: return@remember null
        val sec = sections.firstOrNull { it.index == pickedSection } ?: sections.firstOrNull()
        val secIdx = sec?.index ?: pickedSection
        val label = BookAnchor(
            bookId = b.id,
            bookTitle = b.name,
            section = secIdx,
            sectionTitle = sec?.title.orEmpty(),
            start = pickedBlock,
            end = pickedBlock,
        ).formatLabel()
        LinkEndpoint(
            kind = LinkEndpointKind.BOOK,
            bookId = b.id,
            section = secIdx,
            start = pickedBlock,
            end = pickedBlock,
        ) to label
    }

    val activeTarget = if (tab == 0) bibleDraft else bookDraft

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Add cross-link", style = MaterialTheme.typography.titleLarge)
            Text(
                "From: $sourceLabel",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    shape = CircleShape,
                ) { Text("Bible verse") }
                SegmentedButton(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    enabled = books.isNotEmpty(),
                    shape = CircleShape,
                ) { Text("Imported book") }
            }

            if (tab == 0) {
                OutlinedTextField(
                    value = bibleQuery,
                    onValueChange = { bibleQuery = it },
                    label = { Text("Reference (e.g. John 3:16 or Rom 8:1-4)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val target = bibleDraft
                if (target != null) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(target.second, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            if (biblePreview.isNotBlank()) {
                                Text(
                                    biblePreview,
                                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else if (bibleQuery.isNotBlank()) {
                    Text(
                        "Enter a verse or chapter reference such as Ps 23:1 or John 1:1-14.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                if (books.isEmpty()) {
                    Text(
                        "Import an EPUB, TXT, or Markdown book in Library first to link to a book.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showBookMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(pickedBook?.name ?: "Choose book", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.ArrowDropDown, null)
                        }
                        DropdownMenu(expanded = showBookMenu, onDismissRequest = { showBookMenu = false }) {
                            books.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { pickedBook = b; showBookMenu = false },
                                )
                            }
                        }

                        val secTitle = sections.firstOrNull { it.index == pickedSection }?.title ?: "Section ${pickedSection + 1}"
                        OutlinedButton(
                            onClick = { showSectionMenu = true },
                            enabled = sections.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(secTitle, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.ArrowDropDown, null)
                        }
                        DropdownMenu(expanded = showSectionMenu, onDismissRequest = { showSectionMenu = false }) {
                            sections.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(s.title.ifBlank { "Section ${s.index + 1}" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { pickedSection = s.index; showSectionMenu = false },
                                )
                            }
                        }

                        Text("Target paragraph (optional)", style = MaterialTheme.typography.labelMedium)
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 180.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            item(key = "whole-sec") {
                                val selected = pickedBlock == 0
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth().clickable { pickedBlock = 0 },
                                ) {
                                    Text(
                                        "Whole section",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            items(blocks, key = { it.blockIdx }) { blk ->
                                val selected = pickedBlock == blk.blockIdx
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth().clickable { pickedBlock = blk.blockIdx },
                                ) {
                                    Text(
                                        "¶${blk.blockIdx}  ${blk.text}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 500) note = it },
                label = { Text("Note (optional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            if (circles.isNotEmpty()) {
                HorizontalDivider()
                Text("Also share to Circle (optional)", style = MaterialTheme.typography.labelMedium)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedCircleId == null,
                        onClick = { selectedCircleId = null },
                        label = { Text("Personal only") },
                    )
                    circles.forEach { c ->
                        FilterChip(
                            selected = selectedCircleId == c.id,
                            onClick = { selectedCircleId = c.id },
                            label = { Text(c.name) },
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                FilledTonalButton(
                    onClick = {
                        val (target, targetLabel) = activeTarget ?: return@FilledTonalButton
                        onSave(CrossLinkDraft(target, targetLabel, note.trim(), selectedCircleId))
                    },
                    enabled = activeTarget != null,
                ) {
                    Text("Save link")
                }
            }
        }
    }
}
