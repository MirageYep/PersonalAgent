package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.chat.UtilityModel
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.LifeMapRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.schedule.BackgroundWork
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Lets the helper model write the [LifeMap], when the user asks, or after a weekly run of [MemoryTidier]. */
@Singleton
class LifeMapWriter
@Inject
constructor(
    private val map: LifeMapRepository,
    private val memories: MemoryRepository,
    private val settings: SettingsRepository,
    private val profile: ProfileRepository,
    private val resolver: TargetResolver,
    private val utility: UtilityModel,
    private val gateway: LlmGateway,
    private val work: BackgroundWork,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    enum class State { IDLE, WRITING, FAILED }

    private val _state = MutableStateFlow(State.IDLE)

    /** FAILED only after the user asked for it. */
    val state: StateFlow<State> = _state.asStateFlow()

    /** The user asked for it. Goes on when they leave the page or the app. */
    fun write() {
        if (!begin()) return
        scope.launch {
            var done = false
            try {
                val block: suspend () -> Unit = { done = replace() }
                if (!work.keep("life-map", block)) block()
            } finally {
                _state.value = if (done) State.IDLE else State.FAILED
            }
        }
    }

    /** Writes it again if the user wants that, there is one, and it is out of date. */
    suspend fun afterTidying() {
        val s = settings.settings.first()
        if (!s.lifeMapAuto || !s.memoryTidy || !s.memoryEnabled) return
        val view = LifeMap.view(map.observe().first(), memories.observeMemories().first())
        if (view?.changed != true || !begin()) return
        try {
            replace()
        } finally {
            _state.value = State.IDLE
        }
    }

    /** False while it is being written. */
    private fun begin(): Boolean {
        val now = _state.value
        return now != State.WRITING && _state.compareAndSet(now, State.WRITING)
    }

    /** True once the new map took the place of the old one, which stays after any failure. */
    private suspend fun replace(): Boolean {
        // What changes from here on is newer than the map.
        val start = clock.now()
        return try {
            val target = utility.targetFor(resolver.defaultTarget().target)
            val window = target.model.contextWindow ?: Int.MAX_VALUE
            val sent = LifeMap.chosen(memories.observeMemories().first(), start, window / 2)
            if (sent.isEmpty()) return false
            val answer =
                withTimeout(LIMIT_MS) {
                    gateway.complete(
                        target,
                        ChatRequest(
                            modelId = target.model.modelId,
                            system = LifeMap.system(MemoryExtractor.language(profile.profile.first())),
                            messages = listOf(LlmMessage.user(LifeMap.input(sent))),
                            maxOutputTokens = minOf(MAX_OUTPUT, ContextWindowPlanner.maxOutputTokens(target.model)),
                            reasoningEffort = UtilityModel.lowestEffort(target.model),
                            includeThinking = false
                        ),
                        UsagePurpose.LIFE_MAP
                    ).text
                }
            // Memories may have been changed, deleted or all forgotten in the meantime.
            val now = memories.observeMemories().first().associate { it.id to it.content }
            val same = sent.filter { now[it.id] == it.content }.mapTo(HashSet()) { it.id }
            val pages =
                LifeMap.sentences(answer, sent).map { (topic, list) ->
                    LifePage(topic, list.filter { same.containsAll(it.ids) }, target.model.displayName, start)
                }.filter { it.sentences.isNotEmpty() }
            if (pages.sumOf { it.sentences.size } < LifeMap.MIN_SENTENCES) return false
            map.replace(pages)
            true
        } catch (e: TimeoutCancellationException) {
            false
        } catch (e: LlmError) {
            false
        }
    }

    companion object {
        /** What one map is expected to cost, for the page. */
        const val TYPICAL_INPUT = 6_000
        const val TYPICAL_OUTPUT = 2_500

        const val LIMIT_MS = 120_000L
        private const val MAX_OUTPUT = 4_096
    }
}
