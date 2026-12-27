package io.github.mirageyep.personalagent.core.designsystem.component

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.qr.QrCode
import io.github.mirageyep.personalagent.core.qr.QrCodes

/**
 * [code] for another phone's camera: always black on white, also in the dark theme, because many scanners cannot read
 * light codes on a dark ground. The white margin is part of it. Without smoothing, every edge lies between two pixels.
 * As wide as a phone allows: larger modules are easier to scan.
 */
@Composable
fun QrCodeImage(code: QrCode, contentDescription: String, modifier: Modifier = Modifier) {
    val painter = remember(code) { BitmapPainter(code.toBitmap().asImageBitmap(), filterQuality = FilterQuality.None) }
    Image(
        painter,
        contentDescription = contentDescription,
        contentScale = ContentScale.FillBounds,
        modifier = modifier.widthIn(max = 400.dp).fillMaxWidth().aspectRatio(1f)
    )
}

/** One pixel per module. */
private fun QrCode.toBitmap(): Bitmap {
    val side = size + 2 * QrCodes.MARGIN
    val range = QrCodes.MARGIN until QrCodes.MARGIN + size
    val pixels =
        IntArray(side * side) {
            val x = it % side
            val y = it / side
            val dark = x in range && y in range && isDark(x - QrCodes.MARGIN, y - QrCodes.MARGIN)
            if (dark) Color.BLACK else Color.WHITE
        }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
}
