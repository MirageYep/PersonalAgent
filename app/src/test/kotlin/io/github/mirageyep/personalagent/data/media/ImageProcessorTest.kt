package io.github.mirageyep.personalagent.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Base64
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
class ImageProcessorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var next = 0
    private val store = FileAttachmentStore(app, { "img${next++}" }, Dispatchers.Unconfined)

    private fun picture(w: Int, h: Int, format: Bitmap.CompressFormat, color: Int = Color.RED): File {
        val file = tmp.newFile()
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(format, 90, it) }
        return file
    }

    @Test
    fun `sizes are scaled down to the limit and never up`() {
        assertThat(ImageProcessor.fit(4_000, 3_000)).isEqualTo(1_568 to 1_176)
        assertThat(ImageProcessor.fit(3_000, 4_000)).isEqualTo(1_176 to 1_568)
        assertThat(ImageProcessor.fit(100, 50)).isEqualTo(100 to 50)
        assertThat(ImageProcessor.fit(20_000, 3)).isEqualTo(1_568 to 1)
    }

    @Test
    fun `an imported photo is a smaller JPEG without metadata`() = runTest {
        val photo = picture(2_000, 1_000, Bitmap.CompressFormat.JPEG)
        ExifInterface(photo.path).run {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "52/1,30/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_MODEL, "SecretCam")
            saveAttributes()
        }
        assertThat(photo.readBytes().decodeToString()).contains("SecretCam")

        val image = store.import(Uri.fromFile(photo).toString())!!
        assertThat(image.width to image.height).isEqualTo(1_568 to 784)
        assertThat(image.mimeType).isEqualTo("image/jpeg")
        val saved = File(store.absolutePath(image.path))
        assertThat(saved.readBytes().decodeToString()).doesNotContain("SecretCam")
        assertThat(ExifInterface(saved.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE)).isNull()
        val bytes = Base64.getDecoder().decode(store.readBase64(image.path))
        assertThat(BitmapFactory.decodeByteArray(bytes, 0, bytes.size).width).isEqualTo(1_568)
    }

    @Test
    fun `transparent areas become white`() = runTest {
        val png = picture(10, 10, Bitmap.CompressFormat.PNG, Color.TRANSPARENT)
        val image = store.import(Uri.fromFile(png).toString())!!
        val pixel = BitmapFactory.decodeFile(store.absolutePath(image.path)).getPixel(5, 5)
        assertThat(Color.red(pixel)).isAtLeast(250)
    }

    @Test
    fun `unreadable files leave nothing behind`() = runTest {
        val text = tmp.newFile().apply { writeText("not an image") }
        assertThat(store.import(Uri.fromFile(text).toString())).isNull()
        assertThat(store.import("content://nobody/1")).isNull()
        assertThat(File(app.filesDir, "attachments").listFiles().orEmpty().toList()).isEmpty()
        assertThat(store.readBase64("gone.jpg")).isNull()
    }

    @Test
    fun `only old unused files are swept, and paths cannot leave the folder`() = runTest {
        val file = Uri.fromFile(picture(4, 4, Bitmap.CompressFormat.PNG)).toString()
        val (used, unused, fresh) = List(3) { store.import(file)!!.path }
        listOf(used, unused).forEach { File(store.absolutePath(it)).setLastModified(1_000) }
        assertThat(store.deleteUnused(setOf(used), olderThan = 2_000)).isEqualTo(1)
        assertThat(store.readBase64(unused)).isNull()
        assertThat(store.readBase64(used)).isNotNull()
        assertThat(store.readBase64(fresh)).isNotNull()
        assertThat(store.absolutePath("../../databases/x.db")).endsWith("/attachments/x.db")
    }
}
