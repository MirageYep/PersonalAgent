package io.github.mirageyep.personalagent.core.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import java.io.IOException
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reads the QR codes in a picture that the user picked (PLAN §9.4.24). Nothing of the picture is kept. */
class QrPictures
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) {
    /** What the codes in the picture at [uri] say, each once; null when it cannot be read. */
    suspend fun read(uri: String): List<String>? = withContext(dispatcher) {
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri.toUri())
            var seen = Int.MAX_VALUE
            for (edge in EDGES) {
                if (seen <= edge) continue // the last try was not scaled down, so this would be the same picture
                ensureActive()
                val picture = decode(source, edge)
                seen = max(picture.width, picture.height)
                val codes = QrCodes.readAll(picture.pixels(), picture.width, picture.height)
                picture.recycle()
                if (codes.isNotEmpty()) return@withContext codes
            }
            emptyList()
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null // the picker's permission is gone
        }
    }

    /** The picture with its longest edge at most [edge] pixels, transparent areas on white. */
    private fun decode(source: ImageDecoder.Source, edge: Int): Bitmap {
        val decoded =
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // its pixels are read
                val (width, height) = info.size.width to info.size.height
                val scale = edge.toDouble() / max(width, height)
                if (scale < 1) {
                    decoder.setTargetSize(
                        (width * scale).roundToInt().coerceAtLeast(1),
                        (height * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        if (!decoded.hasAlpha()) return decoded
        return createBitmap(decoded.width, decoded.height).also {
            Canvas(it).run {
                drawColor(Color.WHITE)
                drawBitmap(decoded, 0f, 0f, null)
            }
            decoded.recycle()
        }
    }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private companion object {
        /** A large code in a sharp picture is sometimes found only when the picture is smaller. */
        val EDGES = listOf(2_048, 1_600, 1_024)
    }
}
