package io.github.mirageyep.personalagent.data.termux

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.tools.shell.ShellEnvelope
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRequest
import io.github.mirageyep.personalagent.testing.ProcessShellRunner
import java.io.File
import java.nio.file.Files
import kotlin.io.encoding.Base64
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runs `cupcake.sh` with a real bash (GNU tools, as in Termux and on Linux CI). PLAN §9.2.2. */
class TermuxScriptTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var shell: ProcessShellRunner
    private lateinit var ws: File
    private var n = 0

    @Before
    fun setUp() {
        assumeTrue("needs bash with GNU coreutils and findutils", ProcessShellRunner.available)
        shell = ProcessShellRunner(tmp.newFolder("home"))
        ws = File(shell.home, "cupcake/demo")
    }

    private fun op(vararg args: String, stdin: String? = null): ShellEnvelope = runBlocking {
        val result = shell.run(ShellRequest("r${n++}", args.toList(), stdin, timeoutMs = 20_000))
        checkNotNull(ShellEnvelope.parse(result.stdout)) { "no envelope: ${result.stdout} ${result.stderr}" }
    }

    private fun file(op: String, path: String, vararg rest: String, stdin: String? = null) =
        op(op, "~/cupcake", "demo", path, *rest, stdin = stdin)

    private fun write(path: String, content: String, expected: String = "absent") =
        file("write", path, expected, stdin = Base64.encode(content.toByteArray()))

    @Test
    fun `probe reports bash and tools`() {
        val e = op("probe")
        assertThat(e.ok).isTrue()
        assertThat(e.values["bash"]).isNotEmpty()
        assertThat(e.values.keys).containsAtLeast("python", "git", "node")
    }

    @Test
    fun `write, read, chunk and list`() {
        val w = write("src/main.py", "print('hi')\nprint('there')")
        assertThat(w.ok).isTrue()
        assertThat(File(ws, "src/main.py").readText()).isEqualTo("print('hi')\nprint('there')")
        val r = file("read", "src/main.py", "2", "10", "40960")
        assertThat(r.int("lines")).isEqualTo(2)
        assertThat(r.values["sha256"]).isEqualTo(w.values["sha256"])
        assertThat(r.text(0)).isEqualTo("print('there')")
        val c = file("chunk", "src/main.py", "6", "4")
        assertThat(c.text(0)).isEqualTo("'hi'")
        val l = file("list", ".", "2", "")
        val entries = l.text(0).lines()
        assertThat(entries).hasSize(2)
        assertThat(entries[0]).startsWith("src\td\t")
        assertThat(entries[1]).isEqualTo("src/main.py\tf\t26")
    }

    @Test
    fun `paths cannot leave the workspace`() {
        File(shell.home, "secret.txt").writeText("no")
        File(shell.home, "cupcake").mkdirs()
        Files.createSymbolicLink(File(shell.home, "cupcake/out").toPath(), shell.home.toPath())
        for (path in listOf(
            "../../secret.txt",
            "~/secret.txt",
            "/etc/passwd",
            "../out/secret.txt",
            "a/../../../secret.txt"
        )) {
            val e = file("read", path, "1", "10", "100")
            assertWithMessage(path).that(e.code).isEqualTo("outside_workspace")
        }
        assertThat(write("../out/secret.txt", "yes").code).isEqualTo("outside_workspace")
        assertThat(File(shell.home, "secret.txt").readText()).isEqualTo("no")
        assertThat(op("list", "~/cupcake", "../x", ".", "1", "").code).isEqualTo("outside_workspace")
        assertThat(op("list", "~", "", ".", "1", "").code).isEqualTo("bad_root")
        assertThat(op("list", "/", "", ".", "1", "").code).isEqualTo("bad_root")
        // Inside the workspace is fine, also through another project folder.
        write("ok.txt", "fine")
        assertThat(op("read", "~/cupcake", "other", "../demo/ok.txt", "1", "10", "100").text(0)).isEqualTo("fine")
    }

    @Test
    fun `binary files are refused for reading and empty files are text`() {
        File(ws, "bin").apply { parentFile!!.mkdirs() }.writeBytes(byteArrayOf(0x7f, 0x45, 0, 1, 2))
        assertThat(file("read", "bin", "1", "10", "100").status).isEqualTo("binary")
        File(ws, "empty").writeText("")
        val e = file("read", "empty", "1", "10", "100")
        assertThat(e.ok).isTrue()
        assertThat(e.int("lines")).isEqualTo(0)
        assertThat(file("read", "nope", "1", "10", "100").code).isEqualTo("not_found")
        assertThat(file("read", ".", "1", "10", "100").code).isEqualTo("is_directory")
    }

    @Test
    fun `writes are atomic, keep the mode and check the expected content`() {
        val first = write("run.sh", "#!/bin/sh\necho 1\n")
        File(ws, "run.sh").setExecutable(true)
        assertThat(write("run.sh", "x", expected = "absent").code).isEqualTo("changed")
        assertThat(write("run.sh", "x", expected = "0".repeat(64)).code).isEqualTo("changed")
        val second = write("run.sh", "#!/bin/sh\necho 2\n", expected = first.values.getValue("sha256"))
        assertThat(second.ok).isTrue()
        assertThat(File(ws, "run.sh").canExecute()).isTrue()
        assertThat(ws.listFiles()!!.map { it.name }).containsExactly("run.sh")
        assertThat(write(".", "x").code).isEqualTo("is_directory")
    }

    @Test
    fun `names with spaces and unicode`() {
        write("my notes/é 你好.md", "ok")
        assertThat(file("read", "my notes/é 你好.md", "1", "10", "100").text(0)).isEqualTo("ok")
        assertThat(file("list", ".", "2", "").text(0)).contains("my notes/é 你好.md")
    }

    @Test
    fun `search finds lines, skips build folders and caps lines`() {
        write("a.py", "def main():\n    pass\n")
        write("build/gen.py", "def main(): generated\n")
        write("b.kt", "fun main() {}\n")
        val e = file("search", ".", "main", "0", "0", "*.py", "100")
        assertThat(e.text(0).lines()).containsExactly("./a.py:1:def main():")
        val regex = file("search", ".", "^(def|fun) MAIN", "1", "1", "", "100")
        assertThat(regex.int("count")).isEqualTo(2)
        write("long.txt", "x".repeat(1000) + "\n")
        assertThat(file("search", ".", "xxx", "0", "0", "", "100").text(0).length).isAtMost(300)
        // A pattern that looks like an option is text.
        write("opt.txt", "-v flag\n")
        assertThat(file("search", ".", "-v", "0", "0", "", "100").text(0)).contains("-v flag")
    }

    @Test
    fun `run reports exit codes, output and time limits, and keeps long output's ends`() {
        val e = file("run", ".", "10", "run-1", "echo out; echo err >&2; exit 3")
        assertThat(e.int("exit")).isEqualTo(3)
        assertThat(e.text(0)).isEqualTo("out\n")
        assertThat(e.text(1)).isEqualTo("err\n")
        val slow = file("run", ".", "1", "run-2", "sleep 5")
        assertThat(slow.int("exit")).isEqualTo(124)
        assertThat(slow.values["timed_out"]).isEqualTo("1")
        val long = file("run", ".", "10", "run-3", "seq 1 20000")
        assertThat(long.text(0)).startsWith("1\n2\n")
        assertThat(long.text(0)).contains("bytes omitted")
        assertThat(long.text(0)).endsWith("20000\n")
        assertThat(long.text(0).length).isLessThan(13_000)
        assertThat(file("run", "nope", "10", "run-4", "true").code).isEqualTo("not_found")
        assertThat(file("run", ".", "10", "bad id", "true").code).isEqualTo("bad_args")
    }

    @Test
    fun `kill ends the whole command tree`() = runBlocking {
        val marker = File(shell.home, "alive")
        val running = async {
            shell.run(
                ShellRequest(
                    "long",
                    listOf(
                        "run",
                        "~/cupcake",
                        "demo",
                        ".",
                        "60",
                        "job-1",
                        "sleep 30 & sleep 30; touch '${marker.path}'"
                    ),
                    timeoutMs = 40_000
                )
            )
        }
        delay(1_000)
        val kill = ShellEnvelope.parse(
            shell.run(ShellRequest("k", listOf("kill", "job-1"), timeoutMs = 10_000)).stdout
        )!!
        assertThat(kill.values["killed"]).isEqualTo("1")
        val result = ShellEnvelope.parse(running.await().stdout)!!
        assertThat(result.int("exit")).isNotEqualTo(0)
        delay(500)
        assertThat(marker.exists()).isFalse()
        val again = ShellEnvelope.parse(
            shell.run(ShellRequest("k2", listOf("kill", "job-1"), timeoutMs = 10_000)).stdout
        )!!
        assertThat(again.values["killed"]).isEqualTo("0")
    }
}
