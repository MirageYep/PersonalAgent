package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider

/** Where a model's Tools capability does not hold (PLAN §9.4.10). */
object ToolSupport {
    /** Whether the model can be offered tools through this provider. */
    fun canUseTools(provider: Provider?, model: ModelConfig): Boolean =
        model.capabilities.tools && (provider == null || !toolsNeedResponses(provider, model))

    /**
     * OpenAI's GPT-6 Astra and GPT-6.1+ Sol take tools only through the Responses API, so they get none over Chat
     * Completions on OpenAI's own API (until Phase 9b's adapter).
     */
    fun toolsNeedResponses(provider: Provider, model: ModelConfig): Boolean =
        provider.apiFormat == ApiFormat.OPENAI_CHAT && ProviderHosts.isOpenAiApi(provider) &&
            RESPONSES_ONLY.containsMatchIn(model.modelId)

    private val RESPONSES_ONLY = Regex("""^gpt-6(\.\d+)?-astra\b|^gpt-6\.[1-9]\d*-sol\b""")
}
