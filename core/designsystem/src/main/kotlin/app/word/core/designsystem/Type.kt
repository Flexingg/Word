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

internal val WordTypography = Typography()
