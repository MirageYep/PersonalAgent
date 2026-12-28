package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.core.security.SecretStore
import io.github.mirageyep.personalagent.core.security.SecretValue
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.CompletionResult
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingResult
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import java.security.GeneralSecurityException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory SecretStore for tests (the real one needs the Android Keystore). */
class FakeSecretStore : SecretStore {
    private val values = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Names whose value "cannot be decrypted". */
    val unavailable = mutableSetOf<String>()

    /** As on a device whose keystore is damaged. */
    var broken = false

    val snapshot: Map<String, String> get() = values.value

    override suspend fun put(name: String, value: String) {
        if (broken) throw GeneralSecurityException("Secret storage is unavailable on this device")
        values.update { it + (name to value) }
    }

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

    /** Gives the status of a connection test; suspend to keep it running. */
    var onTest: suspend (ResolvedProvider) -> ConnectionStatus = { testStatus }
    val tested = CopyOnWriteArrayList<ResolvedProvider>()

    /** For each of [tested], the model that gets a prompt, or null for none. */
    val probes = CopyOnWriteArrayList<String?>()
    val listed = mutableListOf<ResolvedProvider>()

    /** What [stream] emits; throw an LlmError to fail. */
    var reply: suspend FlowCollector<StreamEvent>.(ChatRequest) -> Unit = {
        emit(StreamEvent.TextDelta("Hello there."))
        emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(inputTokens = 1_200, outputTokens = 340)))
    }

    /** Runs while [complete] is on its way. */
    var onComplete: suspend () -> Unit = {}

    /** Text returned by [complete], or null to fail. */
    var completion: String? = "A short title"
    val streamed = CopyOnWriteArrayList<Pair<ResolvedTarget, ChatRequest>>()
    val completed = CopyOnWriteArrayList<Pair<ResolvedTarget, ChatRequest>>()

    override fun stream(target: ResolvedTarget, request: ChatRequest, purpose: UsagePurpose): Flow<StreamEvent> = flow {
        streamed += target to request
        reply(request)
    }

    override suspend fun complete(
        target: ResolvedTarget,
        request: ChatRequest,
        purpose: UsagePurpose
    ): CompletionResult {
        completed += target to request
        onComplete()
        val text = completion ?: throw LlmError.ServerError(ErrorDetails(500))
        return CompletionResult(text, "", emptyList(), StopReason.END_TURN, null, null, null, 10, null)
    }

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> {
        listed += provider
        listError?.let { throw it }
        return models
    }

    /** The vector of a text, by default the same for all; throw an LlmError to fail. */
    var embedding: suspend (EmbeddingRequest, String) -> FloatArray = { _, _ -> floatArrayOf(1f, 0f) }
    val embedded = CopyOnWriteArrayList<EmbeddingRequest>()

    override suspend fun embed(
        provider: ResolvedProvider,
        request: EmbeddingRequest,
        inputPerMTok: Double?
    ): EmbeddingResult {
        embedded += request
        return EmbeddingResult(request.texts.map { embedding(request, it) }, request.texts.size * 10)
    }

    override suspend fun testConnection(provider: ResolvedProvider, probeModelId: String?): ConnectionTestResult {
        tested += provider
        probes += probeModelId
        val status = onTest(provider)
        val message = if (status == ConnectionStatus.OK) "OK" else "Failed"
        return ConnectionTestResult(status, 120, models.size, probeModelId, 300, message, 1_000)
    }
}

/** Hands out the files it was given, by uri; anything else cannot be read. */
class FakeTextFileReader(
    private val files: Map<String, io.github.mirageyep.personalagent.domain.media.TextFileReader.Result> = emptyMap()
) : io.github.mirageyep.personalagent.domain.media.TextFileReader {
    override suspend fun read(uri: String) =
        files[uri] ?: io.github.mirageyep.personalagent.domain.media.TextFileReader.Result.Unreadable
}
