package app.word.feature.reader

import app.word.core.designsystem.FluidSpring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.word.core.designsystem.container
import app.word.core.designsystem.isDarkScheme
import app.word.core.model.VerseId

/** A character range of a rendered paragraph that belongs to a verse (and optionally a word or footnote). */
@Immutable
class HitSpan(
    val start: Int,
    val end: Int,
    val verse: VerseId,
    val strongs: String?,
    val footnoteMarker: String?,
    val footnoteText: String?,
    /** The note dot next to a verse number (opens the notes anchored there). */
    val noteMark: Boolean = false,
    /** The verse number (and bookmark mark) itself: tapping it seeks the audio. */
    val verseNumber: Boolean = false,
)

@Immutable
class RenderedParagraph(val text: AnnotatedString, val spans: List<HitSpan>) {
    /** Character range of [verse] in this paragraph, or null if it is not here. */
    fun rangeOf(verse: VerseId): IntRange? {
        var lo = Int.MAX_VALUE
        var hi = -1
        for (s in spans) if (s.verse == verse) { lo = minOf(lo, s.start); hi = maxOf(hi, s.end) }
        return if (hi > lo) lo until hi else null
    }
}

@Immutable
data class ReaderColors(
    val verseNumber: Color,
    val footnote: Color,
    val selection: Color,
    val flash: Color,
    val bookmark: Color,
    val note: Color,
)

/** Builds one [AnnotatedString] for a whole paragraph/stanza (not one composable per word). */
fun renderParagraph(
    p: ReaderItem.Paragraph,
    showVerseNumbers: Boolean,
    colors: ReaderColors,
    selected: Set<VerseId>,
    flash: VerseId?,
    marks: ParagraphMarks = ParagraphMarks.NONE,
): RenderedParagraph {
    val spans = ArrayList<HitSpan>()
    val text = AnnotatedString.Builder().apply {
        for (line in p.lines) {
            val indent = if (p.poetry) ((line.level - 1).coerceAtLeast(0) * 1.5f) else 0f
            val style = if (p.poetry) {
                ParagraphStyle(textIndent = TextIndent(firstLine = indent.em, restLine = (indent + 1.5f).em))
            } else ParagraphStyle()
            withStyle(style) {
                for (run in line.runs) {
                    val bg = when {
                        run.verse in selected -> colors.selection
                        run.verse == flash -> colors.flash
                        else -> marks.highlights[run.verse] ?: Color.Unspecified
                    }
                    val start = length
                    when (run) {
                        is Run.Number -> {
                            val bookmarked = run.verse in marks.bookmarks
                            val noted = run.verse in marks.notes
                            if (showVerseNumbers) {
                                withStyle(
                                    SpanStyle(
                                        fontSize = 0.62.em, fontWeight = FontWeight.SemiBold, color = colors.verseNumber,
                                        baselineShift = BaselineShift.Superscript, background = bg,
                                    ),
                                ) { append(run.verse.verse.toString()) }
                            }
                            if (bookmarked) {
                                withStyle(
                                    SpanStyle(
                                        fontSize = 0.62.em, color = colors.bookmark,
                                        baselineShift = BaselineShift.Superscript, background = bg,
                                    ),
                                ) { append("\u25C6") }
                            }
                            if (showVerseNumbers || bookmarked) spans += HitSpan(start, length, run.verse, null, null, null, verseNumber = true)
                            if (noted) {
                                val noteStart = length
                                withStyle(
                                    SpanStyle(
                                        fontSize = 0.8.em, color = colors.note,
                                        baselineShift = BaselineShift.Superscript, background = bg,
                                    ),
                                ) { append("\u25CF") }
                                spans += HitSpan(noteStart, length, run.verse, null, null, null, noteMark = true)
                            }
                            if (showVerseNumbers || bookmarked || noted) {
                                val spaceStart = length
                                withStyle(SpanStyle(background = bg)) { append(" ") }
                                if (!noted) spans += HitSpan(spaceStart, length, run.verse, null, null, null)
                            }
                        }
                        is Run.Words -> {
                            withStyle(
                                SpanStyle(
                                    fontStyle = if (run.supplied) FontStyle.Italic else null,
                                    background = bg,
                                ),
                            ) { append(run.text) }
                            val lead = run.text.length - run.text.trimStart().length
                            val s = if (run.strongs != null) start + lead else start
                            spans += HitSpan(s, length, run.verse, run.strongs, null, null)
                        }
                        is Run.FootnoteMark -> {
                            withStyle(
                                SpanStyle(
                                    fontSize = 0.62.em, fontWeight = FontWeight.SemiBold, color = colors.footnote,
                                    baselineShift = BaselineShift.Superscript, background = bg,
                                ),
                            ) { append(run.marker) }
                            spans += HitSpan(start, length, run.verse, null, run.marker, run.note)
                        }
                    }
                }
            }
        }
    }.toAnnotatedString()
    return RenderedParagraph(text, spans)
}

/** Callbacks for taps inside a paragraph. */
class ParagraphActions(
    val onWord: (strongs: String, verse: VerseId) -> Unit,
    val onFootnote: (marker: String, text: String) -> Unit,
    val onToggleVerse: (VerseId) -> Unit,
    val onLongPressVerse: (VerseId) -> Unit,
    val onNoteMark: (VerseId) -> Unit = {},
    /** A tap on a verse number (outside selection mode). */
    val onVerseNumber: (VerseId) -> Unit = {},
)

@Composable
fun ParagraphText(
    item: ReaderItem.Paragraph,
    settings: app.word.core.data.ReaderSettings,
    textStyle: TextStyle,
    selection: Set<VerseId>,
    flash: VerseId?,
    actions: ParagraphActions,
    annotations: Annotations = Annotations.EMPTY,
    /** The verse being read aloud, drawn as an animated tint under the text (kept apart from user highlights). */
    following: VerseId? = null,
    /** Reports the window-Y of the followed verse's top whenever it is (re)laid out. */
    onFollowPosition: ((verse: VerseId, windowY: Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = remember(scheme) {
        ReaderColors(
            verseNumber = scheme.primary,
            footnote = scheme.tertiary,
            selection = scheme.primaryContainer.copy(alpha = 0.75f),
            flash = scheme.tertiaryContainer,
            bookmark = scheme.tertiary,
            note = scheme.primary,
        )
    }
    val dark = isDarkScheme()
    val marks = remember(item, annotations, dark) {
        annotations.marksFor(item.verses) { it.container(dark) }
    }
    val mySelection = remember(item, selection) { item.verses.filterTo(HashSet()) { it in selection } }
    val myFlash = flash?.takeIf { it in item.verses }
    val rendered = remember(item, settings.showVerseNumbers, colors, mySelection, myFlash, marks) {
        renderParagraph(item, settings.showVerseNumbers, colors, mySelection, myFlash, marks)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val selectionActive by rememberUpdatedState(selection.isNotEmpty())
    val strongsEnabled by rememberUpdatedState(settings.strongsTapEnabled)
    val currentActions by rememberUpdatedState(actions)
    val slack = with(LocalDensity.current) { 14.dp.toPx() }
    val numberSlack = with(LocalDensity.current) { 5.dp.toPx() }

    val myFollow = following?.takeIf { it in item.verses }
    val fade by animateFloatAsState(if (myFollow != null) 1f else 0f, FluidSpring.gentle(), label = "followFade")
    val enter = remember { Animatable(1f) }
    LaunchedEffect(myFollow) {
        if (myFollow != null) { enter.snapTo(0f); enter.animateTo(1f, FluidSpring.morph()) }
    }
    val lastFollow = remember { arrayOfNulls<VerseId>(1) }
    if (myFollow != null) lastFollow[0] = myFollow
    val fill = scheme.primaryContainer
    val accent = scheme.primary
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val reportFollow by rememberUpdatedState(onFollowPosition)
    LaunchedEffect(myFollow, layout, rendered) {
        val v = myFollow ?: return@LaunchedEffect
        val l = layout ?: return@LaunchedEffect
        val c = coords ?: return@LaunchedEffect
        val r = rendered.rangeOf(v) ?: return@LaunchedEffect
        val top = l.getPathForRange(r.first, r.last + 1).getBounds().top
        reportFollow?.invoke(v, c.positionInWindow().y + top)
    }

    Box(modifier) {
        Text(
            text = rendered.text,
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurface,
            onTextLayout = { layout = it },
            modifier = Modifier
                .onGloballyPositioned { coords = it }
                .drawWithContent {
                    val a = fade * enter.value
                    val v = lastFollow[0]
                    val l = layout
                    val r = if (a > 0.01f && v != null && l != null) rendered.rangeOf(v) else null
                    val path = r?.let { l!!.getPathForRange(it.first, (it.last + 1).coerceAtMost(l.layoutInput.text.length)) }
                    if (path != null) drawPath(path, fill, alpha = 0.85f * a)
                    drawContent()
                    if (path != null) drawPath(path, accent, alpha = 0.10f * a)
                }
                .pointerInput(rendered) {
                detectTapGestures(
                    onTap = { pos ->
                        val l = layout ?: return@detectTapGestures
                        val hit = hitTest(l, rendered.spans, pos, slack, numberSlack)
                        if (hit == null) return@detectTapGestures
                        when {
                            selectionActive -> currentActions.onToggleVerse(hit.verse)
                            hit.noteMark -> currentActions.onNoteMark(hit.verse)
                            hit.footnoteText != null ->
                                currentActions.onFootnote(hit.footnoteMarker.orEmpty(), hit.footnoteText)
                            hit.verseNumber -> currentActions.onVerseNumber(hit.verse)
                            hit.strongs != null && strongsEnabled -> currentActions.onWord(hit.strongs, hit.verse)
                        }
                    },
                    onLongPress = { pos ->
                        val l = layout ?: return@detectTapGestures
                        val hit = hitTest(l, rendered.spans, pos, Float.MAX_VALUE)
                        if (hit != null) currentActions.onLongPressVerse(hit.verse)
                    },
                )
            },
        )
    }
}

/** Finds the span under [pos]; footnote markers get an enlarged touch target. */
internal fun hitTest(layout: TextLayoutResult, spans: List<HitSpan>, pos: Offset, slack: Float, numberSlack: Float = 0f): HitSpan? {
    if (spans.isEmpty()) return null
    for (s in spans) {
        if ((s.footnoteText == null && !s.noteMark) || slack == Float.MAX_VALUE) continue
        val box = layout.getBoundingBox(s.start)
        if (pos.x in (box.left - slack)..(box.right + slack) && pos.y in (box.top - slack)..(box.bottom + slack)) return s
    }
    if (slack != Float.MAX_VALUE) {
        // Verse numbers are tiny superscripts: allow a little slack, but less than footnotes so words stay tappable.
        for (s in spans) {
            if (!s.verseNumber) continue
            val a = layout.getBoundingBox(s.start)
            val b = layout.getBoundingBox((s.end - 1).coerceAtLeast(s.start))
            if (pos.x in (a.left - numberSlack)..(b.right + numberSlack) && pos.y in (a.top - numberSlack)..(a.bottom + numberSlack)) return s
        }
    }
    val line = layout.getLineForVerticalPosition(pos.y)
    if (slack != Float.MAX_VALUE) {
        if (pos.x > layout.getLineRight(line) + slack || pos.x < layout.getLineLeft(line) - slack) return null
    }
    val offset = layout.getOffsetForPosition(pos)
    return spans.firstOrNull { offset >= it.start && offset < it.end }
        ?: spans.lastOrNull { it.start <= offset }
}
