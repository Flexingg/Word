package app.word.feature.notes

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import app.word.core.markdown.LiveMarkdown
import app.word.core.markdown.LiveMarkdown.Style
import app.word.core.model.ReferenceParser

/** How each [LiveMarkdown.Style] looks in the editor. */
internal typealias LiveStyles = Map<Style, SpanStyle>

@Composable
internal fun rememberLiveStyles(): LiveStyles {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        val heading = FontWeight.SemiBold
        mapOf(
            Style.Bold to SpanStyle(fontWeight = FontWeight.Bold),
            Style.Italic to SpanStyle(fontStyle = FontStyle.Italic),
            Style.Code to SpanStyle(fontFamily = FontFamily.Monospace, background = scheme.surfaceContainerHighest),
            Style.CodeBlock to SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 16.sp, background = scheme.surfaceContainerHigh),
            Style.Link to SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline),
            Style.Ref to SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline),
            Style.Topic to SpanStyle(color = scheme.tertiary, textDecoration = TextDecoration.Underline, fontStyle = FontStyle.Italic),
            Style.Tag to SpanStyle(color = scheme.secondary, fontWeight = FontWeight.Medium, background = scheme.secondaryContainer.copy(alpha = 0.5f)),
            Style.Heading1 to SpanStyle(fontSize = 27.sp, fontWeight = heading),
            Style.Heading2 to SpanStyle(fontSize = 23.sp, fontWeight = heading),
            Style.Heading3 to SpanStyle(fontSize = 20.sp, fontWeight = heading),
            Style.Heading4 to SpanStyle(fontSize = 18.sp, fontWeight = heading),
            Style.Quote to SpanStyle(fontStyle = FontStyle.Italic, color = scheme.onSurfaceVariant),
            Style.QuoteBar to SpanStyle(color = scheme.primary, fontWeight = FontWeight.Bold),
            Style.Marker to SpanStyle(color = scheme.onSurfaceVariant.copy(alpha = 0.5f)),
            Style.ListMarker to SpanStyle(color = scheme.primary, fontWeight = FontWeight.Bold),
            Style.TaskDone to SpanStyle(color = scheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough),
            Style.Rule to SpanStyle(color = scheme.onSurfaceVariant.copy(alpha = 0.45f)),
        )
    }
}

/**
 * Renders Markdown inside the editing field. The text stays exactly what was typed (offsets map one to one through
 * [LiveMarkdown.Projection]); styling is laid over it and the syntax markers are hidden on every line except those in
 * [editingLines], so the note reads like the finished page until the cursor reaches a line.
 */
internal class LiveMarkdownTransformation(
    private val parser: ReferenceParser?,
    private val editingLines: IntRange?,
    private val styles: LiveStyles,
    /** Wiki (Labs): whether a `[[page]]` is a note; null leaves wiki styling off. */
    private val noteExists: ((String) -> Boolean)? = null,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val analysis = LiveMarkdown.analyze(raw, parser, noteExists)
        val applied = analysis.edits.filter { editingLines == null || it.line !in editingLines }
        val projection = LiveMarkdown.Projection(raw, applied)
        val shown = buildAnnotatedString {
            append(projection.text)
            for (run in analysis.runs) {
                val style = styles[run.style] ?: continue
                val from = projection.toTransformed(run.start)
                val to = projection.toTransformed(run.end)
                if (to > from) addStyle(style, from, to)
            }
        }
        return TransformedText(
            shown,
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = projection.toTransformed(offset)
                override fun transformedToOriginal(offset: Int) = projection.toOriginal(offset)
            },
        )
    }

    override fun equals(other: Any?): Boolean =
        other is LiveMarkdownTransformation && other.parser === parser && other.editingLines == editingLines && other.styles === styles &&
            other.noteExists === noteExists

    override fun hashCode(): Int =
        31 * (31 * (31 * System.identityHashCode(parser) + (editingLines?.hashCode() ?: 0)) + System.identityHashCode(styles)) +
            System.identityHashCode(noteExists)
}

/** Source lines touched by the selection, or null when the field is not being edited (everything renders). */
internal fun editingLines(value: TextFieldValue, focused: Boolean): IntRange? {
    if (!focused) return null
    fun lineOf(offset: Int): Int = value.text.take(offset.coerceIn(0, value.text.length)).count { it == '\n' }
    return lineOf(value.selection.min)..lineOf(value.selection.max)
}
