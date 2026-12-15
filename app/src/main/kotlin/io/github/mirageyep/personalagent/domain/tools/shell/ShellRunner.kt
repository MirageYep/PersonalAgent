package io.github.mirageyep.personalagent.domain.tools.shell

/** Whether Termux can take commands, as far as can be told without running one. */
enum class ShellReadiness { READY, NOT_INSTALLED, UNSUPPORTED_BUILD, TOO_OLD, NEEDS_PERMISSION }

data class ShellStatus(val readiness: ShellReadiness, val version: String? = null)

/** Why a command could not be run. */
enum class ShellFailure { NEEDS_PERMISSION, EXTERNAL_APPS_OFF, NOT_SET_UP, NO_ANSWER, START_FAILED, REJECTED }

class ShellUnavailable(val failure: ShellFailure, detail: String? = null) : Exception(detail ?: failure.name)

/** [args] are passed to the wrapper script as they are: nothing is quoted or parsed by a shell on the way. */
data class ShellRequest(val id: String, val args: List<String>, val stdin: String? = null, val timeoutMs: Long)

data class ShellResult(
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    /** Termux shortened the output itself (more than 100 KB). */
    val truncatedByHost: Boolean = false
)

/** Runs the wrapper script `cupcake.sh` in Termux (PLAN §9.2.1). Implemented over Termux's RUN_COMMAND intent. */
interface ShellRunner {
    suspend fun status(): ShellStatus

    /**
     * Runs `bash -c <cupcake.sh> cupcake <args>`. Throws [ShellUnavailable]. Cancelling does not stop the command in
     * Termux; call [stop].
     */
    suspend fun run(request: ShellRequest): ShellResult

    /** Ends request [id]'s process group; returns its result if it arrives within [graceMs]. */
    suspend fun stop(id: String, graceMs: Long = 3_000): ShellResult?
}
