package app.word.feature.circles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR modules for [text] (true = dark), or null if it cannot be encoded. Pure and offline (zxing's encoder only). */
internal fun qrMatrix(text: String): Array<BooleanArray>? = runCatching {
    val m = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0),
    )
    Array(m.height) { y -> BooleanArray(m.width) { x -> m[x, y] } }
}.getOrNull()

/** A QR code drawn black on white (with a quiet zone) so any scanner reads it in light or dark mode. */
@Composable
internal fun QrCode(text: String, size: Dp = 220.dp, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) } ?: return
    Canvas(modifier.size(size).background(Color.White).padding(12.dp).fillMaxSize()) {
        val n = matrix.size
        val cell = this.size.minDimension / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix[y][x]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
