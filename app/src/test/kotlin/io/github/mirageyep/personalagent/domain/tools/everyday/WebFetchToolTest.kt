package io.github.mirageyep.personalagent.domain.tools.everyday

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.UrlRisk
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.domain.tools.web.FetchFailure
import io.github.mirageyep.personalagent.domain.tools.web.FetchedPage
import io.github.mirageyep.personalagent.domain.tools.web.WebFetchException
import io.github.mirageyep.personalagent.domain.tools.web.WebPageCache
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.FakeMemoryScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.FakeWebPageFetcher
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemNotes
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemReminders
import kotlinx.coroutines.test.runTest
import org.junit.Test

class WebFetchToolTest {
    private val clock = Clock { 1_000 }
    private val ids = IdGenerator { "x" }
    private val web = FakeWebPageFetcher()
    private val tools =
        EverydayToolExecutor(
            MemNotes(),
            MemoryManager(MemMemories(), MemConversations(), FakeMemoryScheduler(), clock, ids),
            RemindersManager(
                MemReminders(),
                FakeAlarmScheduler(),
                FakeNotifier(),
                MemConversations(),
                MemProfile(),
                clock,
                ids
            ),
            web,
            WebPageCache(clock),
            clock,
            ids
        )
    private val known = setOf("https://example.com/a")
    private val context = ToolContext("c1", Workspace("~/cupcake"), 60, knownUrls = known)

    private suspend fun prepare(args: String, ctx: ToolContext = context) =
        tools.prepare(ToolCallRequest("1", EverydayTools.WEB_FETCH, args), ctx)

    private suspend fun run(args: String, ctx: ToolContext = context): ToolOutcome =
        (prepare(args, ctx) as Prepared.Ready).job.execute()

    private suspend fun error(args: String, ctx: ToolContext = context) =
        (prepare(args, ctx) as Prepared.Invalid).outcome.content

    @Test
    fun `a page from the chat is read, as text in a web_page block`() = runTest {
        web.html("https://example.com/a", "<title>Ex</title><p>Hello <b>web</b></p><script>x()</script>")
        val ready = prepare("""{"url":"https://example.com/a"}""") as Prepared.Ready
        assertThat(ready.kind).isEqualTo(ToolKind.READ)
        assertThat(ready.askReason).isNull()
        assertThat(
            ready.preview
        ).isEqualTo(ToolPreview.Web("https://example.com/a", cached = false, risks = emptySet()))
        val outcome = ready.job.execute()
        assertThat(outcome.content)
            .isEqualTo(
                "URL: https://example.com/a\nTitle: Ex\nCharacters 0–9 of 9 (text/html)\n<web_page>\nHello web\n</web_page>"
            )
        assertThat(outcome.details.url to outcome.details.chars).isEqualTo("https://example.com/a" to 9)
        assertThat(web.fetched.single()).isEqualTo("https://example.com/a" to false)
    }

    @Test
    fun `an address the chat never mentioned asks, and risky ones are labelled`() = runTest {
        val ready = prepare("""{"url":"http://other.example/search?q=my+secret"}""") as Prepared.Ready
        assertThat(ready.askReason).isEqualTo(AskReason.NEW_ADDRESS)
        assertThat((ready.preview as ToolPreview.Web).risks)
            .containsExactly(UrlRisk.NOT_ENCRYPTED, UrlRisk.SENDS_DATA, UrlRisk.NEW_ADDRESS)
        val local = context.copy(webLocalAddresses = true, knownUrls = setOf("http://192.168.1.2:8080/"))
        val lan = prepare("""{"url":"http://192.168.1.2:8080/"}""", local) as Prepared.Ready
        assertThat((lan.preview as ToolPreview.Web).risks).containsExactly(UrlRisk.NOT_ENCRYPTED, UrlRisk.LOCAL_ADDRESS)
        assertThat(lan.askReason).isNull()
    }

    @Test
    fun `refused addresses never reach the network`() = runTest {
        assertThat(
            error("""{"url":"ftp://example.com/x"}""")
        ).isEqualTo("Error: web_fetch only opens http:// and https:// addresses.")
        assertThat(error("""{"url":"https://me:pw@example.com/"}"""))
            .isEqualTo("Error: the address contains a user name or password; web_fetch does not send those.")
        assertThat(error("""{"url":"http://localhost:8080/"}"""))
            .isEqualTo(
                "Error: http://localhost:8080/ is a local address (this phone or its network). Cupcake opens only " +
                    "public addresses unless the user allows local ones in Tool settings."
            )
        assertThat(
            error("""{"url":"http://2130706433/"}""")
        ).isEqualTo("Error: http://2130706433/ is not a valid address.")
        assertThat(
            error("""{"url":"https://example.com/a","offset":-1}""")
        ).isEqualTo("Error: offset must be 0 or more.")
        assertThat(web.fetched).isEmpty()
    }

    @Test
    fun `long pages are read on from the cache`() = runTest {
        val body = (1..3_000).joinToString("") { "<p>Paragraph $it of the long page.</p>" }
        web.html("https://example.com/a", body)
        val first = run("""{"url":"https://example.com/a"}""").content
        val next = Regex("offset=(\\d+)").find(first)!!.groupValues[1]
        val ready = prepare("""{"url":"https://example.com/a","offset":$next}""") as Prepared.Ready
        assertThat((ready.preview as ToolPreview.Web).cached).isTrue()
        assertThat(ready.job.execute().content).contains("Characters $next–")
        assertThat(web.fetched).hasSize(1)
        val total = Regex("of (\\d+)").find(first)!!.groupValues[1].toInt()
        assertThat(run("""{"url":"https://example.com/a","offset":${total + 5}}""").content)
            .isEqualTo("Error: offset ${total + 5} is past the end of the text ($total characters).")
    }

    @Test
    fun `failures, PDFs, binaries and HTTP errors are explained`() = runTest {
        suspend fun outcome(page: FetchedPage?, failure: WebFetchException? = null): String {
            web.pages.clear()
            page?.let { web.pages["https://example.com/a"] = it }
            web.failure = failure
            return run("""{"url":"https://example.com/a"}""").also {
                assertThat(it.status).isEqualTo(ToolRunStatus.ERROR)
            }.content
        }
        fun page(
            status: Int,
            type: String?,
            bytes: ByteArray = ByteArray(0),
            skipped: Boolean = false,
            length: Long? = null
        ) = FetchedPage("https://example.com/a", "https://example.com/a", status, type, bytes, false, skipped, length)
        assertThat(outcome(page(404, "text/html"))).isEqualTo("Error: the server answered HTTP 404 (Not Found).")
        assertThat(outcome(page(418, "text/html"))).isEqualTo("Error: the server answered HTTP 418.")
        assertThat(outcome(page(200, "application/pdf", skipped = true, length = 1_200_000)))
            .isEqualTo("Error: https://example.com/a is a PDF (1.2 MB); web_fetch reads web pages, text and JSON only.")
        assertThat(outcome(page(200, null, "%PDF-1.4 x".toByteArray())))
            .isEqualTo("Error: https://example.com/a is a PDF (1 KB); web_fetch reads web pages, text and JSON only.")
        assertThat(outcome(page(200, "image/png", skipped = true)))
            .isEqualTo("Error: https://example.com/a is image/png; web_fetch reads web pages, text and JSON only.")
        assertThat(
            outcome(null, WebFetchException(FetchFailure.DNS))
        ).isEqualTo("Error: could not find the server example.com.")
        assertThat(outcome(null, WebFetchException(FetchFailure.TIMEOUT)))
            .isEqualTo("Error: example.com did not answer within 30 s.")
        assertThat(outcome(null, WebFetchException(FetchFailure.BLOCKED_REDIRECT, "http://10.0.0.1/")))
            .isEqualTo("Error: a redirect led to a local address (http://10.0.0.1/), which is not allowed.")
        assertThat(
            outcome(null, WebFetchException(FetchFailure.TOO_MANY_REDIRECTS))
        ).isEqualTo("Error: more than 5 redirects.")
        assertThat(outcome(null, WebFetchException(FetchFailure.LAN_PERMISSION)))
            .isEqualTo(
                "Error: Android does not let Cupcake reach the local network; the user can allow it in Android's app settings."
            )
        assertThat(outcome(null, WebFetchException(FetchFailure.TLS)))
            .isEqualTo("Error: the secure connection to example.com failed (certificate or TLS problem).")
    }

    @Test
    fun `plain text and JSON come back as they are`() = runTest {
        web.pages["https://example.com/a"] =
            FetchedPage(
                "https://example.com/a",
                "https://example.com/a",
                200,
                "application/json",
                "{\"a\":1}\r\n".toByteArray(),
                false,
                false,
                null
            )
        assertThat(run("""{"url":"https://example.com/a"}""").content)
            .isEqualTo(
                "URL: https://example.com/a\nCharacters 0–8 of 8 (application/json)\n<web_page>\n{\"a\":1}\n\n</web_page>"
            )
    }
}
