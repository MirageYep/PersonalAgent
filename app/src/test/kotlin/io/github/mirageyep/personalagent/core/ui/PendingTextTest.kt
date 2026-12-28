package io.github.mirageyep.personalagent.core.ui

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PendingTextTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun PendingText.result(uri: Uri): Boolean {
        var result: Boolean? = null
        save(app, uri) { result = it }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (result == null && System.nanoTime() < end) {
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
        return checkNotNull(result)
    }

    @Test
    fun `a text is written once, and a file without its text is not called saved`() {
        val file = File(folder.root, "chat.md")
        val pending = PendingText().apply { text = "# Chat" }
        assertThat(pending.result(file.toUri())).isTrue()
        assertThat(file.readText()).isEqualTo("# Chat")
        assertThat(pending.text).isNull()

        // Android ended the process while the user chose the place.
        val empty = folder.newFile("other.md")
        assertThat(PendingText().result(empty.toUri())).isFalse()
        assertThat(empty.readText()).isEmpty()
    }
}
