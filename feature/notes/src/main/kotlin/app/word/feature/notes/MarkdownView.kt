package app.word.feature.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.word.core.markdown.MarkdownDoc
import app.word.core.markdown.MdBlock
import app.word.core.markdown.MdSpan
import app.word.core.markdown.WikiSyntax
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser

/**
 * Builds styled text for [spans]; scripture references and wikilinks become tappable via [onRef]. The wiki
 * passes [onWikiLink] (a note or topic link, with its raw `Page#heading` target), [onBookLink] (`[[book:...]]`),
 * and [onTag] (an inline `#tag`).
 */
fun spansToAnnotated(
    spans: List<MdSpan>,
    linkColor: Color,
    codeBackground: Color,
    onRef: (BibleRef) -> Unit,
    onWikiLink: ((target: String) -> Unit)? = null,
    onTag: ((tag: String) -> Unit)? = null,
    onBookLink: ((WikiSyntax.BookWikiRef) -> Unit)? = null,
): AnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
    return buildAnnotatedString {
        for (s in spans) when (s) {
            is MdSpan.Text -> {
                val style = SpanStyle(
                    fontWeight = if (s.bold) FontWeight.Bold else null,
                    fontStyle = if (s.italic) FontStyle.Italic else null,
                )
                val tags = if (onTag == null) emptyList() else WikiSyntax.tagRanges(s.text)
                var at = 0
                for (t in tags) {
                    withStyle(style) { append(s.text, at, t.start) }
                    withLink(LinkAnnotation.Clickable("tag", linkStyle) { onTag?.invoke(t.name) }) {
                        withStyle(style) { append(s.text, t.start, t.end) }
                    }
                    at = t.end
                }
                withStyle(style) { append(s.text, at, s.text.length) }
            }
            is MdSpan.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) { append(s.text) }
            is MdSpan.Link -> withLink(LinkAnnotation.Url(s.url, linkStyle)) { append(s.label) }
            is MdSpan.Wiki -> {
                val ref = s.ref
                val bookRef = s.bookRef
                val shown = if (s.label == s.target) s.label.replace('#', ':') else s.label
                if (ref != null) withLink(LinkAnnotation.Clickable("ref", linkStyle) { onRef(ref) }) { append(shown) }
                else if (bookRef != null && onBookLink != null) {
                    withLink(LinkAnnotation.Clickable("book", linkStyle) { onBookLink(bookRef) }) { append(shown) }
                } else if (onWikiLink != null) withLink(LinkAnnotation.Clickable("wiki", linkStyle) { onWikiLink(s.target) }) { append(shown) }
                else withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = linkColor)) { append(shown) }
            }
            is MdSpan.Ref -> withLink(LinkAnnotation.Clickable("ref", linkStyle) { onRef(s.ref) }) {
                withStyle(
                    SpanStyle(
                        fontWeight = if (s.bold) FontWeight.Bold else null,
                        fontStyle = if (s.italic) FontStyle.Italic else null,
                    ),
                ) { append(s.text) }
            }
        }
    }
}

/**
 * Renders note Markdown: headings, bold / italic, lists, checklists (tap a box to toggle), quotes, code,
 * rules and links. References such as "John 3:16" and `[[John 3#16]]` call [onRef].
 */
@Composable
fun MarkdownView(
    markdown: String,
    parser: ReferenceParser?,
    onRef: (BibleRef) -> Unit,
    modifier: Modifier = Modifier,
    onToggleTask: ((line: Int) -> Unit)? = null,
    onWikiLink: ((target: String) -> Unit)? = null,
    onTag: ((tag: String) -> Unit)? = null,
    onBookLink: ((WikiSyntax.BookWikiRef) -> Unit)? = null,
) {
    val blocks = remember(markdown, parser) { MarkdownDoc.parse(markdown, parser) }
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val link = scheme.primary
    val codeBg = scheme.surfaceContainerHighest
    fun annotated(spans: List<MdSpan>) = spansToAnnotated(spans, link, codeBg, onRef, onWikiLink, onTag, onBookLink)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { b ->
            when (b) {
                // Headings carry no tags: `# Title` is a heading, and a `#word` inside one stays text.
                is MdBlock.Heading -> Text(
                    spansToAnnotated(b.spans, link, codeBg, onRef, onWikiLink, onBookLink = onBookLink),
                    style = when (b.level) {
                        1 -> type.headlineSmall
                        2 -> type.titleLarge
                        3 -> type.titleMedium
                        else -> type.titleSmall
                    }.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(top = if (b.level <= 2) 6.dp else 2.dp),
                )
                is MdBlock.Paragraph -> Text(annotated(b.spans), style = type.bodyLarge)
                is MdBlock.Bullet -> ListRow("•", b.depth) { Text(annotated(b.spans), style = type.bodyLarge) }
                is MdBlock.Numbered -> ListRow("${b.number}.", b.depth) { Text(annotated(b.spans), style = type.bodyLarge) }
                is MdBlock.Task -> Row(
                    Modifier.padding(start = (b.depth * 16).dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Checkbox(
                        checked = b.checked,
                        onCheckedChange = onToggleTask?.let { toggle -> { toggle(b.line) } },
                        enabled = onToggleTask != null,
                        modifier = Modifier.height(24.dp).padding(end = 4.dp),
                    )
                    Text(
                        annotated(b.spans),
                        style = type.bodyLarge.let {
                            if (b.checked) it.copy(color = scheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough) else it
                        },
                    )
                }
                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(scheme.primary))
                    Text(
                        annotated(b.spans),
                        style = type.bodyLarge.copy(fontStyle = FontStyle.Italic, color = scheme.onSurfaceVariant),
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                is MdBlock.Code -> Surface(shape = MaterialTheme.shapes.medium, color = codeBg, modifier = Modifier.fillMaxWidth()) {
                    Text(b.text, style = TextStyle(fontFamily = FontFamily.Monospace), modifier = Modifier.padding(12.dp))
                }
                MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun ListRow(marker: String, depth: Int, content: @Composable () -> Unit) {
    Row(Modifier.padding(start = (depth * 16).dp)) {
        Text(marker, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(24.dp))
        content()
    }
}
