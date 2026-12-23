package io.github.mirageyep.personalagent.domain.llm

/** Stored by name. [NO_MODEL_LIST] says nothing about whether models answer, only that none was asked. */
enum class ConnectionStatus {
    OK,
    AUTH_FAILED,
    UNREACHABLE,
    LAN_PERMISSION_NEEDED,
    INSECURE_URL,
    NO_MODEL_LIST,
    ERROR
}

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
