package app.word.feature.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser
import app.word.feature.notes.MarkdownView

/** Screen width from which the margin sits beside the text rather than under it. */
private const val WIDE_MIN_DP = 600

/** Share of a wide screen's width taken by the text column; the margin column gets the rest. */
private const val TEXT_COLUMN_WEIGHT = 0.62f

/** What a margin card can do; one instance is shared by every card in the list. */
@Immutable
class MarginActions(
    val onOpen: (noteId: String) -> Unit,
    val onDelete: (noteId: String) -> Unit,
    val onHide: (noteId: String) -> Unit,
    val onRef: (BibleRef) -> Unit,
    val parser: ReferenceParser?,
)

/** True on tablets, foldables and phones in landscape. */
@Composable
fun isWideMargin(): Boolean = LocalConfiguration.current.screenWidthDp >= WIDE_MIN_DP

/**
 * Wraps one reader item with its margin notes: beside it in a right-hand column on wide screens, under it as
 * compact cards on narrow ones. [addNote], when set, adds a "+ note" button for the verses selected in this item.
 * The notes live inside the item's own lazy-list slot, so item keys and scroll anchoring are the plain reader's.
 */
@Composable
fun MarginRow(
    wide: Boolean,
    cards: List<MarginCard>,
    actions: MarginActions,
    modifier: Modifier = Modifier,
    /** Aligns the margin's first card with the first line of the text, which has its own top padding. */
    marginTop: Dp = 0.dp,
    addNote: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (wide) {
        Row(modifier.fillMaxWidth()) {
            Box(Modifier.weight(TEXT_COLUMN_WEIGHT)) { content() }
            Spacer(Modifier.width(12.dp))
            MarginColumn(cards, actions, addNote, Modifier.weight(1f - TEXT_COLUMN_WEIGHT).padding(top = marginTop))
        }
    } else {
        Column(modifier.fillMaxWidth()) {
            content()
            if (cards.isNotEmpty() || addNote != null) {
                Column(Modifier.padding(top = 4.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    cards.forEach { key(it.noteId) { MarginNoteCard(it, actions) } }
                    addNote?.let { AddMarginNote(it) }
                }
            }
        }
    }
}

/** The wide layout's margin: a stack of cards that pushes later ones down, with "+N more" once it gets long. */
@Composable
private fun MarginColumn(cards: List<MarginCard>, actions: MarginActions, addNote: (() -> Unit)?, modifier: Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val stack = MarginPlacement.stack(cards, expanded)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        stack.shown.forEach { key(it.noteId) { MarginNoteCard(it, actions) } }
        if (stack.hidden > 0) {
            TextButton(onClick = { expanded = true }) { Text("+${stack.hidden} more") }
        } else if (expanded && cards.size > MarginPlacement.MAX_VISIBLE) {
            TextButton(onClick = { expanded = false }) { Text("Show fewer") }
        }
        addNote?.let { AddMarginNote(it) }
    }
}

@Composable
private fun AddMarginNote(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
        Text("note")
    }
}

/**
 * One note: a thin rule on the left like a journaling Bible, the reference, then the rendered Markdown, collapsed
 * to about four lines when long. Tap opens the editor, long-press offers Edit, Delete and Hide.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MarginNoteCard(card: MarginCard, actions: MarginActions) {
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable(card.noteId) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val collapsed = card.long && !expanded
    val body = scheme.surfaceContainerLow

    Box {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                .background(body)
                .drawBehind { drawRect(scheme.primary, size = Size(2.dp.toPx(), size.height)) }
                .combinedClickable(onClick = { actions.onOpen(card.noteId) }, onLongClick = { menu = true })
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(
                card.label,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.title.isNotEmpty()) {
                Text(card.title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
            }
            if (card.body.isNotEmpty()) {
                CardBody(card.body, collapsed, fadeTo = body, actions, Modifier.padding(top = 2.dp))
            }
            if (card.long) {
                Text(
                    if (expanded) "less" else "more",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                    modifier = Modifier.clickable { expanded = !expanded }.padding(top = 2.dp, bottom = 2.dp),
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                onClick = { menu = false; actions.onOpen(card.noteId) },
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                onClick = { menu = false; actions.onDelete(card.noteId) },
            )
            DropdownMenuItem(
                text = { Text("Hide from margin") },
                leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                onClick = { menu = false; actions.onHide(card.noteId) },
            )
        }
    }
}

/** Note Markdown at margin size, clipped to [COLLAPSED_LINES] lines with a fade while [collapsed]. */
@Composable
private fun CardBody(markdown: String, collapsed: Boolean, fadeTo: Color, actions: MarginActions, modifier: Modifier) {
    val base = MaterialTheme.typography
    val compact = remember(base) {
        // The notes feature's MarkdownView sets everything in bodyLarge; shrink the type scale for the margin.
        val body = base.bodyMedium.copy(fontSize = BODY_SP.sp, lineHeight = LINE_SP.sp)
        base.copy(
            bodyLarge = body,
            headlineSmall = body.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
            titleLarge = body.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp),
            titleMedium = body.copy(fontWeight = FontWeight.SemiBold),
            titleSmall = body.copy(fontWeight = FontWeight.SemiBold),
        )
    }
    val maxHeight = with(LocalDensity.current) { (COLLAPSED_LINES * LINE_SP).sp.toDp() }
    val fade = with(LocalDensity.current) { 22.dp.toPx() }
    MaterialTheme(colorScheme = MaterialTheme.colorScheme, shapes = MaterialTheme.shapes, typography = compact) {
        MarkdownView(
            markdown = markdown,
            parser = actions.parser,
            onRef = actions.onRef,
            // A wiki link to another note has no place to go from the reader, so a tap opens this note instead.
            onWikiLink = null,
            modifier = if (!collapsed) modifier else modifier
                .heightIn(max = maxHeight)
                .clipToBounds()
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(listOf(Color.Transparent, fadeTo), startY = size.height - fade, endY = size.height),
                        topLeft = Offset(0f, size.height - fade),
                        size = Size(size.width, fade),
                    )
                },
        )
    }
}

private const val COLLAPSED_LINES = 4
private const val BODY_SP = 13
private const val LINE_SP = 18
