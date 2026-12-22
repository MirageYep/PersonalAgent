package io.github.mirageyep.personalagent.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.core.network.AndroidLanAccess
import io.github.mirageyep.personalagent.data.llm.HttpClientFactory
import io.github.mirageyep.personalagent.data.llm.LlmGatewayImpl
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.data.llm.gemini.GeminiInteractionsAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiChatAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.LanAccess
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.ktor.client.HttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object LlmModule {
    @Provides
    @Singleton
    fun httpClient(): HttpClient = HttpClientFactory.create(debugLogging = BuildConfig.DEBUG)

    @Provides
    @Singleton
    fun lanAccess(@ApplicationContext context: Context): LanAccess = AndroidLanAccess(context)

    @Provides
    @Singleton
    fun gateway(
        client: HttpClient,
        lanAccess: LanAccess,
        usage: UsageRepository,
        clock: Clock,
        ids: IdGenerator
    ): LlmGateway = LlmGatewayImpl(
        adapters =
            listOf(
                AnthropicAdapter(client),
                OpenAiChatAdapter(client),
                OpenAiResponsesAdapter(client),
                GeminiInteractionsAdapter(client)
            ),
        lanAccess = lanAccess,
        usage = usage,
        clock = clock,
        ids = ids
    )
}
