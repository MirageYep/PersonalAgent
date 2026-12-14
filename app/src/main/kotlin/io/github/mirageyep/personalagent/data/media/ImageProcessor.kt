package io.github.mirageyep.personalagent.data.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.core.graphics.createBitmap
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** Turns any readable image into a small JPEG without metadata (PLAN §3.3). */
object ImageProcessor {
    /** Larger images gain nothing: providers scale them down to about this size. */
    const val MAX_EDGE = 1_568
    private const val JPEG_QUALITY = 85

    data class Result(val width: Int, val height: Int)

    /**
     * Decodes [source] (applying its EXIF orientation), scales the long edge to at most [MAX_EDGE], puts transparent
     * areas on white and writes a JPEG to [target]. Writing fresh pixels drops all metadata.
     */
    @Throws(IOException::class)
    fun process(source: ImageDecoder.Source, target: File): Result {
        val decoded =
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = fit(info.size.width, info.size.height)
                decoder.setTargetSize(w, h)
            }
        val opaque =
            if (!decoded.hasAlpha()) {
                decoded
            } else {
                createBitmap(decoded.width, decoded.height).also {
                    Canvas(it).run {
                        drawColor(Color.WHITE)
                        drawBitmap(decoded, 0f, 0f, null)
                    }
                    decoded.recycle()
                }
            }
        try {
            target.outputStream().use {
                if (!opaque.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) throw IOException("JPEG encoding")
            }
            return Result(opaque.width, opaque.height)
        } finally {
            opaque.recycle()
        }
    }

    /** [width] × [height] scaled down, never up, so the long edge is at most [MAX_EDGE]. */
    fun fit(width: Int, height: Int): Pair<Int, Int> {
        val long = max(width, height)
        if (long <= MAX_EDGE) return width to height
        val scale = MAX_EDGE.toDouble() / long
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }
}
