package app.word

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import app.word.core.designsystem.WordTheme
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The one launch animation: vines growing from a seed. Black screen, a seed glows low on the screen, and the art grows
 * outward from it along its own strokes (a geodesic-distance "growth map", see tools/icon/growth_map.py), leaves filling in
 * as the front reaches them and the bud at the top opening last, while the camera eases up so the finished icon is centred.
 * A brief soft glow, then it fades into the app. About 2.2 s: 1.9 s of growth plus a 0.3 s fade.
 *
 * Tap to skip (a quick fade). With reduced motion, or an animator duration scale of 0, the finished icon shows for 300 ms.
 * API 33+ draws the map with an AGSL shader; older devices clip the static icon with a circle expanding from the seed.
 * The maths is mirrored in tools/icon/splash_preview.py and web/src/launch/growth.ts; keep the three in step.
 */
@Composable
fun WordIntro(onDone: () -> Unit) {
    val context = LocalContext.current
    val still = WordTheme.fluid.reduceMotion ||
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val progress = remember { Animatable(if (still) 1f else 0f) }
    val exit = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val sequence = remember { mutableStateOf<Job?>(null) }
    val skipping = remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        sequence.value = launch {
            if (still) {
                delay(STILL_MS)
            } else {
                progress.animateTo(1f, tween(GROW_MS, easing = LinearEasing))
                exit.animateTo(1f, tween(FADE_MS, easing = LinearEasing))
            }
            onDone()
        }
    }

    val map = ImageBitmap.imageResource(R.drawable.word_growth)
    // AGSL is only compiled at runtime; if this device rejects it, use the circle wipe instead of crashing.
    val shaderOk = remember { Build.VERSION.SDK_INT >= 33 && agslWorks() }
    val icon = painterResource(R.drawable.ic_launcher_foreground)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.value }
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (!skipping.value) {
                    skipping.value = true
                    sequence.value?.cancel()
                    scope.launch {
                        exit.animateTo(1f, tween(SKIP_MS, easing = LinearEasing))
                        onDone()
                    }
                }
            }
            .then(
                if (shaderOk) Modifier.shaderLayer(map, progress) else Modifier.circleLayer(icon, progress),
            ),
    )
}

// ---- Shared maths (see tools/icon/splash_preview.py) ------------------------------------------------------------

private const val GROW_MS = 1900
private const val FADE_MS = 300
private const val SKIP_MS = 180
private const val STILL_MS = 300L

private const val MAP_W = 560f
private const val MAP_H = 386f
private const val ART_MAP_W = 512f
private const val SEED_X = 280.5f
private const val SEED_Y = 359.5f
private const val ART_FRAC = 0.83f
private const val FRONT_W = 0.07f

private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

private fun smooth(lo: Float, hi: Float, v: Float): Float {
    val t = clamp01((v - lo) / (hi - lo))
    return t * t * (3f - 2f * t)
}

private fun grow(p: Float): Float {
    val u = clamp01((p - 0.05f) / 0.77f)
    return 0.5f * u + 0.5f * u * u * (3f - 2f * u)
}

/** Where the map sits on a canvas of [w] x [h] at progress [p]: scale (px per map px) and the map origin. */
private class Layout(val scale: Float, val originX: Float, val originY: Float)

private fun layout(w: Float, h: Float, p: Float): Layout {
    val s = w * ART_FRAC / ART_MAP_W
    val dy = 0.8f * h - (h / 2f + (SEED_Y - MAP_H / 2f) * s)
    val cam = dy * (1f - smooth(0f, 1f, (p - 0.05f) / 0.8f))
    return Layout(s, w / 2f - MAP_W * s / 2f, h / 2f - MAP_H * s / 2f + cam)
}

// ---- API 33+: AGSL ------------------------------------------------------------------------------------------------

@Suppress("NewApi")
private fun Modifier.shaderLayer(map: ImageBitmap, progress: Animatable<Float, *>): Modifier =
    drawWithCache {
        val shader = RuntimeShader(GROWTH_AGSL)
        shader.setInputShader("map", BitmapShader(map.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        val brush = ShaderBrush(shader)
        onDrawBehind {
            val p = progress.value
            val l = layout(size.width, size.height, p)
            val pop = smooth(0f, 0.06f, p)
            shader.setFloatUniform("origin", l.originX, l.originY)
            shader.setFloatUniform("scale", l.scale)
            shader.setFloatUniform("fp", grow(p) * (1f + FRONT_W) + 0.5f * FRONT_W * pop)
            shader.setFloatUniform("amt", 0.35f + 0.9f * sin(PI.toFloat() * clamp01((p - 0.74f) / 0.26f)))
            shader.setFloatUniform("seedK", pop * (1f - 0.5f * smooth(0.08f, 0.4f, p)))
            shader.setFloatUniform("seed", SEED_X, SEED_Y)
            drawRect(brush)
        }
    }

@Suppress("NewApi")
private fun agslWorks(): Boolean = runCatching {
    RuntimeShader(GROWTH_AGSL).apply {
        val bmp = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        setInputShader("map", BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        setFloatUniform("origin", 0f, 0f)
        setFloatUniform("scale", 1f)
        setFloatUniform("fp", 0f)
        setFloatUniform("amt", 0f)
        setFloatUniform("seedK", 0f)
        setFloatUniform("seed", 0f, 0f)
    }
}.onFailure { android.util.Log.w("WordIntro", "AGSL splash unavailable, using circle wipe", it) }.isSuccess

private const val GROWTH_AGSL = """
uniform shader map;
uniform float2 origin;
uniform float scale;
uniform float fp;
uniform float amt;
uniform float seedK;
uniform float2 seed;

const float W = 0.07;
const float3 PURPLE = float3(0.6824, 0.4510, 0.9059);
const float3 FRONT = float3(0.8902, 0.7843, 1.0);
const float3 GLOWC = float3(0.7255, 0.5412, 0.9412);

float visAt(float2 p) {
    half4 t = map.eval(p);
    float a = clamp((fp - t.r) / W, 0.0, 1.0);
    return t.g * smoothstep(0.0, 0.35, a);
}

half4 main(float2 frag) {
    float2 p = (frag - origin) / scale;
    half4 t = map.eval(p);
    float a = clamp((fp - t.r) / W, 0.0, 1.0);
    float v = t.g * smoothstep(0.0, 0.35, a);
    float glow = 0.0;
    for (int k = 0; k < 8; k++) {
        float an = float(k) * 0.7853982;
        float2 d = float2(cos(an), sin(an));
        glow += 0.6 * visAt(p + d * 4.0) / 8.0 + 0.4 * visAt(p + d * 10.0) / 8.0;
    }
    float2 sd = (p - seed) / 10.0;
    float sg = exp(-dot(sd, sd)) * seedK;
    float g = clamp(glow * amt * 0.9 + sg * 0.8, 0.0, 1.0);
    float3 col = mix(PURPLE, FRONT, pow(1.0 - a, 1.5));
    float3 rgb = col * v + GLOWC * g * (1.0 - v);
    float alpha = v + g * (1.0 - v);
    return half4(half3(rgb), half(alpha));
}
"""

// ---- API < 33: circle wipe over the static icon ------------------------------------------------------------------

private fun Modifier.circleLayer(painter: Painter, progress: Animatable<Float, *>): Modifier =
    drawWithCache {
        onDrawBehind {
            val p = progress.value
            val l = layout(size.width, size.height, p)
            val seed = Offset(l.originX + SEED_X * l.scale, l.originY + SEED_Y * l.scale)
            val centre = Offset(l.originX + MAP_W * l.scale / 2f, l.originY + MAP_H * l.scale / 2f)
            val far = max(hypot(seed.x - l.originX, seed.y - l.originY), hypot(l.originX + MAP_W * l.scale - seed.x, seed.y - l.originY))
            val radius = grow(p) * far * 1.05f
            val pop = smooth(0f, 0.06f, p)
            val amt = 0.35f + 0.9f * sin(PI.toFloat() * clamp01((p - 0.74f) / 0.26f))
            val seedK = pop * (1f - 0.5f * smooth(0.08f, 0.4f, p))
            val glowR = 10f * l.scale * 2f
            drawCircle(
                Brush.radialGradient(listOf(GLOW_COLOR.copy(alpha = 0.8f * seedK), Color.Transparent), seed, glowR),
                glowR, seed,
            )
            val box = ART_MAP_W * l.scale * 1.8f // the icon's art spans 60 of its 108 units
            val clip = Path().apply { addOval(Rect(seed, radius)) }
            clipPath(clip) {
                translate(centre.x - box / 2f, centre.y - box / 2f) {
                    with(painter) { draw(Size(box, box)) }
                }
            }
            val halo = Brush.radialGradient(
                listOf(GLOW_COLOR.copy(alpha = 0.22f * amt * pop), Color.Transparent), centre, ART_MAP_W * l.scale * 0.6f,
            )
            drawCircle(halo, ART_MAP_W * l.scale * 0.6f, centre)
        }
    }

private val GLOW_COLOR = Color(0xFFB98AF0)
