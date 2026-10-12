package app.word.feature.today

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream

/** Draws the verse on a soft square card (about 1080x1080) and returns the bitmap. Colors are ARGB ints. */
fun renderVerseBitmap(
    text: String,
    label: String,
    background: Int,
    foreground: Int,
    accent: Int,
    size: Int = 1080,
): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(background)

    val margin = size * 0.10f
    val textWidth = (size - 2 * margin).toInt()
    val top = size * 0.16f
    val bottomReserved = size * 0.26f
    val maxHeight = size - top - bottomReserved

    val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = foreground
        typeface = Typeface.SERIF
    }
    var textSize = size * 0.060f
    val minSize = size * 0.030f
    var layout: StaticLayout
    while (true) {
        body.textSize = textSize
        layout = StaticLayout.Builder.obtain(text, 0, text.length, body, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.25f)
            .build()
        if (layout.height <= maxHeight || textSize <= minSize) break
        textSize -= size * 0.002f
    }
    val y = top + (maxHeight - layout.height).coerceAtLeast(0f) / 2f
    canvas.save()
    canvas.translate(margin, y)
    layout.draw(canvas)
    canvas.restore()

    // Small accent rule, the reference, and the signature.
    val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeWidth = size * 0.004f }
    val ruleY = size - bottomReserved + size * 0.03f
    canvas.drawLine(size / 2f - size * 0.04f, ruleY, size / 2f + size * 0.04f, ruleY, rule)

    val ref = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = foreground
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textSize = size * 0.04f
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(label, size / 2f, ruleY + size * 0.075f, ref)

    val sig = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        textSize = size * 0.028f
        letterSpacing = 0.15f
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText("Word", size / 2f, size - size * 0.05f, sig)
    return bmp
}

/** Renders the verse image and writes it to cacheDir/share/votd.png; returns the file. */
fun writeVerseImage(
    context: Context,
    text: String,
    label: String,
    background: Int,
    foreground: Int,
    accent: Int,
): File {
    val dir = File(context.cacheDir, "share").apply { mkdirs() }
    val file = File(dir, "votd.png")
    val bmp = renderVerseBitmap(text, label, background, foreground, accent)
    try {
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    } finally {
        bmp.recycle()
    }
    return file
}
