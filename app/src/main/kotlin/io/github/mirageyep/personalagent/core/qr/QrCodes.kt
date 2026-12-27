package io.github.mirageyep.personalagent.core.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** A QR code as a square of [size] × [size] modules, without the white margin around it. */
class QrCode(val size: Int, private val dark: BooleanArray) {
    fun isDark(x: Int, y: Int): Boolean = dark[y * size + x]
}

/** Writes and reads QR codes (PLAN §9.4.24). The only place that uses ZXing. */
object QrCodes {
    /** What a version 30 code holds at the lowest error correction: more modules are too small on a phone's screen. */
    const val MAX_CHARS = 1_732

    /** White modules that belong around a code. */
    const val MARGIN = 4

    private val WRITE = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 0)
    private val READ =
        mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.ALSO_INVERTED to true
        )

    /** Whether [encode] can write [text]: not too long, and ASCII as every link is (ZXing would write "?" for the rest). */
    fun fits(text: String): Boolean = text.length in 1..MAX_CHARS && text.all { it.code < 128 }

    /** The smallest code for [text]; null when it does not fit. */
    fun encode(text: String): QrCode? {
        if (!fits(text)) return null
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, WRITE)
        val size = matrix.width
        return QrCode(size, BooleanArray(size * size) { matrix.get(it % size, it / size) })
    }

    /**
     * The code in one camera picture: [height] rows of [rowStride] brightness bytes, [width] of them in use.
     *
     * ZXing misses some large codes, and in a picture that stays the same it misses them every time. So a camera counts
     * its pictures in [turn], and each is read in another way: as it is, smoothed, and at three quarters of its size.
     */
    fun read(luma: ByteArray, width: Int, height: Int, rowStride: Int = width, turn: Int = 0): String? {
        val source =
            when (turn % 3) {
                0 -> PlanarYUVLuminanceSource(luma, rowStride, height, 0, 0, width, height, false)
                1 -> averaged(luma, rowStride, Pairs(width - 1, { it }, { 2 }), Pairs(height - 1, { it }, { 2 }))
                else -> averaged(luma, rowStride, threeOfFour(width), threeOfFour(height))
            }
        return single(HybridBinarizer(source))
    }

    /** What the codes in an ARGB picture say, each once. */
    fun readAll(pixels: IntArray, width: Int, height: Int): List<String> {
        val source = RGBLuminanceSource(width, height, pixels)
        val found = binarizers(source).flatMapTo(LinkedHashSet()) { several(it) }
        // The reader for several codes does not try the inverted picture.
        if (found.isEmpty()) binarizers(source).firstNotNullOfOrNull { single(it) }?.let(found::add)
        return found.toList()
    }

    /** Along one side of a picture, a new pixel is made of two old ones: [first] and the next, [share] quarters of the first. */
    private class Pairs(size: Int, first: (Int) -> Int, share: (Int) -> Int) {
        val first = IntArray(size, first)
        val share = IntArray(size, share)
    }

    /** Four old pixels become three, and each covers what lies under it: one old pixel and a third, or twice two thirds. */
    private fun threeOfFour(size: Int) = Pairs(size / 4 * 3, { it + it / 3 }, { 3 - it % 3 })

    private fun averaged(luma: ByteArray, rowStride: Int, across: Pairs, down: Pairs): LuminanceSource {
        val width = across.first.size
        val height = down.first.size
        val pixels = ByteArray(width * height)
        for (y in 0 until height) {
            val row = down.first[y] * rowStride
            val upper = down.share[y]
            for (x in 0 until width) {
                val i = row + across.first[x]
                val left = across.share[x]
                val top = left * luma.at(i) + (4 - left) * luma.at(i + 1)
                val bottom = left * luma.at(i + rowStride) + (4 - left) * luma.at(i + rowStride + 1)
                pixels[y * width + x] = ((upper * top + (4 - upper) * bottom + 8) shr 4).toByte()
            }
        }
        return PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)
    }

    private fun ByteArray.at(i: Int) = this[i].toInt() and 0xFF

    private fun binarizers(source: LuminanceSource): Sequence<Binarizer> =
        sequenceOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))

    private fun single(binarizer: Binarizer): String? =
        attempt { MultiFormatReader().decode(BinaryBitmap(binarizer), READ).text }

    private fun several(binarizer: Binarizer): List<String> =
        attempt { QRCodeMultiReader().decodeMultiple(BinaryBitmap(binarizer), READ).map { it.text } }.orEmpty()

    /** Null when there is no code. Damaged ones can also make ZXing stumble over its own arithmetic. */
    private fun <T> attempt(read: () -> T): T? = try {
        read()
    } catch (e: ReaderException) {
        null
    } catch (e: IndexOutOfBoundsException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
