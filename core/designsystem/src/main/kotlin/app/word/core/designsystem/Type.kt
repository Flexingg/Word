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

/** Material type scale with Living Flow weights: medium-weight titles and headlines, slightly roomier body text. */
internal val WordTypography = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Medium),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Medium),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Medium),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Medium),
        bodyLarge = bodyLarge.copy(lineHeight = 26.sp),
        bodyMedium = bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
    )
}

/** Scripture body style driven by the user's reader settings (shared by the reader and the settings preview). */
fun scriptureTextStyle(fontSizeSp: Float, lineHeightMultiplier: Float): TextStyle = TextStyle(
    fontFamily = ScriptureFontFamily,
    fontSize = fontSizeSp.sp,
    lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
    letterSpacing = 0.1.sp,
)
