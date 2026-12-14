package io.github.mirageyep.personalagent.domain.llm

enum class ConnectionStatus { OK, AUTH_FAILED, UNREACHABLE, LAN_PERMISSION_NEEDED, INSECURE_URL, ERROR }

/** Outcome of "Test connection" on a provider (PLAN §4.9). */
data class ConnectionTestResult(
    val status: ConnectionStatus,
    val latencyMs: Long?,
    val modelsFound: Int?,
    val probeModel: String?,
    val ttftMs: Long?,
    val message: String,
    val at: Long
)
