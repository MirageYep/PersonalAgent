package io.github.mirageyep.personalagent.domain.tools.coding

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.CommandRisk
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellUnavailable
import io.github.mirageyep.personalagent.testing.FakeShellRunner
import io.github.mirageyep.personalagent.testing.ProcessShellRunner
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CodingToolExecutorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var shell: ProcessShellRunner
    private lateinit var tools: CodingToolExecutor
    private lateinit var project: File
    private var n = 0
    private val context = ToolContext("c1", Workspace("~/cupcake", "demo"), maxTimeoutSec = 120)

    @Before
    fun setUp() {
        assumeTrue("needs bash with GNU tools", ProcessShellRunner.available)
        shell = ProcessShellRunner(tmp.newFolder("home"))
        tools = CodingToolExecutor(shell, { "id-${n++}" }, { System.currentTimeMillis() })
        project = File(shell.home, "cupcake/demo").apply { mkdirs() }
    }

    private fun args(vararg pairs: Pair<String, Any>) = buildJsonObject {
        for ((k, v) in pairs) {
            when (v) {
                is String -> put(k, v)
                is Int -> put(k, v)
                is Boolean -> put(k, v)
            }
        }
    }.toString()

    private fun prepare(name: String, vararg pairs: Pair<String, Any>) =
        runBlocking { tools.prepare(ToolCallRequest("call", name, args(*pairs)), context) }

    private fun ready(name: String, vararg pairs: Pair<String, Any>) = prepare(name, *pairs) as Prepared.Ready

    private fun run(name: String, vararg pairs: Pair<String, Any>): ToolOutcome =
        runBlocking { ready(name, *pairs).job.execute() }

    private fun invalid(name: String, vararg pairs: Pair<String, Any>) =
        (prepare(name, *pairs) as Prepared.Invalid).outcome.content

    @Test
    fun `tools that are off are not offered`() {
        val all = tools.specs(AppSettings()).map { it.name }
        assertThat(all).containsExactlyElementsIn(CodingTools.names).inOrder()
        val noRun = AppSettings(toolPolicies = mapOf(CodingTools.RUN_SHELL to ToolPolicy.OFF))
        assertThat(tools.specs(noRun).map { it.name }).doesNotContain(CodingTools.RUN_SHELL)
    }

    @Test
    fun `bad calls are not run and say why`() {
        assertThat(invalid("format_disk")).contains("no tool named")
        val cut = runBlocking { tools.prepare(ToolCallRequest("c", CodingTools.READ_FILE, """{"path":"a"""), context) }
        assertThat((cut as Prepared.Invalid).outcome.content).contains("not valid JSON")
        assertThat(invalid(CodingTools.READ_FILE)).isEqualTo("Error: path is required.")
        assertThat(invalid(CodingTools.LIST_DIR, "depth" to 9)).contains("depth must be 1 to 4")
        assertThat(invalid(CodingTools.READ_FILE, "path" to "a", "limit" to 5000)).contains("limit must be")
        assertThat(invalid(CodingTools.RUN_SHELL, "command" to "  ")).contains("command is empty")
        assertThat(invalid(CodingTools.RUN_SHELL, "command" to "x".repeat(20_000))).contains("16 KB")
        assertThat(
            invalid(CodingTools.WRITE_FILE, "path" to "../../x", "content" to "x")
        ).contains("outside the workspace")
    }

    @Test
    fun `list, read with paging, and search`() {
        File(project, "src").mkdirs()
        File(project, "src/main.py").writeText((1..3000).joinToString("\n", postfix = "\n") { "line $it" })
        val list = run(CodingTools.LIST_DIR, "depth" to 2)
        assertThat(list.content).startsWith("./ (2 entries)\nsrc/\nsrc/main.py  ")
        assertThat(ready(CodingTools.LIST_DIR).kind).isEqualTo(ToolKind.READ)

        val page = run(CodingTools.READ_FILE, "path" to "src/main.py")
        assertThat(page.content).startsWith("     1\tline 1\n")
        assertThat(
            page.content
        ).endsWith("[src/main.py: lines 1–2000 of 3000. Call read_file with offset=2001 to read more.]")
        val tail = run(CodingTools.READ_FILE, "path" to "src/main.py", "offset" to 2999)
        assertThat(tail.content).isEqualTo("  2999\tline 2999\n  3000\tline 3000")

        val found = run(CodingTools.SEARCH_TEXT, "pattern" to "line 299", "path" to "src")
        assertThat(found.content.lines().first()).isEqualTo("src/main.py:299: line 299")
        assertThat(
            run(CodingTools.SEARCH_TEXT, "pattern" to "nothing here").content
        ).isEqualTo("No matches for \"nothing here\".")
        assertThat(
            run(CodingTools.READ_FILE, "path" to "missing.txt").content
        ).isEqualTo("Error: missing.txt was not found.")
    }

    @Test
    fun `a long file is cut on a line boundary at the byte limit`() {
        File(project, "wide.txt").writeText((1..400).joinToString("\n", postfix = "\n") { "x".repeat(150) })
        val page = run(CodingTools.READ_FILE, "path" to "wide.txt").content
        val shown = page.lines().dropLast(1)
        assertThat(shown.all { it.endsWith("x".repeat(150)) }).isTrue()
        assertThat(page.lines().last()).contains("Call read_file with offset=${shown.size + 1}")
    }

    @Test
    fun `edit shows exactly what it writes and refuses a file that changed`() {
        File(project, "app.py").writeText("def add(a, b):\n    return a - b\n")
        val edit = ready(CodingTools.EDIT_FILE, "path" to "app.py", "old_text" to "a - b", "new_text" to "a + b")
        val preview = edit.preview as ToolPreview.FileChange
        assertThat(preview.path).isEqualTo("~/cupcake/demo/app.py")
        assertThat(preview.diff.added to preview.diff.removed).isEqualTo(1 to 1)
        assertThat(edit.kind).isEqualTo(ToolKind.WRITE)
        // Nothing changes before approval.
        assertThat(File(project, "app.py").readText()).contains("a - b")
        val done = runBlocking { edit.job.execute() }
        assertThat(done.content).isEqualTo("Edited app.py: replaced 1 occurrence (+1 −1 lines).")
        assertThat(File(project, "app.py").readText()).isEqualTo("def add(a, b):\n    return a + b\n")

        val stale = ready(CodingTools.EDIT_FILE, "path" to "app.py", "old_text" to "a + b", "new_text" to "b + a")
        File(project, "app.py").appendText("# changed meanwhile\n")
        val refused = runBlocking { stale.job.execute() }
        assertThat(refused.status).isEqualTo(ToolRunStatus.ERROR)
        assertThat(refused.content).contains("changed since it was read")

        assertThat(
            invalid(CodingTools.EDIT_FILE, "path" to "app.py", "old_text" to "zzz", "new_text" to "y")
        ).contains("not found")
        assertThat(
            invalid(CodingTools.EDIT_FILE, "path" to "new.py", "old_text" to "a", "new_text" to "b")
        ).contains("Use write_file")
    }

    @Test
    fun `write creates and replaces files`() {
        val create = ready(CodingTools.WRITE_FILE, "path" to "notes/todo.md", "content" to "- one\n- two\n")
        assertThat((create.preview as ToolPreview.FileChange).newFile).isTrue()
        assertThat(runBlocking { create.job.execute() }.content).isEqualTo("Created notes/todo.md (2 lines, 12 B).")
        val replace = ready(CodingTools.WRITE_FILE, "path" to "notes/todo.md", "content" to "- one\n")
        val preview = replace.preview as ToolPreview.FileChange
        assertThat(preview.newFile).isFalse()
        assertThat(preview.diff.removed).isEqualTo(1)
        assertThat(
            runBlocking {
                replace.job.execute()
            }.content
        ).isEqualTo("Replaced notes/todo.md (1 line, 6 B; it had 2 lines).")
        assertThat(File(project, "notes/todo.md").readText()).isEqualTo("- one\n")
        val secret =
            ready(CodingTools.WRITE_FILE, "path" to ".env", "content" to "KEY=sk-test-abcdefghijklmnopqrstuv\n")
        assertThat((secret.preview as ToolPreview.FileChange).risks).contains(CommandRisk.SECRET)
    }

    @Test
    fun `run reports exit codes, clamps the time limit and times out`() {
        val call =
            ready(CodingTools.RUN_SHELL, "command" to "echo hi; echo oops >&2; exit 2", "timeout_seconds" to 9999)
        val preview = call.preview as ToolPreview.Command
        assertThat(preview.timeoutSec).isEqualTo(120)
        assertThat(preview.workdir).isEqualTo("~/cupcake/demo")
        assertThat(call.kind).isEqualTo(ToolKind.RUN)
        val r = runBlocking { call.job.execute() }
        assertThat(r.status).isEqualTo(ToolRunStatus.OK)
        assertThat(r.details.exitCode).isEqualTo(2)
        assertThat(r.content).startsWith("exit_code: 2 (after ")
        assertThat(r.content).endsWith("stdout:\nhi\nstderr:\noops")
        val slow = run(CodingTools.RUN_SHELL, "command" to "sleep 5", "timeout_seconds" to 1)
        assertThat(slow.status).isEqualTo(ToolRunStatus.TIMED_OUT)
        assertThat(slow.content).startsWith("exit_code: 124 (stopped at the 1 s time limit)")
        assertThat((ready(CodingTools.RUN_SHELL, "command" to "rm -rf x").preview as ToolPreview.Command).risks)
            .containsExactly(CommandRisk.DELETES)
    }

    @Test
    fun `stop ends a running command`() = runBlocking {
        val marker = File(shell.home, "done")
        val call = ready(CodingTools.RUN_SHELL, "command" to "sleep 20; touch '${marker.path}'")
        val running = async { call.job.execute() }
        delay(1_000)
        running.cancelAndJoin()
        val stopped = call.job.stop()
        assertThat(stopped.status).isEqualTo(ToolRunStatus.CANCELLED)
        assertThat(stopped.content).startsWith("Stopped by the user after ")
        delay(500)
        assertThat(marker.exists()).isFalse()
    }

    @Test
    fun `termux that cannot be reached pauses with a reason`() = runBlocking {
        val fake = FakeShellRunner().apply { respond = { throw ShellUnavailable(ShellFailure.EXTERNAL_APPS_OFF) } }
        val offline = CodingToolExecutor(fake, { "x" }, { 0 })
        val outcome = (
            offline.prepare(
                ToolCallRequest("c", CodingTools.LIST_DIR, "{}"),
                context
            ) as Prepared.Ready
            ).job.execute()
        assertThat(outcome.details.failure).isEqualTo("EXTERNAL_APPS_OFF")
        assertThat(outcome.content).contains("do not retry")
        val write = offline.prepare(
            ToolCallRequest("c", CodingTools.WRITE_FILE, """{"path":"a","content":"b"}"""),
            context
        )
        assertThat((write as Prepared.Invalid).outcome.details.failure).isEqualTo("EXTERNAL_APPS_OFF")
    }
}
