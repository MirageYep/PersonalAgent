package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import org.junit.Test

class ToolSupportTest {
    private val openAi =
        testProvider(name = "OpenAI", presetId = "openai")
            .copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "https://api.openai.com/v1")

    private fun model(id: String) = testModel(modelId = id, capabilities = ModelCapabilities(tools = true))

    @Test
    fun `every GPT-6 model needs Responses on OpenAI's API`() {
        listOf(
            "gpt-6.3-astra",
            "gpt-6-astra",
            "gpt-6.2-sol",
            "gpt-6.2-astra",
            "gpt-6.1-sol",
            "gpt-6.1-terra",
            "gpt-6-sol",
            "gpt-6-luna",
            "gpt-6.3-astra-2026-11-01"
        ).forEach {
            assertWithMessage(it).that(ToolSupport.toolsNeedResponses(openAi, model(it))).isTrue()
            assertWithMessage(it).that(ToolSupport.canUseTools(openAi, model(it))).isFalse()
        }
    }

    @Test
    fun `other models, hosts and formats keep their tools`() {
        listOf("gpt-5.6-sol", "gpt-60-mini", "openai/gpt-6.3-astra").forEach {
            assertWithMessage(it).that(ToolSupport.canUseTools(openAi, model(it))).isTrue()
        }
        val router = openAi.copy(presetId = "openrouter", baseUrl = "https://openrouter.ai/api/v1")
        assertThat(ToolSupport.canUseTools(router, model("gpt-6.3-astra"))).isTrue()
        val responses = openAi.copy(apiFormat = ApiFormat.OPENAI_RESPONSES)
        assertThat(ToolSupport.canUseTools(responses, model("gpt-6.3-astra"))).isTrue()
        val byHost = openAi.copy(presetId = null)
        assertThat(ToolSupport.canUseTools(byHost, model("gpt-6.3-astra"))).isFalse()
    }

    @Test
    fun `a model without the Tools capability never gets tools`() {
        assertThat(ToolSupport.canUseTools(null, testModel())).isFalse()
        assertThat(ToolSupport.canUseTools(null, model("gpt-6.3-astra"))).isTrue()
    }
}
