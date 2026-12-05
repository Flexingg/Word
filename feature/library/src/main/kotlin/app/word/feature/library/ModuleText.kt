package app.word.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.word.core.modules.Block
import app.word.core.modules.BlockKind
import app.word.core.modules.Style
import app.word.core.modules.StyledText

/** A module entry's marked-up text ([app.word.core.modules.Mk]) as paragraphs, headings and styled runs. */
@Composable
fun ModuleText(raw: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val blocks = remember(raw) { StyledText.blocks(raw) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            when (block.kind) {
                BlockKind.HEADING -> Text(
                    block.annotated(),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(top = 6.dp),
                )
                BlockKind.SUBHEADING -> Text(
                    block.annotated(),
                    style = MaterialTheme.typography.titleSmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BlockKind.POETRY -> Text(block.annotated(), style = style, modifier = Modifier.padding(start = 16.dp))
                BlockKind.PARAGRAPH -> Text(block.annotated(), style = style)
            }
        }
    }
}

private fun Block.annotated(): AnnotatedString = buildAnnotatedString {
    append(text)
    for (s in spans) {
        addStyle(
            when (s.style) {
                Style.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                Style.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                Style.SMALL_CAPS -> SpanStyle(fontFeatureSettings = "smcp")
                Style.SUPER -> SpanStyle(fontSize = 0.7.em, baselineShift = BaselineShift.Superscript)
            },
            s.start,
            s.end,
        )
    }
}
