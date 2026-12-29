package io.github.mirageyep.personalagent.domain.threads

import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A chat with the names of who answers in it next, after every fallback. */
data class ThreadDetails(val chat: Conversation, val persona: String?, val model: String?, val effort: ReasoningEffort?)

/** For the place where the chats are managed. */
class ThreadDetailsReader
@Inject
constructor(
    private val threads: ThreadActions,
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val personas: PersonaRepository,
    private val settings: SettingsRepository
) {
    /** Null when the chat is gone or waits to be deleted. */
    fun observe(id: String): Flow<ThreadDetails?> = combine(
        threads.observeChat(id),
        settings.settings,
        personas.observePersonas(),
        models.observeModels(),
        providers.observeProviders()
    ) { chat, s, people, ms, ps ->
        if (chat == null) return@combine null
        val next =
            TargetSelection.next(chat.personaId, chat.modelOverrideRef, chat.effortOverride, s, people, ms, ps)
        ThreadDetails(
            chat,
            persona = people.firstOrNull { it.id == next.personaId }?.name,
            model = ms.firstOrNull { it.id == next.modelRef }?.displayName,
            effort = next.effort
        )
    }
}
