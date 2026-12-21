package app.word.core.designsystem

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

/*
 * Inset grouped lists: related rows share one rounded card on the page colour, separated by inset hairlines, with a
 * small accent header above each group. Calm content surfaces, no hard borders in light mode.
 */

/** Small accent label above a [FluidGroup]. */
@Composable
fun FluidSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, top = 16.dp, bottom = 2.dp),
    )
}

/** One rounded card holding a group of rows. Put [FluidGroupDivider] between rows. */
@Composable
fun FluidGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(FluidRadius.lg)
    val dark = LocalFluidStyle.current.dark
    val scheme = MaterialTheme.colorScheme
    val base = if (dark) scheme.surfaceContainer else scheme.surfaceContainerLowest
    Surface(
        shape = shape,
        color = lerp(base, scheme.primary, if (dark) 0.055f else 0.035f),
        modifier = modifier
            .fillMaxWidth()
            // Dark mode lifts the card with a faint contour glow instead of a shadow.
            .then(
                if (dark) Modifier.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent)), shape)
                else Modifier,
            ),
    ) { Column(content = content) }
}

/** Hairline between rows of a [FluidGroup], inset from the leading edge. */
@Composable
fun FluidGroupDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
