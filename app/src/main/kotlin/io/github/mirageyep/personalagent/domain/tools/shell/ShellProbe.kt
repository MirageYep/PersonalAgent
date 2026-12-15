package io.github.mirageyep.personalagent.domain.tools.shell

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator

/** What a test command found in Termux. */
sealed interface ProbeResult {
    data class Ready(val ms: Long, val bash: String, val python: Boolean, val git: Boolean, val node: Boolean) :
        ProbeResult

    data class Failed(val failure: ShellFailure, val detail: String? = null) : ProbeResult
}

/** Runs the wrapper's `probe` op: the setup screen's Test button. */
object ShellProbe {
    const val TIMEOUT_MS = 15_000L

    suspend fun run(shell: ShellRunner, ids: IdGenerator, clock: Clock): ProbeResult {
        val started = clock.now()
        return try {
            val result = shell.run(ShellRequest(ids.newId(), listOf("probe"), timeoutMs = TIMEOUT_MS))
            val e = ShellEnvelope.parse(result.stdout)
                ?: return ProbeResult.Failed(ShellFailure.NOT_SET_UP, result.stderr.trim().take(300).ifEmpty { null })
            ProbeResult.Ready(
                ms = clock.now() - started,
                bash = e.values["bash"].orEmpty(),
                python = e.values["python"] == "1",
                git = e.values["git"] == "1",
                node = e.values["node"] == "1"
            )
        } catch (e: ShellUnavailable) {
            ProbeResult.Failed(e.failure, e.message)
        }
    }
}
