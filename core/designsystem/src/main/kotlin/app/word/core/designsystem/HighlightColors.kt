package app.word.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.word.core.model.HighlightColor

/**
 * Verse highlight backgrounds. Light theme uses soft pastels under dark text; dark and AMOLED use deeper,
 * desaturated containers under light text, so the verse text stays readable on both.
 */
fun HighlightColor.container(dark: Boolean): Color = if (dark) when (this) {
    HighlightColor.YELLOW -> Color(0xFF5E5300)
    HighlightColor.GREEN -> Color(0xFF2F5A2C)
    HighlightColor.BLUE -> Color(0xFF24476E)
    HighlightColor.RED -> Color(0xFF6B2B2B)
    HighlightColor.PURPLE -> Color(0xFF4C3470)
    HighlightColor.ORANGE -> Color(0xFF6A4210)
} else when (this) {
    HighlightColor.YELLOW -> Color(0xFFFFF3A3)
    HighlightColor.GREEN -> Color(0xFFC8EDB6)
    HighlightColor.BLUE -> Color(0xFFBFE0FF)
    HighlightColor.RED -> Color(0xFFFFC9C9)
    HighlightColor.PURPLE -> Color(0xFFE3CBFF)
    HighlightColor.ORANGE -> Color(0xFFFFD9A8)
}

/** True when the current colour scheme is dark (also covers AMOLED black). */
@Composable
fun isDarkScheme(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

@Composable
fun HighlightColor.container(): Color = container(isDarkScheme())
