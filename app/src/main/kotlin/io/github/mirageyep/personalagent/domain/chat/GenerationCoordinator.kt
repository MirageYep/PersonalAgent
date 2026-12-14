package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs replies (PLAN §3.4). Work happens in the application scope, so leaving the chat screen does not stop it.
 *
 * Each turn first stores an assistant placeholder; every later outcome (missing key, network failure, stop, success)
 * ends up on that message. At most one reply per conversation is generated at a time.
 */
@Singleton
class GenerationCoordinator
@Inject
constructor(
    private val conversations: ConversationRepository,
    private val settings: SettingsRepository,
    private val profile: ProfileRepository,
    private val usage: UsageRepository,
    private val resolver: TargetResolver,
    private val gateway: LlmGateway,
    private val titles: TitleGenerator,
    private val clock: Clock,
    private val ids: IdGenerator,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    private val lock = Mutex()
    private val jobs = HashMap<String, Job>()

    private val _live = MutableStateFlow<Map<String, Message>>(emptyMap())

    /**
     * Latest reply per conversation, updated about every 50 ms while streaming. The final version stays until the
     * next reply starts, so a screen can show it until the database catches up.
     */
    val live: StateFlow<Map<String, Message>> = _live.asStateFlow()

    private val _windowStart = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Per conversation, the first message that still fit the model in the last request, when older ones were cut. */
    val windowStart: StateFlow<Map<String, String>> = _windowStart.asStateFlow()

    private data class Turn(val parentId: String, val discardId: String? = null)

    /** Creates a conversation from its first message and starts the reply. Returns the conversation id. */
    suspend fun startConversation(text: String): String = withContext(NonCancellable) {
        val s = settings.settings.first()
        val now = clock.now()
        val conversation =
            Conversation(
                id = ids.newId(),
                title = TitleGenerator.fallback(text),
                titleSource = TitleSource.AUTO,
                personaId = resolver.defaultPersona(s)?.id,
                modelOverrideRef = null,
                effortOverride = null,
                activeLeafId = null,
                pinned = false,
                archived = false,
                incognito = s.incognitoDefault,
                memoryCursorMessageId = null,
                createdAt = now,
                updatedAt = now,
                lastMessageAt = now
            )
        conversations.saveConversation(conversation)
        send(conversation.id, text)
        conversation.id
    }

    /** Adds a user message to the active branch and starts the reply. False when a reply is already running. */
    suspend fun send(conversationId: String, text: String): Boolean {
        if (text.isBlank()) return false
        return begin(conversationId) { conversation, all ->
            val id = ids.newId()
            conversations.saveMessage(
                Message(
                    id = id,
                    conversationId = conversationId,
                    parentId = ThreadPath.compute(all, conversation.activeLeafId).lastOrNull()?.id,
                    seq = conversations.nextSeq(conversationId),
                    role = MessageRole.USER,
                    status = MessageStatus.COMPLETE,
                    createdAt = clock.now(),
                    parts = listOf(MessagePart(ids.newId(), id, 0, PartType.TEXT, text.trim()))
                )
            )
            Turn(parentId = id)
        }
    }

    /**
     * Answers the same user message again. A failed reply without any text is replaced; one with partial text is kept
     * as a sibling variant.
     */
    suspend fun retry(conversationId: String, messageId: String): Boolean = begin(conversationId) { _, all ->
        val message = all.firstOrNull { it.id == messageId && it.role == MessageRole.ASSISTANT }
        message?.parentId?.let { parent -> Turn(parent, discardId = messageId.takeIf { message.text().isBlank() }) }
    }

    /** Stops the running reply, keeping what has arrived. */
    suspend fun stop(conversationId: String) = lock.withLock { jobs[conversationId] }?.cancel() ?: Unit

    private suspend fun begin(conversationId: String, prepare: suspend (Conversation, List<Message>) -> Turn?) =
        withContext(NonCancellable) {
            lock.withLock {
                jobs[conversationId]?.let { running ->
                    val streaming = _live.value[conversationId]?.status == MessageStatus.STREAMING
                    if (running.isActive && streaming) return@withLock false
                    running.join() // stopped or done, but still saving its result
                }
                val conversation = conversations.getConversation(conversationId) ?: return@withLock false
                val all = conversations.observeMessages(conversationId).first()
                val turn = prepare(conversation, all) ?: return@withLock false
                val now = clock.now()
                val placeholder =
                    Message(
                        id = ids.newId(),
                        conversationId = conversationId,
                        parentId = turn.parentId,
                        seq = conversations.nextSeq(conversationId),
                        role = MessageRole.ASSISTANT,
                        status = MessageStatus.STREAMING,
                        personaIdSnapshot = conversation.personaId,
                        createdAt = now
                    )
                conversations.saveMessage(placeholder)
                _live.update { it + (conversationId to placeholder) }
                conversations.updateConversation(conversationId) {
                    it.copy(activeLeafId = placeholder.id, lastMessageAt = now, updatedAt = now)
                }
                turn.discardId?.let { conversations.deleteMessage(it) }
                jobs[conversationId] = scope.launch { Reply(placeholder).run() }
                true
            }
        }

    /** One running reply. */
    private inner class Reply(private val placeholder: Message) {
        private val conversationId = placeholder.conversationId
        private val startedAt = clock.now()
        private val received = ResponseAccumulator(placeholder.id, ids)

        /** [placeholder] plus the provider and model, once they are known. */
        private var base = placeholder
        private var chat: ChatTarget? = null
        private var userText = ""
        private var firstExchange = false
        private var finished = false

        suspend fun run() {
            try {
                val request = prepare()
                val target = checkNotNull(chat).target
                coroutineScope {
                    val ticker = launch { publishWhileStreaming() }
                    gateway.stream(target, request, UsagePurpose.CHAT).collect { received.add(it, clock.now()) }
                    ticker.cancel()
                }
                finish(MessageStatus.COMPLETE)
            } catch (e: CancellationException) {
                finish(MessageStatus.CANCELLED)
                throw e
            } catch (e: LlmError) {
                finish(MessageStatus.ERROR, e)
            } catch (e: Exception) {
                finish(MessageStatus.ERROR, LlmError.Unknown(ErrorDetails(providerMessage = e.message), e))
            }
        }

        private suspend fun prepare(): ChatRequest {
            val conversation = conversations.getConversation(conversationId) ?: throw LlmError.NoModel()
            val resolved = resolver.resolve(conversation)
            chat = resolved
            val model = resolved.target.model
            base =
                placeholder.copy(
                    providerId = model.providerId,
                    modelRef = model.id,
                    modelIdSnapshot = model.modelId,
                    providerNameSnapshot = resolved.target.provider.provider.name,
                    personaIdSnapshot = resolved.persona?.id
                )
            _live.update { it + (conversationId to base) }

            val path =
                ThreadPath.compute(conversations.observeMessages(conversationId).first(), placeholder.parentId)
            userText = path.lastOrNull()?.text().orEmpty()
            firstExchange = path.size == 1

            val about = profile.profile.first()
            val zone = PromptBuilder.zone(about)
            val system =
                PromptBuilder.system(
                    PromptContext(
                        resolved.persona,
                        about,
                        zone,
                        Locale.getDefault().toLanguageTag(),
                        conversation.incognito
                    )
                )
            val history =
                path.filter { it.text().isNotBlank() }.map { m ->
                    m.id to
                        if (m.role == MessageRole.USER) {
                            LlmMessage.user(PromptBuilder.userTurn(m.text(), m.createdAt, zone))
                        } else {
                            LlmMessage.assistant(m.text())
                        }
                }
            val maxOutput = ContextWindowPlanner.maxOutputTokens(model)
            val first =
                ContextWindowPlanner.firstIncluded(history.map { it.second }, system, model.contextWindow, maxOutput)
            _windowStart.update {
                if (first > 0) it + (conversationId to history[first].first) else it - conversationId
            }
            return ChatRequest(
                modelId = model.modelId,
                system = system,
                messages = mergeSameRole(history.drop(first).map { it.second }),
                maxOutputTokens = maxOutput,
                temperature = model.defaults.temperature.takeIf { model.capabilities.temperature },
                reasoningEffort = resolved.effort,
                includeThinking = settings.settings.first().showThinking && model.defaults.showThinking,
                // Allowed outside tool loops; keeps edits, trimming and persona changes from invalidating it (DEC-008).
                replayThinking = false
            )
        }

        private suspend fun publishWhileStreaming() {
            var published = 0
            var saved = 0
            var tick = 0
            while (true) {
                delay(UI_INTERVAL_MS)
                tick++
                val version = received.version
                if (version != published) {
                    published = version
                    _live.update { it + (conversationId to snapshot()) }
                }
                if (tick % DB_EVERY_TICKS == 0 && version != saved) {
                    saved = version
                    persist(snapshot())
                }
            }
        }

        private fun snapshot() =
            base.copy(parts = received.parts(), ttftMs = received.firstTextAt?.let { it - startedAt })

        /** Runs once, to the end, even when the job was cancelled. */
        private suspend fun finish(status: MessageStatus, error: LlmError? = null) = withContext(NonCancellable) {
            if (finished) return@withContext
            finished = true
            val now = clock.now()
            val target = chat?.target
            val tokens = received.usage
            val cost = CostCalculator.cost(tokens, target?.model?.pricing)
            val message =
                snapshot().copy(
                    status = status,
                    completedAt = now,
                    durationMs = now - startedAt,
                    usage = tokens,
                    costUsd = cost,
                    stopReason = received.stopReason,
                    errorCode = error?.code,
                    errorMessage = error?.details?.providerMessage?.let { Redactor.redact(it).take(MAX_ERROR_CHARS) }
                )
            persist(message)
            _live.update { it + (conversationId to message) }
            if (tokens != null && target != null) {
                usage.record(
                    UsageEvent(
                        id = ids.newId(),
                        at = now,
                        purpose = UsagePurpose.CHAT,
                        providerId = target.provider.provider.id,
                        modelIdSnapshot = target.model.modelId,
                        conversationId = conversationId,
                        usage = tokens,
                        costUsd = cost
                    )
                )
            }
            conversations.updateConversation(conversationId) {
                it.copy(
                    lastMessageAt = now,
                    updatedAt = now,
                    totalInTokens = it.totalInTokens + (tokens?.inputTokens ?: 0),
                    totalOutTokens = it.totalOutTokens + (tokens?.outputTokens ?: 0),
                    totalCostUsd = it.totalCostUsd + (cost ?: 0.0)
                )
            }
            val reply = message.text()
            if (status == MessageStatus.COMPLETE && firstExchange && target != null && reply.isNotBlank()) {
                scope.launch { titles.generate(conversationId, target, userText, reply) }
            }
        }

        /**
         * Saving fails when the provider, model or whole conversation was deleted while the reply streamed (foreign
         * keys). Keep the text without the links when possible; otherwise there is nothing left to save to.
         */
        private suspend fun persist(message: Message) {
            for (candidate in listOf(message, message.copy(providerId = null, modelRef = null))) {
                try {
                    return conversations.saveMessage(candidate)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    continue
                }
            }
        }
    }

    companion object {
        const val UI_INTERVAL_MS = 50L
        const val DB_INTERVAL_MS = 300L
        private const val DB_EVERY_TICKS = (DB_INTERVAL_MS / UI_INTERVAL_MS).toInt()
        private const val MAX_ERROR_CHARS = 500

        /** Failed replies leave user messages back to back; some local chat templates reject that. */
        private fun mergeSameRole(messages: List<LlmMessage>): List<LlmMessage> {
            val out = ArrayList<LlmMessage>()
            for (m in messages) {
                val last = out.lastOrNull()
                if (last != null && last.role == m.role && m.role != LlmRole.TOOL) {
                    val text = (last.parts + m.parts).filterIsInstance<LlmPart.Text>().joinToString("\n\n") { it.text }
                    val rest = (last.parts + m.parts).filter { it !is LlmPart.Text }
                    out[out.lastIndex] = LlmMessage(m.role, rest + LlmPart.Text(text))
                } else {
                    out += m
                }
            }
            return out
        }
    }
}

/** The visible answer (or question) text, without thinking. */
fun Message.text(): String = parts.filter { it.type == PartType.TEXT }.joinToString("\n\n") { it.text.orEmpty() }
