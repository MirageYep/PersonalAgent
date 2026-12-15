package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRequest
import io.github.mirageyep.personalagent.domain.tools.shell.ShellResult
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import io.github.mirageyep.personalagent.domain.tools.shell.ShellScript
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.domain.tools.shell.ShellUnavailable
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Runs the real `cupcake.sh` with this machine's bash, with [home] as HOME. Needs GNU tools (`realpath -m`,
 * `timeout`, `find -printf`), as on Linux CI; [available] says whether they are there.
 */
class ProcessShellRunner(val home: File) : ShellRunner {
    private val tmp = File(home, ".tmp").apply { mkdirs() }

    override suspend fun status() = ShellStatus(ShellReadiness.READY, "test")

    override suspend fun run(request: ShellRequest): ShellResult = withContext(Dispatchers.IO) {
        val process =
            ProcessBuilder(listOf("bash", "-c", ShellScript.text, "cupcake") + request.args)
                .apply {
                    environment()["HOME"] = home.path
                    environment()["TMPDIR"] = tmp.path
                    environment().remove("LC_ALL")
                }
                .start()
        process.outputStream.use { out -> request.stdin?.let { out.write(it.toByteArray()) } }
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val readers = listOf(
            Thread { stdout.append(process.inputStream.bufferedReader().readText()) },
            Thread { stderr.append(process.errorStream.bufferedReader().readText()) }
        ).onEach { it.start() }
        val finished =
            try {
                runInterruptible { process.waitFor(request.timeoutMs, TimeUnit.MILLISECONDS) }
            } catch (e: Exception) {
                process.destroyForcibly()
                throw e
            }
        if (!finished) {
            process.destroyForcibly()
            throw ShellUnavailable(ShellFailure.NO_ANSWER)
        }
        readers.forEach { it.join() }
        ShellResult(process.exitValue(), stdout.toString(), stderr.toString())
    }

    override suspend fun stop(id: String, graceMs: Long): ShellResult? {
        run(ShellRequest("kill-$id", listOf("kill", id), timeoutMs = 10_000))
        return null
    }

    companion object {
        val available: Boolean by lazy {
            runCatching {
                val p = ProcessBuilder(
                    "bash",
                    "-c",
                    "realpath -m -- /a/../b && timeout 1 true && find . -maxdepth 0 -printf ''"
                )
                    .redirectErrorStream(true)
                    .start()
                p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
            }.getOrDefault(false)
        }
    }
}

/** Scripted runner: [respond] answers each request by its arguments; requests are recorded. */
class FakeShellRunner : ShellRunner {
    var status = ShellStatus(ShellReadiness.READY, "0.118.3")
    val requests = mutableListOf<ShellRequest>()
    val stopped = mutableListOf<String>()

    /** When set, [run] waits for it (to test Stop while a command runs). */
    var gate: CompletableDeferred<Unit>? = null
    var respond: (ShellRequest) -> ShellResult = { ShellResult(0, "CUPCAKE1 status=ok\n", "") }

    override suspend fun status() = status

    override suspend fun run(request: ShellRequest): ShellResult {
        requests += request
        gate?.await()
        return respond(request)
    }

    override suspend fun stop(id: String, graceMs: Long): ShellResult? {
        stopped += id
        return null
    }
}
