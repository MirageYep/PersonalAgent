package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.ProviderHosts
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.MeaningModel
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.PresetModel
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryVector
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.VectorRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** What came of choosing an embedding model. */
sealed interface MeaningTest {
    data object Ok : MeaningTest

    /** It answered, but did not find what belongs together. */
    data object Weak : MeaningTest

    data class Failed(val error: LlmError) : MeaningTest
}

/**
 * Finds memories by meaning with an embedding model of a provider the user has (PLAN §9.5.4). It is an addition:
 * without a model, a network or vectors, words decide as before.
 */
@Singleton
class MemoryVectors
@Inject
constructor(
    private val vectors: VectorRepository,
    private val memories: MemoryRepository,
    private val settings: SettingsRepository,
    private val providers: ProviderRepository,
    private val catalog: CatalogRepository,
    private val gateway: LlmGateway,
    private val ids: IdGenerator,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    /** Between saving vectors and changing the choice they belong to. */
    private val lock = Mutex()

    private class Question(val space: String, val text: String, val vector: Deferred<FloatArray?>)

    /** The last question, for Retry. */
    @Volatile
    private var last: Question? = null

    /** Tests the model with texts that are not the user's, and takes it if it is fit. Else the earlier choice stays. */
    suspend fun choose(providerId: String, modelId: String): MeaningTest {
        val provider = providers.resolve(providerId) ?: return MeaningTest.Failed(LlmError.MissingApiKey())
        val id = modelId.trim()
        val price = suggested(provider.provider, catalog.presets()).firstOrNull {
            it.modelId == id
        }?.pricing?.inputPerMTok
        val active = memories.observeMemories().first()
        val pairs = MeaningCheck.pairs(chinese = active.count { it.isChinese } * 2 > active.size)
        var dimensions = SHORTENED.takeIf { id.canShorten }

        suspend fun embed(texts: List<String>, question: Boolean) =
            gateway.embed(provider, EmbeddingRequest(id, texts, question, dimensions), price).vectors
        val result =
            try {
                val questions =
                    try {
                        embed(pairs.map { it.first }, question = true)
                    } catch (e: LlmError.InvalidRequest) {
                        if (dimensions == null) throw e
                        dimensions = null // a relay that does not know them
                        embed(pairs.map { it.first }, question = true)
                    }
                MeaningCheck.measure(questions, embed(pairs.map { it.second }, question = false))
            } catch (e: LlmError) {
                return MeaningTest.Failed(e)
            } ?: return MeaningTest.Weak
        val model =
            MeaningModel(
                provider.provider.id,
                provider.provider.baseUrl,
                id,
                dimensions,
                price,
                result.near,
                result.far,
                ids.newId()
            )
        change(model)
        return MeaningTest.Ok
    }

    suspend fun turnOff() = change(null)

    private suspend fun change(model: MeaningModel?) = lock.withLock {
        settings.update { it.copy(meaning = model) }
        vectors.clear()
        last = null
    }

    /** The chosen model, and its provider, or null for that when it is gone, off, or has another address now. */
    private suspend fun chosen(): Pair<MeaningModel, ResolvedProvider?>? {
        val model = settings.settings.first().meaning ?: return null
        return model to providers.resolve(model.providerId)?.takeIf { isUsable(model, it.provider) }
    }

    /** Makes what is missing, a little after memories or the choice changed. Runs with the app's process. */
    @OptIn(FlowPreview::class)
    suspend fun watch() {
        combine(
            settings.settings.map { it.meaning }.distinctUntilChanged(),
            memories.observeMemories().map { all -> all.filter { it.maySend }.associate { it.id to it.content } }
                .distinctUntilChanged(),
            providers.observeProviders()
        ) { model, _, _ -> model }
            .debounce { if (it == null) 0 else QUIET_MS }
            .conflate()
            .collect { if (it != null) prepare() }
    }

    /** A batch that fails waits for the next change, so nothing is repeated on its own. */
    internal suspend fun prepare() {
        val (model, provider) = chosen() ?: return
        if (provider == null) return
        val made = vectors.observeHashes(model.space).first()
        val missing =
            memories.observeMemories().first().filter { it.maySend && made[it.id] != it.content.hashCode() }
        for (batch in missing.chunked(BATCH)) {
            val request =
                EmbeddingRequest(model.modelId, batch.map { it.content }, question = false, model.dimensions)
            val result =
                try {
                    gateway.embed(provider, request, model.inputPerMTok).vectors
                } catch (e: LlmError) {
                    return
                }
            if (result.size != batch.size) return
            lock.withLock {
                // It may have been turned off, or a memory forgotten or changed, in the meantime.
                if (settings.settings.first().meaning?.space != model.space) return
                val now = memories.observeMemories().first().associate { it.id to it.content }
                val valid =
                    batch.zip(result).filter { (m, _) -> now[m.id] == m.content }
                        .map { (m, v) -> MemoryVector(m.id, m.content.hashCode(), v) }
                vectors.save(model.space, valid)
            }
        }
    }

    /** The vectors that count: of the current choice and for the current text. */
    suspend fun current(list: List<Memory>): Map<String, FloatArray> {
        val space = settings.settings.first().meaning?.space ?: return emptyMap()
        val hashes = list.associate { it.id to it.content.hashCode() }
        return vectors.load(space).filter { hashes[it.memoryId] == it.contentHash }
            .associate { it.memoryId to it.vector }
    }

    /** How many of [Progress.total] memories can be found by meaning; null while no model is chosen. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val progress: Flow<Progress?> =
        settings.settings.map { it.meaning }.distinctUntilChanged().flatMapLatest { model ->
            if (model == null) {
                flowOf(null)
            } else {
                combine(
                    vectors.observeHashes(model.space),
                    memories.observeMemories(),
                    providers.observeProviders()
                ) { made, all, known ->
                    val ours = all.filter { it.maySend }
                    Progress(
                        model,
                        ours.count { made[it.id] == it.content.hashCode() },
                        ours.size,
                        gone = known.none { isUsable(model, it) }
                    )
                }
            }
        }

    data class Progress(val model: MeaningModel, val ready: Int, val total: Int, val gone: Boolean)

    /**
     * How close each memory is to the [question], 0–1, by memory id. Null when words have to decide. Waits [WAIT_MS]
     * at most; the call goes on after that, so its cost is recorded and a local model is loaded the next time.
     */
    suspend fun meaning(question: String, memories: List<Memory>): Map<String, Double>? {
        val (model, provider) = chosen() ?: return null
        if (provider == null) return null
        val text = cut(SensitiveContentFilter.redact(question).trim())
        if (text.count { it.isLetter() } < MIN_LETTERS) return null
        return withTimeoutOrNull(WAIT_MS) {
            val known = current(memories)
            if (known.isEmpty()) return@withTimeoutOrNull null
            val asked = ask(model, provider, text).await() ?: return@withTimeoutOrNull null
            known.filterValues { it.size == asked.size }.mapValues { (_, v) ->
                ((cosine(asked, v) - model.far) / (model.near - model.far)).coerceIn(0.0, 1.0)
            }
        }
    }

    private fun ask(model: MeaningModel, provider: ResolvedProvider, text: String): Deferred<FloatArray?> {
        last?.takeIf { it.space == model.space && it.text == text && !it.failed }?.let { return it.vector }
        val vector =
            scope.async {
                try {
                    val request = EmbeddingRequest(model.modelId, listOf(text), question = true, model.dimensions)
                    gateway.embed(provider, request, model.inputPerMTok).vectors.singleOrNull()
                } catch (e: LlmError) {
                    null
                }
            }
        last = Question(model.space, text, vector)
        return vector
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val Question.failed: Boolean
        get() = vector.isCompleted && (vector.isCancelled || vector.getCompleted() == null)

    companion object {
        const val WAIT_MS = 1_500L
        const val QUIET_MS = 5_000L
        const val BATCH = 64

        /** New chats a price is shown for, and what one question has in tokens. */
        const val TYPICAL_CHATS = 1_000
        const val TYPICAL_QUESTION = 100

        private const val MAX_QUESTION = 400
        private const val MIN_LETTERS = 4
        private const val SHORTENED = 768

        private val String.canShorten get() = "text-embedding-3" in this || "gemini-embedding" in this

        private val Memory.isChinese get() = content.any(ContextWindowPlanner::isCjk)

        /** Only while it is the same address: what was tested there says nothing about another one. */
        fun isUsable(model: MeaningModel, provider: Provider): Boolean =
            provider.id == model.providerId && provider.enabled && provider.baseUrl == model.baseUrl

        /** Anthropic has no embedding models. */
        fun canHave(provider: Provider): Boolean =
            provider.enabled && provider.apiFormat != ApiFormat.ANTHROPIC_MESSAGES

        /** The models we know for this provider: by its address, or for a server at home by its preset. */
        fun suggested(provider: Provider, presets: PresetCatalog): List<PresetModel> {
            if (!canHave(provider)) return emptyList()
            val host = ProviderHosts.host(provider.baseUrl)
            return presets.presets.firstOrNull {
                it.embeddingModels.isNotEmpty() &&
                    if (it.isLocal) {
                        it.id == provider.presetId
                    } else {
                        host != null &&
                            ProviderHosts.host(it.baseUrl) == host
                    }
            }?.embeddingModels.orEmpty()
        }

        private fun cut(text: String): String {
            var out = text.take(MAX_QUESTION * 4)
            while (ContextWindowPlanner.estimateText(out) > MAX_QUESTION) out = out.take(out.length * 9 / 10)
            return out
        }
    }
}

/** Tells a fit model from an unfit one (PLAN §9.5.4). The cosines of different models are not on one scale. */
object MeaningCheck {
    /** [near]: the mean cosine of what belongs together; [far]: of what does not. */
    data class Scale(val near: Double, val far: Double)

    private const val MIN_DISTANCE = 0.05
    private const val MAX_WRONG = 1
    private val SIZES = 64..4_096

    /** Null when the model is not fit. The two lists belong together one by one. */
    fun measure(questions: List<FloatArray>, memories: List<FloatArray>): Scale? {
        val size = questions.firstOrNull()?.size ?: return null
        if (size !in SIZES || (questions + memories).any { it.size != size }) return null
        if (questions.size < 2 || questions.size != memories.size) return null
        val all = questions.map { q -> memories.map { cosine(q, it) } }
        val near = all.indices.map { all[it][it] }.average()
        val far = all.flatMapIndexed { i, row -> row.filterIndexed { j, _ -> i != j } }.average()
        val wrong = all.withIndex().count { (i, row) -> row.withIndex().any { (j, c) -> j != i && c >= row[i] } }
        return Scale(near, far).takeIf { wrong <= MAX_WRONG && near - far >= MIN_DISTANCE }
    }

    /** Questions, each with the memory it should find although they share no word. */
    fun pairs(chinese: Boolean): List<Pair<String, String>> = if (chinese) CHINESE else ENGLISH

    private val ENGLISH =
        listOf(
            "What could I cook tonight?" to "User eats vegetarian and dislikes mushrooms.",
            "Where can we go with the kids at the weekend?" to "User has two daughters, aged six and nine.",
            "How do I get through a whole day of meetings?" to "User leads a team of software developers.",
            "Which train should I book for the holidays?" to "User's parents live in Hamburg."
        )

    private val CHINESE =
        listOf(
            "今晚做什么菜好？" to "用户吃素，不喜欢蘑菇。",
            "周末可以带孩子去哪儿？" to "用户有两个女儿，分别六岁和九岁。",
            "怎样才能撑过一整天的会议？" to "用户带领一个软件开发团队。",
            "过年该订哪趟高铁？" to "用户的父母住在杭州。"
        )
}
