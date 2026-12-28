package io.github.mirageyep.personalagent.feature.onboarding

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.feature.providers.ImportInbox
import io.github.mirageyep.personalagent.navigation.AppViewModel
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val settings = MemSettings()
    private val profile = MemProfile()
    private val providers = MemProviders()
    private val models = MemModels()
    private val conversations = MemConversations()
    private val saved = SavedStateHandle()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel() =
        OnboardingViewModel(saved, MemCatalog(), providers, models, settings, profile).also { vm ->
            backgroundScope.launch { vm.state.collect {} }
        }

    @Test
    fun `walks through the steps and stays inside them`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.step).isEqualTo(OnboardingStep.WELCOME)
        vm.back()
        assertThat(vm.state.value.step).isEqualTo(OnboardingStep.WELCOME)
        vm.next()
        assertThat(vm.state.value.step).isEqualTo(OnboardingStep.CONNECT)
        // The process can be killed while the user fetches a key from another app.
        assertThat(viewModel().state.value.step).isEqualTo(OnboardingStep.CONNECT)
        vm.next()
        vm.next()
        assertThat(vm.state.value.step).isEqualTo(OnboardingStep.ABOUT)
        assertThat(settings.settings.value.onboardingDone).isFalse()
        vm.finish()
        assertThat(settings.settings.value.onboardingDone).isTrue()
    }

    @Test
    fun `shows what was connected`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.connected).isEmpty()
        providers.saveProvider(testProvider())
        models.saveModels(listOf(testModel()))
        assertThat(vm.state.value.connected).containsExactly("Anthropic")
        assertThat(vm.state.value.defaultModel).isNull()
        settings.update { it.copy(activeModelRef = "m1") }
        assertThat(vm.state.value.defaultModel).isEqualTo("Claude Sonnet 5.5")
    }

    @Test
    fun `presets kept for old providers are not offered`() = runTest(dispatcher) {
        fun preset(id: String, hidden: Boolean = false) = ProviderPreset(
            id = id,
            name = id,
            category = "official",
            apiFormat = ApiFormat.OPENAI_CHAT,
            baseUrl = "https://$id.example/v1",
            auth = PresetAuth(AuthScheme.BEARER),
            hidden = hidden
        )
        val catalog = MemCatalog(PresetCatalog(1, "test", listOf(preset("new"), preset("old", hidden = true))))
        val vm = OnboardingViewModel(saved, catalog, providers, models, settings, profile)
        backgroundScope.launch { vm.state.collect {} }
        assertThat(vm.state.value.presets.map { it.id }).containsExactly("new")
    }

    @Test
    fun `about you is saved while typing and keeps what was there`() = runTest(dispatcher) {
        profile.update { UserProfile(location = "Berlin") }
        val vm = viewModel()
        assertThat(vm.state.value.profile.location).isEqualTo("Berlin")
        vm.setProfile(vm.state.value.profile.copy(preferredName = "Alex"))
        assertThat(profile.profile.first()).isEqualTo(UserProfile(preferredName = "Alex", location = "Berlin"))
    }

    @Test
    fun `the steps are offered only when nothing is set up`() = runTest(dispatcher) {
        val journal = ChatWorld(backgroundScope) { 0 }.journal

        fun fresh() =
            AppViewModel(settings, providers, conversations, ImportInbox { "id" }, journal).state.value!!.fresh
        assertThat(fresh()).isTrue()
        conversations.saveConversation(testConversation("c", 1).copy(archived = true))
        assertThat(fresh()).isFalse()
        conversations.deleteConversation("c")
        providers.saveProvider(testProvider())
        assertThat(fresh()).isFalse()
        providers.deleteProvider("p1")
        assertThat(fresh()).isTrue()
        settings.update { it.copy(onboardingDone = true) }
        assertThat(fresh()).isFalse()
    }
}
