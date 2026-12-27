package io.github.mirageyep.personalagent.core.qr

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.save
import io.github.mirageyep.personalagent.testing.shoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class QrPicturesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val pictures = QrPictures(app, Dispatchers.Unconfined)
    private val link = "personalagent://import?v=1&data=" + "aBcD-123_".repeat(60)
    private val code = checkNotNull(QrCodes.encode(link))

    private fun Bitmap.save(
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        orientation: Int? = null
    ): String {
        val file = tmp.newFile()
        file.outputStream().use { compress(format, 80, it) }
        if (orientation != null) {
            ExifInterface(file.path).run {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
        }
        return Uri.fromFile(file).toString()
    }

    /** The code with modules of [scale] pixels at a place in a picture of [width] × [height]. */
    private fun page(width: Int, height: Int, scale: Float, ground: Int = Color.WHITE): Bitmap {
        val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(ground) }
        val canvas = Canvas(page)
        canvas.translate(width * 0.3f, height * 0.2f)
        canvas.scale(scale, scale)
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (code.isDark(x, y)) canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, Paint())
            }
        }
        return page
    }

    @Test
    fun `a screenshot and a large photo are read`() = runTest {
        assertThat(pictures.read(page(1_080, 2_400, 5f).save())).containsExactly(link)
        // As a phone stores it: the pixels lie on their side, and a note says how to turn them.
        val photo = page(4_000, 3_000, 14f).save(Bitmap.CompressFormat.JPEG, ExifInterface.ORIENTATION_ROTATE_90)
        assertThat(pictures.read(photo)).containsExactly(link)
    }

    @Test
    fun `a transparent ground counts as white`() = runTest {
        assertThat(pictures.read(page(900, 900, 4f, Color.TRANSPARENT).save())).containsExactly(link)
    }

    @Test
    fun `every code in a picture is reported`() = runTest {
        val other = checkNotNull(QrCodes.encode("https://a.example"))
        val both = shoot(code, 5.0).beside(shoot(other, 5.0)).save(tmp.newFile())
        assertThat(pictures.read(both)).containsExactly(link, "https://a.example")
    }

    @Test
    fun `no code is not the same as no picture`() = runTest {
        val plain = Bitmap.createBitmap(3_000, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        assertThat(pictures.read(plain.save())).isEmpty()

        val whole = tmp.newFile().apply {
            outputStream().use { page(900, 900, 4f).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val broken = tmp.newFile().apply { writeBytes(whole.readBytes().copyOf(60)) }
        assertThat(pictures.read(Uri.fromFile(broken).toString())).isNull()
        assertThat(pictures.read(Uri.fromFile(tmp.newFile().apply { writeText("no picture") }).toString())).isNull()
        assertThat(pictures.read("content://nobody/1")).isNull()
    }
}
