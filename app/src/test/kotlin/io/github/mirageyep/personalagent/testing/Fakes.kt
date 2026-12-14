package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.core.security.SecretStore
import io.github.mirageyep.personalagent.core.security.SecretValue
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.CompletionResult
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory SecretStore for tests (the real one needs the Android Keystore). */
class FakeSecretStore : SecretStore {
    private val values = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Names whose value "cannot be decrypted". */
    val unavailable = mutableSetOf<String>()

    val snapshot: Map<String, String> get() = values.value

    override suspend fun put(name: String, value: String) = values.update { it + (name to value) }

    override suspend fun get(name: String): SecretValue = when {
        name in unavailable -> SecretValue.Unavailable
        else -> values.value[name]?.let { SecretValue.Present(it) } ?: SecretValue.Missing
    }

    override suspend fun remove(name: String) = values.update { it - name }

    override fun observeNames(): Flow<Set<String>> = values.map { it.keys + unavailable }
}

/** Scriptable gateway: records calls and answers from [models] / [testStatus]. */
class FakeLlmGateway : LlmGateway {
    var models: List<RemoteModel> = emptyList()
    var listError: Throwable? = null
    var testStatus: ConnectionStatus = ConnectionStatus.OK
    val tested = mutableListOf<ResolvedProvider>()
    val listed = mutableListOf<ResolvedProvider>()

    override fun stream(target: ResolvedTarget, request: ChatRequest, purpose: UsagePurpose): Flow<StreamEvent> =
        emptyFlow()

    override suspend fun complete(
        target: ResolvedTarget,
        request: ChatRequest,
        purpose: UsagePurpose
    ): CompletionResult = error("not used")

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> {
        listed += provider
        listError?.let { throw it }
        return models
    }

    override suspend fun testConnection(provider: ResolvedProvider, probeModelId: String?): ConnectionTestResult {
        tested += provider
        return ConnectionTestResult(
            testStatus,
            120,
            models.size,
            probeModelId,
            300,
            if (testStatus ==
                ConnectionStatus.OK
            ) {
                "OK"
            } else {
                "Failed"
            },
            1_000
        )
    }
}
