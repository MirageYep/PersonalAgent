package io.github.mirageyep.personalagent.testing

import android.graphics.Bitmap
import android.net.Uri
import io.github.mirageyep.personalagent.core.qr.QrCode
import io.github.mirageyep.personalagent.core.qr.QrCodes
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** A grey picture: one brightness byte per pixel, as in the first plane of a camera frame. */
class Shot(val width: Int, val height: Int, val luma: ByteArray) {
    private fun at(x: Int, y: Int) = luma[y * width + x].toInt() and 0xFF

    fun argb() = IntArray(luma.size) { (luma[it].toInt() and 0xFF) * 0x010101 or (0xFF shl 24) }

    fun inverted() = Shot(width, height, ByteArray(luma.size) { (255 - (luma[it].toInt() and 0xFF)).toByte() })

    /** Out of focus: every pixel is the average of the square [radius] pixels around it. */
    fun blurred(radius: Int) = Shot(
        width,
        height,
        ByteArray(luma.size) {
            var sum = 0
            var n = 0
            for (y in (it / width - radius).coerceAtLeast(0)..(it / width + radius).coerceAtMost(height - 1)) {
                for (x in (it % width - radius).coerceAtLeast(0)..(it % width + radius).coerceAtMost(width - 1)) {
                    sum += at(x, y)
                    n++
                }
            }
            (sum / n).toByte()
        }
    )

    /** Side by side on white. */
    fun beside(other: Shot): Shot {
        val w = width + other.width
        val h = maxOf(height, other.height)
        return Shot(
            w,
            h,
            ByteArray(w * h) {
                val x = it % w
                val y = it / w
                when {
                    x < width -> if (y < height) at(x, y) else 255
                    else -> if (y < other.height) other.at(x - width, y) else 255
                }.toByte()
            }
        )
    }

    /** The same rows, each followed by bytes that do not belong to the picture. */
    fun padded(rowStride: Int) = ByteArray(rowStride * height) {
        if (it % rowStride < width) luma[it / rowStride * width + it % rowStride] else 0x55
    }
}

/**
 * What a camera sees of [code] with [scale] pixels per module, turned by [degrees] and moved by [shift] pixels. Like a
 * sensor, each pixel averages what falls on it, so edges are grey.
 */
fun shoot(
    code: QrCode,
    scale: Double,
    degrees: Double = 0.0,
    shift: Double = 0.0,
    dark: Int = 40,
    light: Int = 215
): Shot {
    val modules = code.size + 2 * QrCodes.MARGIN
    val cos = cos(Math.toRadians(degrees))
    val sin = sin(Math.toRadians(degrees))
    val side = ceil(modules * scale * (abs(cos) + abs(sin))).toInt() + 1
    val samples = 4
    return Shot(
        side,
        side,
        ByteArray(side * side) { i ->
            var hits = 0
            for (s in 0 until samples * samples) {
                val px = i % side + (s % samples + 0.5) / samples - side / 2.0 + shift
                val py = i / side + (s / samples + 0.5) / samples - side / 2.0 + shift
                val x = floor((px * cos + py * sin) / scale + code.size / 2.0).toInt()
                val y = floor((py * cos - px * sin) / scale + code.size / 2.0).toInt()
                if (x in 0 until code.size && y in 0 until code.size && code.isDark(x, y)) hits++
            }
            (light - (light - dark) * hits / (samples * samples)).toByte()
        }
    )
}

/** Writes the picture to [file] and returns its address, like a picture that the user picked. Needs Robolectric. */
fun Shot.save(file: File): String {
    val bitmap = Bitmap.createBitmap(argb(), width, height, Bitmap.Config.ARGB_8888)
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return Uri.fromFile(file).toString()
}
