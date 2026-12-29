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
     * OpenAI's GPT-6 models take tools only through the Responses API (GPT-6 Sol and Luna only with effort `none`),
     * so none gets tools over Chat Completions on OpenAI's own API (PLAN §9.4.20).
     */
    fun toolsNeedResponses(provider: Provider, model: ModelConfig): Boolean =
        provider.apiFormat == ApiFormat.OPENAI_CHAT && ProviderHosts.isOpenAiApi(provider) &&
            isGpt6(model.modelId)

    /** A model of the GPT-6 family, `gpt-6-sol` as well as `gpt-6.2-sol`. */
    fun isGpt6(modelId: String): Boolean = GPT_6.containsMatchIn(modelId)

    private val GPT_6 = Regex("""^gpt-6(\.\d+)?-""")
}
