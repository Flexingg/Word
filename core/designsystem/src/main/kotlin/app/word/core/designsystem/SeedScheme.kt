package app.word.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import app.word.core.model.ColorStyle
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Material-style tonal palettes from a single seed colour. Colours are worked in CIE LCh, whose lightness L* is
 * the same "tone" (0 black – 100 white) Material uses, so tone 40 primaries and tone 90 containers read the way
 * Material's own schemes do: on-colours always contrast, whatever colour was picked.
 */
object SeedScheme {
    /** One hue at one vividness, any tone. Chroma is pulled in at each tone until the colour fits sRGB. */
    class Palette(val hue: Float, val chroma: Float) {
        private val cache = HashMap<Int, Color>()
        fun tone(t: Int): Color = cache.getOrPut(t) { lchToColor(t.toFloat(), chroma, hue) }
    }

    data class Seed(val hue: Float, val chroma: Float)

    fun seedOf(color: Color): Seed {
        val (_, a, b) = colorToLab(color)
        return Seed(hue = ((Math.toDegrees(atan2(b, a).toDouble()).toFloat()) + 360f) % 360f, chroma = hypot(a, b))
    }

    /** The primary keeps close to the picked colour's vividness, so the theme looks like the colour chosen. */
    fun primary(seed: Seed) = Palette(seed.hue, max(seed.chroma, 36f))
    fun secondary(seed: Seed) = Palette(seed.hue, 16f)
    fun tertiary(seed: Seed) = Palette((seed.hue + 60f) % 360f, max(24f, seed.chroma / 2f))
    fun neutral(seed: Seed) = Palette(seed.hue, 4f)
    fun neutralVariant(seed: Seed) = Palette(seed.hue, 8f)

    fun scheme(seedColor: Color, dark: Boolean, style: ColorStyle = ColorStyle.BALANCED): ColorScheme {
        if (style.isMaterial) return materialPalette(style, seedColor, dark)
        val seed = seedOf(seedColor)
        fun palette(standard: Palette, vivid: Float) = when (style) {
            ColorStyle.MONOTONE -> Palette(0f, 0f)
            ColorStyle.VIVID -> Palette(standard.hue, max(vivid, standard.chroma * 1.4f))
            else -> standard
        }
        val p = palette(primary(seed), 90f)
        val s = palette(secondary(seed), 42f)
        val t = palette(tertiary(seed), 60f)
        val n = palette(neutral(seed), 6f)
        val nv = palette(neutralVariant(seed), 12f)
        return if (dark) darkColorScheme(
            primary = p.tone(80), onPrimary = p.tone(20), primaryContainer = p.tone(30), onPrimaryContainer = p.tone(90),
            inversePrimary = p.tone(40),
            secondary = s.tone(80), onSecondary = s.tone(20), secondaryContainer = s.tone(30), onSecondaryContainer = s.tone(90),
            tertiary = t.tone(80), onTertiary = t.tone(20), tertiaryContainer = t.tone(30), onTertiaryContainer = t.tone(90),
            error = Color(0xFFF2B8B5), onError = Color(0xFF601410), errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
            background = n.tone(6), onBackground = n.tone(90), surface = n.tone(6), onSurface = n.tone(90),
            surfaceVariant = nv.tone(30), onSurfaceVariant = nv.tone(80), outline = nv.tone(60), outlineVariant = nv.tone(30),
            inverseSurface = n.tone(90), inverseOnSurface = n.tone(20), surfaceTint = p.tone(80),
            surfaceBright = n.tone(24), surfaceDim = n.tone(6),
            surfaceContainerLowest = n.tone(4), surfaceContainerLow = n.tone(10), surfaceContainer = n.tone(12),
            surfaceContainerHigh = n.tone(17), surfaceContainerHighest = n.tone(22),
        ) else lightColorScheme(
            primary = p.tone(40), onPrimary = p.tone(100), primaryContainer = p.tone(90), onPrimaryContainer = p.tone(10),
            inversePrimary = p.tone(80),
            secondary = s.tone(40), onSecondary = s.tone(100), secondaryContainer = s.tone(90), onSecondaryContainer = s.tone(10),
            tertiary = t.tone(40), onTertiary = t.tone(100), tertiaryContainer = t.tone(90), onTertiaryContainer = t.tone(10),
            error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
            background = n.tone(98), onBackground = n.tone(10), surface = n.tone(98), onSurface = n.tone(10),
            surfaceVariant = nv.tone(90), onSurfaceVariant = nv.tone(30), outline = nv.tone(50), outlineVariant = nv.tone(80),
            inverseSurface = n.tone(20), inverseOnSurface = n.tone(95), surfaceTint = p.tone(40),
            surfaceBright = n.tone(98), surfaceDim = n.tone(87),
            surfaceContainerLowest = n.tone(100), surfaceContainerLow = n.tone(96), surfaceContainer = n.tone(94),
            surfaceContainerHigh = n.tone(92), surfaceContainerHighest = n.tone(90),
        )
    }

    /** A colour from a hue (0–360) and vividness (0–1), at a mid tone: what the picker's sliders make. */
    fun fromHue(hue: Float, vividness: Float): Color = lchToColor(55f, 8f + vividness.coerceIn(0f, 1f) * 92f, hue)

    // --- CIE Lab / LCh <-> sRGB (D65) -------------------------------------------------------------------------

    private const val XN = 0.95047f
    private const val YN = 1.0f
    private const val ZN = 1.08883f

    private fun linear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    private fun gamma(c: Float): Float = if (c <= 0.0031308f) 12.92f * c else 1.055f * c.pow(1f / 2.4f) - 0.055f
    private fun f(t: Float): Float = if (t > 0.008856f) cbrt(t) else 7.787f * t + 16f / 116f
    private fun fInv(t: Float): Float = if (t > 0.206893f) t * t * t else (t - 16f / 116f) / 7.787f

    fun colorToLab(c: Color): Triple<Float, Float, Float> {
        val r = linear(c.red); val g = linear(c.green); val b = linear(c.blue)
        val x = (0.4124f * r + 0.3576f * g + 0.1805f * b) / XN
        val y = (0.2126f * r + 0.7152f * g + 0.0722f * b) / YN
        val z = (0.0193f * r + 0.1192f * g + 0.9505f * b) / ZN
        val fx = f(x); val fy = f(y); val fz = f(z)
        return Triple(116f * fy - 16f, 500f * (fx - fy), 200f * (fy - fz))
    }

    /** sRGB channels for an Lab colour, or null when it is outside sRGB. */
    private fun labToRgb(l: Float, a: Float, b: Float): FloatArray? {
        val fy = (l + 16f) / 116f
        val fx = fy + a / 500f
        val fz = fy - b / 200f
        val x = fInv(fx) * XN; val y = fInv(fy) * YN; val z = fInv(fz) * ZN
        val r = 3.2406f * x - 1.5372f * y - 0.4986f * z
        val g = -0.9689f * x + 1.8758f * y + 0.0415f * z
        val bl = 0.0557f * x - 0.2040f * y + 1.0570f * z
        val eps = 0.0005f
        if (r < -eps || r > 1 + eps || g < -eps || g > 1 + eps || bl < -eps || bl > 1 + eps) return null
        return floatArrayOf(gamma(r.coerceIn(0f, 1f)), gamma(g.coerceIn(0f, 1f)), gamma(bl.coerceIn(0f, 1f)))
    }

    /** The colour at [tone] and [hue] with as much of [chroma] as sRGB can show. */
    fun lchToColor(tone: Float, chroma: Float, hue: Float): Color {
        if (tone >= 100f) return Color.White
        if (tone <= 0f) return Color.Black
        val h = Math.toRadians(hue.toDouble())
        val ca = cos(h).toFloat(); val sa = sin(h).toFloat()
        fun at(c: Float) = labToRgb(tone, c * ca, c * sa)
        at(chroma)?.let { return Color(it[0], it[1], it[2]) }
        var lo = 0f; var hi = chroma
        repeat(18) {
            val mid = (lo + hi) / 2f
            if (at(mid) != null) lo = mid else hi = mid
        }
        val rgb = at(lo) ?: floatArrayOf(tone / 100f, tone / 100f, tone / 100f)
        return Color(rgb[0], rgb[1], rgb[2])
    }
}
