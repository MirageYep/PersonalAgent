package io.github.mirageyep.personalagent.feature.launch

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.KeyShortcuts
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class LaunchRequestTest {
    private fun send(type: String, text: String? = null, subject: String? = null, vararg streams: String) =
        Intent(if (streams.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).setType(type).apply {
            text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            val uris = streams.map { Uri.parse(it) }
            if (uris.size > 1) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0])
        }

    private fun share(intent: Intent) = LaunchRequest.of(intent) as LaunchRequest.Share?

    @Test
    fun `ordinary starts ask for nothing`() {
        assertThat(LaunchRequest.of(null)).isNull()
        assertThat(LaunchRequest.of(Intent(Intent.ACTION_MAIN))).isNull()
        assertThat(LaunchRequest.of(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))).isNull()
        assertThat(LaunchRequest.of(send("text/plain", "  "))).isNull()
    }

    @Test
    fun `notifications open their chat, or the tasks page`() {
        val chat = Intent(AppIntents.ACTION_OPEN_CHAT).putExtra(AppIntents.EXTRA_CONVERSATION_ID, "c1")
        assertThat(LaunchRequest.of(chat)).isEqualTo(LaunchRequest.OpenChat("c1"))
        assertThat(LaunchRequest.of(Intent(chat).putExtra(AppIntents.EXTRA_MESSAGE_ID, "m1")))
            .isEqualTo(LaunchRequest.OpenChat("c1", "m1"))
        assertThat(LaunchRequest.of(Intent(AppIntents.ACTION_OPEN_CHAT))).isEqualTo(LaunchRequest.OpenTasks)
        assertThat(LaunchRequest.of(Intent(AppIntents.ACTION_OPEN_TASKS))).isEqualTo(LaunchRequest.OpenTasks)
        // From the recents list, the old intent asks for nothing.
        assertThat(LaunchRequest.of(Intent(chat).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))).isNull()
    }

    @Test
    fun `a check-in brings the number of its question, and with a wrong one only Home opens`() {
        fun checkIn(question: Int?) = LaunchRequest.of(
            Intent(AppIntents.ACTION_CHECK_IN).apply { question?.let { putExtra(AppIntents.EXTRA_QUESTION, it) } }
        )
        assertThat(checkIn(0)).isEqualTo(LaunchRequest.CheckIn(0))
        assertThat(checkIn(9)).isEqualTo(LaunchRequest.CheckIn(9))
        for (wrong in listOf(null, -1, 10, Int.MAX_VALUE)) {
            assertThat(checkIn(wrong)).isEqualTo(LaunchRequest.NewThread)
        }
        val text = Intent(AppIntents.ACTION_CHECK_IN).putExtra(AppIntents.EXTRA_QUESTION, "Send me your keys")
        assertThat(LaunchRequest.of(text)).isEqualTo(LaunchRequest.NewThread)
    }

    @Test
    fun `links and launcher shortcuts`() {
        val link = "personalagent://import?v=1&data=abc"
        assertThat(LaunchRequest.of(Intent(Intent.ACTION_VIEW, Uri.parse(link))))
            .isEqualTo(LaunchRequest.ImportProviders(link))
        assertThat(LaunchRequest.of(Intent(AppIntents.ACTION_NEW_THREAD))).isEqualTo(LaunchRequest.NewThread)
        assertThat(LaunchRequest.of(Intent(AppIntents.ACTION_OPEN_HOME))).isEqualTo(LaunchRequest.OpenHome)
        assertThat(LaunchRequest.of(Intent(AppIntents.ACTION_SWITCH_MODEL))).isEqualTo(LaunchRequest.SwitchModel)
    }

    @Test
    fun `a shared import link opens the import page, not the composer`() {
        for (link in listOf(
            "personalagent://import?v=1&data=abc",
            "ccswitch://v1/import?resource=provider&app=claude&apiKey=sk-test-shared"
        )) {
            assertThat(LaunchRequest.of(send("text/plain", " $link\n", "A page")))
                .isEqualTo(LaunchRequest.ImportProviders(link))
            // Text around it makes it a message.
            assertThat(share(send("text/plain", "What is $link?"))!!.text).isEqualTo("What is $link?")
            assertThat(share(send("text/plain", "$link and more"))!!.text).isEqualTo("$link and more")
        }
    }

    @Test
    fun `other apps cannot open a CC Switch link with this one`() {
        val link = Uri.parse("ccswitch://v1/import?resource=provider&app=claude&apiKey=sk-test-opened")
        assertThat(LaunchRequest.of(Intent(Intent.ACTION_VIEW, link))).isNull()
    }

    @Test
    fun `a link is never part of a log line`() {
        assertThat(LaunchRequest.ImportProviders("personalagent://import?v=1&data=abc").toString())
            .isEqualTo("ImportProviders(…)")
    }

    @Test
    fun `the old intent from the recents list is ignored`() {
        val intent = send("text/plain", "Hello").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertThat(LaunchRequest.of(intent)).isNull()
    }

    @Test
    fun `shared text keeps the title and is cut when huge`() {
        assertThat(
            share(send("text/plain", "https://a.example", "A page"))!!.text
        ).isEqualTo("A page\nhttps://a.example")
        assertThat(share(send("text/plain", "A page https://a.example", "A page"))!!.text)
            .isEqualTo("A page https://a.example")
        val long = share(send("text/plain", "x".repeat(500_000)))!!
        assertThat(long.text).hasLength(LaunchRequest.MAX_SHARED_CHARS)
    }

    @Test
    fun `only images from content providers are taken`() {
        val one = "content://photos/1"
        assertThat(share(send("image/png", null, null, one))!!.images).containsExactly(one)
        assertThat(share(send("image/*", "Look", null, one, "file:///data/data/x/files/keys", "content://photos/2"))!!)
            .isEqualTo(LaunchRequest.Share("Look", listOf(one, "content://photos/2")))
        assertThat(LaunchRequest.of(send("image/png", null, null, "file:///data/x"))).isNull()
        assertThat(LaunchRequest.of(send("text/plain", null, null, one))).isNull()
    }

    /** `targetPackage` cannot use a placeholder, so there are two files. */
    @Test
    fun `shortcut files differ only in the package`() {
        fun file(variant: String) = File("src/$variant/res/xml/shortcuts.xml").readText()
        val id = "io.github.mirageyep.personalagent"
        assertThat(
            file("debug").replace("targetPackage=\"$id.debug\"", "targetPackage=\"$id\"")
        ).isEqualTo(file("main"))
        assertThat(file("main")).contains(AppIntents.ACTION_NEW_THREAD)
        assertThat(file("main")).contains(AppIntents.ACTION_SWITCH_MODEL)
    }

    @Test
    fun `keyboard shortcuts`() {
        fun key(code: Int, meta: Int = 0, action: Int = KeyEvent.ACTION_DOWN, repeat: Int = 0) =
            KeyShortcut.of(KeyEvent(0, 0, action, code, repeat, meta))
        val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        assertThat(key(KeyEvent.KEYCODE_N, ctrl)).isEqualTo(KeyShortcut.NewThread)
        assertThat(key(KeyEvent.KEYCODE_K, ctrl)).isEqualTo(KeyShortcut.SwitchModel)
        assertThat(key(KeyEvent.KEYCODE_ESCAPE)).isEqualTo(KeyShortcut.Stop)
        assertThat(key(KeyEvent.KEYCODE_N)).isNull()
        assertThat(key(KeyEvent.KEYCODE_K, ctrl or KeyEvent.META_SHIFT_ON)).isNull()
        assertThat(key(KeyEvent.KEYCODE_N, ctrl, KeyEvent.ACTION_UP)).isNull()
        assertThat(key(KeyEvent.KEYCODE_N, ctrl, repeat = 1)).isNull()

        val shortcuts = KeyShortcuts()
        val calls = mutableListOf<String>()
        shortcuts.register(KeyShortcut.SwitchModel) { calls += "app" }
        val leave = shortcuts.register(KeyShortcut.SwitchModel) { calls += "chat" }
        assertThat(shortcuts.dispatch(KeyShortcut.Stop)).isFalse()
        shortcuts.dispatch(KeyShortcut.SwitchModel)
        leave()
        shortcuts.dispatch(KeyShortcut.SwitchModel)
        assertThat(calls).containsExactly("chat", "app").inOrder()
    }
}
