package io.github.mirageyep.personalagent.data.llm.openai

import io.github.mirageyep.personalagent.data.llm.HttpSupport
import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.ktor.client.HttpClient

/** `GET {base}{modelsPath}` for both OpenAI formats: `data`, `models` or a bare array of model objects. */
internal suspend fun listOpenAiModels(client: HttpClient, provider: ResolvedProvider): List<RemoteModel> {
    val url = UrlPolicy.join(provider.provider.baseUrl, provider.provider.options.modelsPath)
    val root =
        parseJsonOrNull(HttpSupport.getJson(client, url, provider))
            ?: throw LlmError.Parse("Model list is not JSON")
    val items =
        root.obj()?.arr("data") ?: root.obj()?.arr("models") ?: root.arr()
            ?: throw LlmError.Parse("Model list has no data")
    return items.mapNotNull { it.obj()?.let(OpenAiChatAdapter::parseModel) }
}
