package app.word.feature.memory

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import app.word.core.designsystem.scriptureTextStyle

/**
 * The verse as running text. Hidden words show their blank (or first letter) and open when tapped; a word the learner
 * uncovered keeps an accent colour so they can see what they missed.
 */
@Composable
fun ClozeText(card: ReviewCardUi, onReveal: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val blank = SpanStyle(color = scheme.primary, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)
    val uncovered = SpanStyle(color = scheme.tertiary, fontWeight = FontWeight.SemiBold)
    val text = remember(card.parts, card.revealed, card.allRevealed, scheme) {
        buildAnnotatedString {
            card.parts.forEachIndexed { i, part ->
                when {
                    !part.hidden -> append(part.text)
                    card.isCovered(i) -> withLink(
                        LinkAnnotation.Clickable("blank-$i", TextLinkStyles(blank)) { onReveal(i) },
                    ) { append(part.hint) }
                    else -> withStyle(uncovered) { append(part.text) }
                }
            }
        }
    }
    Text(text, modifier.fillMaxWidth(), style = scriptureTextStyle(fontSizeSp = 22f, lineHeightMultiplier = 1.5f), color = scheme.onSurface)
}
