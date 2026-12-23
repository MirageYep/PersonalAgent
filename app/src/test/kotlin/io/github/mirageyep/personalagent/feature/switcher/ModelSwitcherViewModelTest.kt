package io.github.mirageyep.personalagent.feature.switcher

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelSwitcherViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a chat whose persona was deleted marks the model that will answer`() = runTest(dispatcher) {
        val conversations = MemConversations()
        val providers = MemProviders(testProvider())
        val models = MemModels(testModel("default"), testModel("companion's"))
        val personas =
            MemPersonas(
                BuiltinPersonas.all(0).map { if (it.isDefault) it.copy(preferredModelRef = "companion's") else it }
            )
        val settings = MemSettings(AppSettings(activeModelRef = "default"))
        val thread = testConversation("c1", 0) // without a persona
        conversations.saveConversation(thread)

        val vm = ModelSwitcherViewModel("c1", providers, models, personas, conversations, settings)
        val marked = vm.state.first { !it.loading }.thread?.ref
        val answers = TargetResolver(providers, models, personas, settings).resolve(thread).target.model.id
        assertThat(answers).isEqualTo("companion's")
        assertThat(marked).isEqualTo(answers)
    }
}
