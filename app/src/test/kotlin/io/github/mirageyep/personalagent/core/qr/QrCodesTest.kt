package io.github.mirageyep.personalagent.core.qr

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.testing.Shot
import io.github.mirageyep.personalagent.testing.shoot
import kotlin.random.Random
import org.junit.Test

class QrCodesTest {
    private val letters = ('a'..'z') + ('A'..'Z') + ('0'..'9') + '-' + '_'

    /** Looks like an import link of [length] characters. */
    private fun link(length: Int): String {
        val start = "personalagent://import?v=1&data="
        val random = Random(length)
        return start + String(CharArray(length - start.length) { letters[random.nextInt(letters.size)] })
    }

    private fun code(text: String) = checkNotNull(QrCodes.encode(text))

    private fun read(shot: Shot) = QrCodes.read(shot.luma, shot.width, shot.height)

    private fun readAll(shot: Shot) = QrCodes.readAll(shot.argb(), shot.width, shot.height)

    @Test
    fun `the largest code is version 30`() {
        assertThat(code(link(1_732)).size).isEqualTo(137)
        assertThat(QrCodes.fits(link(1_732))).isTrue()
        assertThat(QrCodes.encode(link(1_733))).isNull()
        assertThat(QrCodes.fits(link(1_733))).isFalse()
        assertThat(QrCodes.encode("")).isNull()
        assertThat(QrCodes.encode("纸杯蛋糕")).isNull()
    }

    /**
     * From three pixels per module on. One of four frames is enough: a camera delivers several a second, and none lies
     * on the pixels like the one before.
     */
    @Test
    fun `a camera reads codes of every size, turned and tilted`() {
        for (length in listOf(585, 1_004, 1_732)) {
            val text = link(length)
            val code = code(text)
            for (scale in listOf(3.0, 4.5, 8.0)) {
                for (degrees in listOf(0.0, 90.0, 180.0, 270.0, 7.0)) {
                    val seen = listOf(0.0, 0.2, 0.4, 0.6).any { read(shoot(code, scale, degrees, it)) == text }
                    assertWithMessage("$length characters, $scale pixels, $degrees degrees").that(seen).isTrue()
                }
            }
        }
    }

    @Test
    fun `out of focus, light on dark, and with bytes behind each row`() {
        val text = link(1_004)
        val shot = shoot(code(text), 6.0, degrees = 3.0)
        assertThat(read(shot)).isEqualTo(text)
        assertThat(read(shot.blurred(2))).isEqualTo(text)
        assertThat(read(shot.inverted())).isEqualTo(text)
        val stride = shot.width + 37
        assertThat(QrCodes.read(shot.padded(stride), shot.width, shot.height, stride)).isEqualTo(text)
        // Cameras may leave the padding out after the last row.
        val cut = shot.padded(stride).copyOf(stride * (shot.height - 1) + shot.width)
        assertThat(QrCodes.read(cut, shot.width, shot.height, stride)).isEqualTo(text)
    }

    @Test
    fun `whatever else a code says is read too`() {
        for (text in listOf("https://example.com", "WIFI:T:WPA;S:Home;P:sk-test;;", "0123456789")) {
            assertThat(read(shoot(code(text), 6.0))).isEqualTo(text)
        }
    }

    @Test
    fun `a picture gives all its codes, each once`() {
        val one = shoot(code(link(300)), 5.0)
        val two = shoot(code("https://example.com"), 9.0)
        assertThat(readAll(one)).containsExactly(link(300))
        assertThat(readAll(one.inverted())).containsExactly(link(300))
        assertThat(readAll(one.beside(two))).containsExactly(link(300), "https://example.com")
        assertThat(readAll(one.beside(one))).containsExactly(link(300))
    }

    @Test
    fun `pictures without a code, or with a broken one, give nothing`() {
        val white = Shot(200, 100, ByteArray(20_000) { -1 })
        assertThat(read(white)).isNull()
        assertThat(readAll(white)).isEmpty()
        repeat(20) { seed ->
            val noise = Shot(160, 120, Random(seed).nextBytes(160 * 120))
            assertThat(read(noise)).isNull()
            assertThat(readAll(noise)).isEmpty()
            // A code with a third of its rows replaced by noise.
            val broken = shoot(code(link(300)), 4.0)
            Random(seed).nextBytes(broken.luma, broken.luma.size / 3, broken.luma.size * 2 / 3)
            assertThat(read(broken)).isNull()
            assertThat(readAll(broken)).isEmpty()
        }
        assertThat(read(Shot(1, 1, byteArrayOf(0)))).isNull()
        assertThat(readAll(Shot(1, 1, byteArrayOf(0)))).isEmpty()
    }
}
