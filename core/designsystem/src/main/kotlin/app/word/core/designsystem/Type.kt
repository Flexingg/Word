package app.word.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Bundled Source Serif 4 (SIL OFL 1.1) so no Play Services downloadable fonts are needed. */
val ScriptureFontFamily = FontFamily(
    Font(R.font.source_serif_4_regular, FontWeight.Normal),
    Font(R.font.source_serif_4_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.source_serif_4_semibold, FontWeight.SemiBold),
)

/** Bundled Plus Jakarta Sans (SIL OFL 1.1) for expressive headings, titles, and labels. */
val WordDisplay = FontFamily(
    Font(R.font.word_jakarta_medium, FontWeight.Medium),
    Font(R.font.word_jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.word_jakarta_extrabold, FontWeight.ExtraBold),
)

private fun displayStyle(size: Int, height: Int, spacing: Float, weight: FontWeight = FontWeight.ExtraBold) =
    TextStyle(fontFamily = WordDisplay, fontWeight = weight, fontSize = size.sp, lineHeight = height.sp, letterSpacing = spacing.sp)

/** Reading text styles for scripture; separate from UI typography. */
data class ScriptureTypography(
    val verse: TextStyle = TextStyle(
        fontFamily = ScriptureFontFamily, fontSize = 19.sp, lineHeight = 31.sp, letterSpacing = 0.1.sp,
    ),
    val verseNumber: TextStyle = TextStyle(
        fontFamily = ScriptureFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
    ),
    val heading: TextStyle = TextStyle(
        fontFamily = ScriptureFontFamily, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold,
    ),
)

/** Expressive Material type scale with Plus Jakarta Sans for headings/labels and calm system body copy. */
internal val WordTypography = Typography(
    displayLarge = displayStyle(48, 56, -1.6f),
    displayMedium = displayStyle(42, 50, -1.2f),
    displaySmall = displayStyle(36, 44, -1.0f),
    headlineLarge = displayStyle(32, 40, -0.9f),
    headlineMedium = displayStyle(26, 34, -0.6f),
    headlineSmall = displayStyle(22, 30, -0.4f),
    titleLarge = displayStyle(19, 26, -0.3f),
    titleMedium = displayStyle(16, 23, -0.15f, FontWeight.SemiBold),
    titleSmall = displayStyle(14, 20, 0f, FontWeight.SemiBold),
    labelLarge = displayStyle(14, 20, 0f, FontWeight.SemiBold),
    labelMedium = displayStyle(12, 16, 0.1f, FontWeight.SemiBold),
    labelSmall = displayStyle(11, 16, 0.15f, FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp),
)

/** Scripture body style driven by the user's reader settings (shared by the reader and the settings preview). */
fun scriptureTextStyle(fontSizeSp: Float, lineHeightMultiplier: Float): TextStyle = TextStyle(
    fontFamily = ScriptureFontFamily,
    fontSize = fontSizeSp.sp,
    lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
    letterSpacing = 0.1.sp,
)
