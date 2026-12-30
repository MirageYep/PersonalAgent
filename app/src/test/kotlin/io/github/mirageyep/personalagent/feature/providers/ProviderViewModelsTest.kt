package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.core.security.SecretNames
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.provider.DraftError
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.HeaderDraft
import io.github.mirageyep.personalagent.domain.provider.ImportError
import io.github.mirageyep.personalagent.domain.provider.ImportResult
import io.github.mirageyep.personalagent.domain.provider.ModelEntry
import io.github.mirageyep.personalagent.domain.provider.withCode
import io.github.mirageyep.personalagent.domain.provider.withModel
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.FakeSecretStore
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** ViewModel behavior against real Room/DataStore repositories, an in-memory SecretStore and a fake gateway. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class ProviderViewModelsTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject lateinit var providers: ProviderRepository

    @Inject lateinit var models: ModelRepository

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var catalog: CatalogRepository

    @Inject lateinit var gateway: FakeLlmGateway

    @Inject lateinit var secrets: FakeSecretStore

    private var n = 0
    private val ids = IdGenerator { "id${n++}" }
    private val clock = Clock { 1_000_000L }

    @Before
    fun setUp() {
        hilt.inject()
        Dispatchers.setMain(Dispatchers.Default)
    }

    private val viewModels = mutableListOf<ViewModel>()

    private fun <T : ViewModel> T.tracked(): T = also { viewModels += it }

    /** Waits for the view models to end: anything still running would meet the next test's main dispatcher. */
    @After
    fun tearDown() {
        runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        Dispatchers.resetMain()
    }

    private fun <T> Flow<T>.await(predicate: (T) -> Boolean): T = runBlocking {
        withTimeout(5_000) { first(predicate) }
    }

    private fun editor(target: EditorTarget) =
        ProviderEditorViewModel(target, providers, models, settings, catalog, gateway, clock, ids).tracked()

    private val inbox = ImportInbox(ids)

    private fun importing(text: String) = importPage(inbox.put(text))

    private fun importPage(id: String) =
        ImportViewModel(id, inbox, providers, models, catalog, clock, ids).tracked().also { vm ->
            vm.state.await { it.result != null }
        }

    /** What the page does next: opens the models of this provider, or the providers when null. */
    private fun ImportViewModel.confirmed(): String? {
        confirm()
        return runBlocking { withTimeout(5_000) { doneFlow.first() } }
    }

    private fun ProviderEditorViewModel.saveAndWait(): EditorEvent.Saved {
        state.await { !it.loading }
        save()
        return runBlocking { withTimeout(5_000) { eventFlow.first() } } as EditorEvent.Saved
    }

    @Test
    fun `new provider from a preset - key goes to the SecretStore, suggestions seeded, default set`() {
        val vm = editor(EditorTarget(presetId = "anthropic"))
        vm.state.await { !it.loading }
        vm.edit(DraftField.API_KEY) { it.copy(apiKeyInput = " sk-test-anthropic-9876 ") }
        val saved = vm.saveAndWait()
        assertThat(saved.isNew).isTrue()

        val p = runBlocking { providers.getProvider(saved.providerId)!! }
        assertThat(p.hasApiKey).isTrue()
        assertThat(p.options.anthropicVersion).isEqualTo("2026-10-21")
        assertThat(secrets.snapshot[SecretNames.providerKey(p.id)]).isEqualTo("sk-test-anthropic-9876")
        val rows = models.observeModels(p.id).await { it.isNotEmpty() }
        assertThat(rows.map { it.modelId }).containsAtLeast("claude-sonnet-5-5", "claude-opus-5-5")
        // Catalog data fills in what the preset suggestion lacks.
        assertThat(rows.first { it.modelId == "claude-opus-5-5" }.pricing?.inputPerMTok).isEqualTo(4.0)
        val s = settings.settings.await { it.activeModelRef != null }
        assertThat(rows.single { it.id == s.activeModelRef }.modelId).isEqualTo("claude-sonnet-5-5")
    }

    @Test
    fun `validation blocks saving and nothing is written`() {
        val vm = editor(EditorTarget(customFormat = ApiFormat.OPENAI_CHAT))
        vm.state.await { !it.loading }
        assertThat(vm.state.value.errors).isEmpty() // nothing touched yet
        vm.edit(DraftField.BASE_URL) { it.copy(baseUrl = "http://api.example.com/v1") }
        assertThat(vm.state.value.errors).containsExactly(DraftField.BASE_URL, DraftError.INSECURE_HTTP)
        vm.save()
        val errors = vm.state.await { it.errors.size > 1 }.errors
        assertThat(errors).containsEntry(DraftField.NAME, DraftError.REQUIRED)
        assertThat(errors).containsEntry(DraftField.API_KEY, DraftError.REQUIRED)
        // Each time the form shows the first of them.
        assertThat(vm.state.value.refused).isEqualTo(1)
        runBlocking { vm.test().join() }
        assertThat(vm.state.value.refused).isEqualTo(2)
        assertThat(runBlocking { providers.observeProviders().first() }).isEmpty()
    }

    @Test
    fun `editing - masked key, secret headers stored apart, key removed when auth becomes none`() {
        val first = editor(EditorTarget(customFormat = ApiFormat.OPENAI_CHAT))
        first.state.await { !it.loading }
        first.edit {
            it.copy(
                name = "Gateway",
                baseUrl = "https://gw.example.com/v1",
                apiKeyInput = "sk-test-gw-5555",
                headers = listOf(
                    HeaderDraft("X-Team", "cupcake"),
                    HeaderDraft("X-Token", "sk-test-header", secret = true)
                )
            )
        }
        val id = first.saveAndWait().providerId
        val p = runBlocking { providers.getProvider(id)!! }
        assertThat(
            p.headers
        ).containsExactly(HeaderSpec("X-Team", "cupcake"), HeaderSpec("X-Token", null, true)).inOrder()
        assertThat(secrets.snapshot[SecretNames.header(id, "X-Token")]).isEqualTo("sk-test-header")

        val second = editor(EditorTarget(providerId = id))
        val loaded = second.state.await { !it.loading }.draft
        assertThat(loaded.apiKeyInput).isEmpty()
        assertThat(loaded.storedKeyLast4).isEqualTo("5555")
        assertThat(loaded.headers.last().hasStoredSecret).isTrue()
        second.edit { it.copy(authScheme = AuthScheme.NONE, headers = it.headers.dropLast(1)) }
        assertThat(second.saveAndWait().isNew).isFalse()
        assertThat(secrets.snapshot.keys.filter { it.contains(id) }).isEmpty()
        assertThat(runBlocking { providers.getProvider(id)!! }.hasApiKey).isFalse()
    }

    @Test
    fun `the Responses format and its web search choice survive a save, and the key scheme follows`() {
        val vm = editor(EditorTarget(customFormat = ApiFormat.ANTHROPIC_MESSAGES))
        vm.state.await { !it.loading }
        vm.edit { it.copy(name = "OpenAI relay", baseUrl = "https://relay.example.com/v1", apiKeyInput = "sk-test-r") }
        vm.setFormat(ApiFormat.OPENAI_RESPONSES)
        assertThat(vm.state.value.draft.authScheme).isEqualTo(AuthScheme.BEARER)
        vm.edit { it.copy(webSearch = false) }
        val id = vm.saveAndWait().providerId
        val p = runBlocking { providers.getProvider(id)!! }
        assertThat(p.apiFormat).isEqualTo(ApiFormat.OPENAI_RESPONSES)
        assertThat(p.options.webSearch).isFalse()
        assertThat(p.authScheme).isEqualTo(AuthScheme.BEARER)
    }

    @Test
    fun `a saved Gemini provider switches to Google's own API and back, with its key and models`() {
        val google = "https://generativelanguage.googleapis.com/v1beta"
        val made = editor(EditorTarget(presetId = "gemini-openai"))
        made.state.await { !it.loading }
        made.edit { it.copy(apiKeyInput = "sk-test-g") }
        val id = made.saveAndWait().providerId
        val before = models.observeModels(id).await { it.isNotEmpty() }
        assertThat(runBlocking { providers.getProvider(id)!! }.apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)

        val vm = editor(EditorTarget(providerId = id))
        vm.state.await { !it.loading }
        vm.setFormat(ApiFormat.GEMINI_INTERACTIONS)
        vm.saveAndWait()
        val p = runBlocking { providers.getProvider(id)!! }
        assertThat(listOf(p.apiFormat, p.baseUrl, p.authScheme, p.presetId))
            .containsExactly(ApiFormat.GEMINI_INTERACTIONS, google, AuthScheme.X_GOOG_API_KEY, "gemini").inOrder()
        assertThat(secrets.snapshot[SecretNames.providerKey(id)]).isEqualTo("sk-test-g")
        assertThat(runBlocking { models.observeModels(id).first() }).isEqualTo(before)

        vm.setFormat(ApiFormat.OPENAI_CHAT)
        vm.saveAndWait()
        val back = runBlocking { providers.getProvider(id)!! }
        assertThat(listOf(back.apiFormat, back.baseUrl, back.authScheme, back.presetId))
            .containsExactly(ApiFormat.OPENAI_CHAT, "$google/openai", AuthScheme.BEARER, "gemini-openai").inOrder()
    }

    @Test
    fun `Google Gemini is offered once, on its own API, with limits and prices`() {
        val list = ProvidersViewModel(providers, models, settings, catalog, gateway, clock, ids).tracked()
        val presets = list.state.await { it.presets.isNotEmpty() }.presets
        assertThat(presets.filter { it.name == "Google Gemini" }.map { it.id }).containsExactly("gemini")

        val vm = editor(EditorTarget(presetId = "gemini"))
        vm.state.await { !it.loading }
        vm.edit { it.copy(apiKeyInput = "sk-test-g") }
        val rows = models.observeModels(vm.saveAndWait().providerId).await { it.isNotEmpty() }
        assertThat(rows.map { it.modelId })
            .containsExactly("gemini-helium", "gemini-4-neon", "gemini-4-carbon", "gemini-3.5-flash-lite").inOrder()
        assertThat(rows.first().maxOutputTokens).isEqualTo(65_536)
        assertThat(rows.first().pricing!!.cacheReadPerMTok).isEqualTo(0.075)
    }

    private fun level(value: String) = ReasoningEffort.of(value)!!

    private fun saved(providerId: String) = runBlocking { models.observeModels(providerId).first() }

    private fun ProviderEditorViewModel.add(id: String) {
        edit { it.copy(newModelId = id) }
        addModel()
    }

    @Test
    fun `models written into the form are saved with their own levels, and the first becomes the default`() {
        val vm = editor(EditorTarget(customFormat = ApiFormat.OPENAI_CHAT))
        assertThat(vm.state.await { !it.loading }.draft.models).isEmpty()
        vm.edit { it.copy(name = "Relay", baseUrl = "https://relay.example.com/v1", apiKeyInput = "sk-test-r") }
        vm.add(" my-model ")
        vm.edit(DraftField.MODELS) { d ->
            d.withModel("my-model") {
                it.copy(levels = listOf(level("turbo"), level("slow")), default = level("turbo"))
            }
        }
        // Known by its ID, and not confirmed with Add.
        vm.edit { it.copy(newModelId = "claude-opus-5-6") }
        val id = vm.saveAndWait().providerId

        val (own, opus) = saved(id).sortedBy { it.sortOrder }
        assertThat(own.modelId).isEqualTo("my-model")
        assertThat(own.capabilities.offeredEfforts).containsExactly(level("turbo"), level("slow")).inOrder()
        assertThat(own.defaults.reasoningEffort).isEqualTo(level("turbo"))
        assertThat(own.source).isEqualTo(ModelSource.MANUAL)
        assertThat(opus.modelId).isEqualTo("claude-opus-5-6")
        assertThat(opus.displayName).isEqualTo("Claude Opus 5.6")
        assertThat(opus.capabilities.offeredEfforts).contains(ReasoningEffort.XHIGH)
        assertThat(runBlocking { settings.settings.first() }.activeModelRef).isEqualTo(own.id)
    }

    @Test
    fun `the suggestions of a preset can be changed as code before they are saved`() {
        val vm = editor(EditorTarget(presetId = "anthropic"))
        vm.state.await { !it.loading }
        vm.edit { it.copy(apiKeyInput = "sk-test-a") }
        vm.showCode(true)
        assertThat(vm.state.value.draft.modelsCode).contains("\"id\": \"claude-sonnet-5-5\"")
        val code = """[{"id": "claude-opus-5-5", "thinkingLevels": ["low", "own"], "defaultLevel": "own"}]"""
        vm.edit(DraftField.MODELS) { it.withCode(code) }
        val row = saved(vm.saveAndWait().providerId).single()
        assertThat(row.capabilities.offeredEfforts).containsExactly(ReasoningEffort.LOW, level("own")).inOrder()
        assertThat(row.defaults.reasoningEffort).isEqualTo(level("own"))
        // What the code does not mention is known all the same.
        assertThat(row.displayName).isEqualTo("Claude Opus 5.5")
        assertThat(row.pricing?.inputPerMTok).isEqualTo(4.0)
        assertThat(row.source).isEqualTo(ModelSource.PRESET)
        assertThat(runBlocking { settings.settings.first() }.activeModelRef).isEqualTo(row.id)
    }

    @Test
    fun `editing a provider changes only the models that are different, and deletes none`() {
        val made = editor(EditorTarget(presetId = "anthropic"))
        made.state.await { !it.loading }
        made.edit { it.copy(apiKeyInput = "sk-test-a") }
        val id = made.saveAndWait().providerId
        val before = saved(id).associateBy { it.modelId }
        val off = before.getValue("claude-haiku-5-5").copy(enabled = false)
        runBlocking { models.saveModels(listOf(off)) }

        val vm = editor(EditorTarget(providerId = id))
        val shown = vm.state.await { !it.loading }.draft
        assertThat(shown.models.map { it.id })
            .containsExactly("claude-sonnet-5-5", "claude-opus-5-5", "claude-fable-5-2").inOrder()
        assertThat(shown.savedModels).isEqualTo(shown.models)
        vm.showCode(true)
        vm.edit(DraftField.MODELS) {
            it.withCode("""[{"id": "claude-opus-5-5", "thinkingLevels": ["max"]}, {"id": "new"}]""")
        }
        vm.saveAndWait()

        val after = saved(id).associateBy { it.modelId }
        assertThat(after.keys - before.keys).containsExactly("new")
        assertThat(after.getValue("new").sortOrder).isGreaterThan(before.values.maxOf { it.sortOrder })
        val opus = before.getValue("claude-opus-5-5")
        assertThat(after.getValue("claude-opus-5-5"))
            .isEqualTo(
                opus.copy(capabilities = opus.capabilities.copy(reasoningEfforts = listOf(ReasoningEffort.MAX)))
            )
        assertThat(after.getValue("claude-haiku-5-5")).isEqualTo(off)
        for (other in listOf("claude-sonnet-5-5", "claude-fable-5-2")) {
            assertThat(after[other]).isEqualTo(before[other])
        }
        // The form knows now what is saved.
        assertThat(vm.state.value.draft.savedModels.map { it.id }).contains("new")
    }

    @Test
    fun `a model that was switched off comes back as it was when its ID is added`() {
        val made = editor(EditorTarget(customFormat = ApiFormat.OPENAI_CHAT))
        made.state.await { !it.loading }
        made.edit { it.copy(name = "Relay", baseUrl = "https://relay.example.com/v1", apiKeyInput = "sk-test-r") }
        val mine = ModelEntry("mine", "My model", listOf(level("turbo"), level("HIGH")), level("HIGH"))
        made.edit(DraftField.MODELS) { it.copy(models = listOf(mine)) }
        val id = made.saveAndWait().providerId
        val row = saved(id).single()
        runBlocking {
            models.saveModels(listOf(row.copy(enabled = false)))
            settings.update { it.copy(activeModelRef = null) }
        }

        val vm = editor(EditorTarget(providerId = id))
        assertThat(vm.state.await { !it.loading }.draft.models).isEmpty()
        vm.add("mine")
        assertThat(vm.state.value.draft.models).containsExactly(mine)
        vm.saveAndWait()
        assertThat(saved(id)).containsExactly(row)
        // It is the only one that can answer, as after the first time.
        assertThat(runBlocking { settings.settings.first() }.activeModelRef).isEqualTo(row.id)
    }

    @Test
    fun `code with a mistake keeps the form open and unsaved, and only looking at it changes nothing`() {
        val vm = editor(EditorTarget(presetId = "anthropic"))
        val start = vm.state.await { !it.loading }
        vm.showCode(true)
        vm.showCode(false)
        assertThat(vm.state.value).isEqualTo(start)

        vm.edit { it.copy(apiKeyInput = "sk-test-a") }
        vm.showCode(true)
        vm.edit(DraftField.MODELS) { it.withCode("[{") }
        assertThat(vm.state.value.errors).containsExactly(DraftField.MODELS, DraftError.INVALID_JSON)
        vm.showCode(false)
        assertThat(vm.state.value.draft.modelsCode).isEqualTo("[{")
        runBlocking { vm.save().join() }
        assertThat(runBlocking { providers.observeProviders().first() }).isEmpty()

        // A second tap on "Code" does not write the text anew.
        vm.edit(DraftField.MODELS) { it.withCode("[ ]") }
        vm.showCode(true)
        assertThat(vm.state.value.draft.modelsCode).isEqualTo("[ ]")
        vm.showCode(false)
        assertThat(vm.state.value.draft.models).isEmpty()
        assertThat(saved(vm.saveAndWait().providerId)).isEmpty()
    }

    @Test
    fun `the test of a new provider asks a model of the form`() {
        fun probe(target: EditorTarget, change: ProviderEditorViewModel.() -> Unit): String? {
            val vm = editor(target)
            vm.state.await { !it.loading }
            vm.edit { it.copy(name = "A", baseUrl = "https://a.example/v1", apiKeyInput = "sk-test-a") }
            vm.change()
            runBlocking { vm.test().join() }
            return gateway.probes.last()
        }
        val custom = EditorTarget(customFormat = ApiFormat.OPENAI_CHAT)
        assertThat(probe(custom) {}).isNull()
        assertThat(probe(custom) { add("mine") }).isEqualTo("mine")
        val preset = EditorTarget(presetId = "anthropic")
        assertThat(probe(preset) {}).isEqualTo("claude-sonnet-5-5")
        assertThat(probe(preset) { edit { it.copy(models = it.models.drop(1)) } }).isEqualTo("claude-opus-5-5")
    }

    @Test
    fun `testing a draft uses the typed key and stored secrets without saving`() {
        gateway.testStatus = ConnectionStatus.AUTH_FAILED
        val vm = editor(EditorTarget(presetId = "openrouter"))
        vm.state.await { !it.loading }
        vm.edit(DraftField.API_KEY) { it.copy(apiKeyInput = "sk-test-typed") }
        vm.test()
        val result = vm.state.await { it.testResult != null }.testResult!!
        assertThat(result.status).isEqualTo(ConnectionStatus.AUTH_FAILED)
        assertThat(gateway.tested.single().apiKey).isEqualTo("sk-test-typed")
        assertThat(runBlocking { providers.observeProviders().first() }).isEmpty()
        // The call counts for the provider that is saved afterwards.
        assertThat(vm.saveAndWait().providerId).isEqualTo(gateway.tested.single().provider.id)
    }

    @Test
    fun `models - fetch merges, apply saves, missing ids are flagged and kept, failures fall back`() {
        val vm0 = editor(EditorTarget(presetId = "deepseek"))
        vm0.state.await { !it.loading }
        vm0.edit { it.copy(apiKeyInput = "sk-test-ds") }
        val id = vm0.saveAndWait().providerId
        models.observeModels(id).await { it.size == 2 }

        gateway.models =
            listOf(
                RemoteModel("deepseek-flash", null, 128_000, null, null, null),
                RemoteModel("deepseek-r9", "DeepSeek R9", null, null, null, null)
            )
        val vm = ModelsViewModel(id, providers, models, settings, catalog, gateway, clock, ids).tracked()
        val collector = vm.state // keep it hot while asserting
        vm.fetch()
        val picker = collector.await { it.picker?.loading == false }.picker!!
        assertThat(picker.error).isNull()
        assertThat(picker.selected).containsExactly("deepseek-flash", "deepseek-v4-pro")
        assertThat(picker.items.single { it.modelId == "deepseek-v4-pro" }.listedByProvider).isFalse()
        collector.await { s -> s.rows.any { it.model.modelId == "deepseek-v4-pro" && it.missing } }

        vm.togglePick("deepseek-r9")
        vm.applyPicker()
        val saved = models.observeModels(id).await { it.size == 3 }
        assertThat(saved.single { it.modelId == "deepseek-r9" }.displayName).isEqualTo("DeepSeek R9")
        assertThat(saved.single { it.modelId == "deepseek-v4-pro" }.enabled).isTrue() // never auto-deleted or disabled

        gateway.listError = LlmError.Unauthorized(ErrorDetails(401, providerMessage = "bad key"))
        collector.await { it.picker == null } // the applied picker has closed, so the next one is the new fetch
        vm.fetch()
        val failed = collector.await { it.picker?.error != null }.picker!!
        assertThat(failed.error).isEqualTo("bad key")
        assertThat(failed.items.map { it.modelId }).containsAtLeast("deepseek-flash", "deepseek-r9")
    }

    @Test
    fun `the first model added becomes the default, later ones do not`() {
        val ed = editor(EditorTarget(presetId = "openrouter"))
        ed.state.await { !it.loading }
        ed.edit { it.copy(apiKeyInput = "sk-test-or-key") }
        val id = ed.saveAndWait().providerId
        val mv = ModelsViewModel(id, providers, models, settings, catalog, gateway, clock, ids).tracked()
        mv.addManual("vendor/first")
        val ref = settings.settings.await { it.activeModelRef != null }.activeModelRef
        assertThat(models.observeModels(id).await { it.isNotEmpty() }.single().id).isEqualTo(ref)
        mv.addManual("vendor/second")
        models.observeModels(id).await { it.size == 2 }
        assertThat(runBlocking { settings.settings.first() }.activeModelRef).isEqualTo(ref)
    }

    @Test
    fun `export then import equals the original minus keys`() {
        val ed = editor(EditorTarget(presetId = "openrouter"))
        ed.state.await { !it.loading }
        ed.edit {
            it.copy(
                apiKeyInput = "sk-test-or-key",
                headers = it.headers + HeaderDraft("X-Secret", "sk-test-secret", secret = true),
                extraBodyText = "{\"usage\":{\"include\":true}}"
            )
        }
        val id = ed.saveAndWait().providerId
        val mv = ModelsViewModel(id, providers, models, settings, catalog, gateway, clock, ids).tracked()
        mv.addManual("anthropic/claude-sonnet-5-5")
        val original = models.observeModels(id).await { it.isNotEmpty() }
        runBlocking { models.setFavorite(original.single().id, true) }
        models.observeModels(id).await { it.single().favorite }

        val list = ProvidersViewModel(providers, models, settings, catalog, gateway, clock, ids).tracked()
        list.export(id)
        val json = (runBlocking { withTimeout(5_000) { list.eventFlow.first() } } as ProvidersEvent.Export).json
        assertThat(json).doesNotContain("sk-test")

        assertThat(importing(json).confirmed()).isNull()
        val all = runBlocking { providers.observeProviders().first() }
        val src = all.single { it.id == id }
        val copy = all.single { it.id != id }
        assertThat(
            copy.copy(
                id = src.id,
                sortOrder = src.sortOrder,
                createdAt = src.createdAt,
                updatedAt = src.updatedAt,
                hasApiKey = true,
                lastTest = src.lastTest
            )
        )
            .isEqualTo(src)
        assertThat(copy.hasApiKey).isFalse()
        assertThat(secrets.snapshot.keys.filter { it.contains(copy.id) }).isEmpty()
        val copiedModels = runBlocking { models.observeModels(copy.id).first() }
        val srcModels = runBlocking { models.observeModels(id).first() }
        fun normalized(list: List<io.github.mirageyep.personalagent.domain.model.ModelConfig>) = list.map {
            it.copy(id = "", providerId = "", source = srcModels.first().source, createdAt = 0, updatedAt = 0)
        }
        assertThat(normalized(copiedModels)).isEqualTo(normalized(srcModels))
    }

    @Test
    fun `nothing is left to import once the text was taken`() {
        val id = inbox.put("{}")
        fun page() = importPage(id).state.value.result
        assertThat(page()).isEqualTo(ImportResult.Failed(ImportError.WRONG_TYPE))
        // As after Android ended the app: the back stack still has the id.
        assertThat(page()).isEqualTo(ImportResult.Failed(ImportError.GONE))
    }

    private val relayLink =
        "ccswitch://v1/import?resource=provider&app=claude&name=Relay&endpoint=https%3A%2F%2Frelay.example" +
            "&apiKey=sk-test-relay-4321"

    private fun stored() = runBlocking { providers.observeProviders().first() }

    @Test
    fun `a CC Switch link adds a provider with its key`() {
        val vm = importing(relayLink)
        // Nothing happens before Import.
        assertThat(stored()).isEmpty()
        assertThat(secrets.snapshot).isEmpty()
        assertThat(vm.state.value.saveKey).isTrue()
        assertThat(vm.state.value.toString()).doesNotContain("sk-test")

        // Its models can be fetched right away.
        val id = vm.confirmed()
        val p = stored().single()
        assertThat(p.id).isEqualTo(id)
        assertThat(p.name).isEqualTo("Relay")
        assertThat(p.baseUrl).isEqualTo("https://relay.example")
        assertThat(p.authScheme).isEqualTo(AuthScheme.BEARER)
        assertThat(p.hasApiKey).isTrue()
        assertThat(secrets.snapshot).containsExactly(SecretNames.providerKey(p.id), "sk-test-relay-4321")
        assertThat(gateway.tested).isEmpty()
        assertThat(gateway.listed).isEmpty()
    }

    @Test
    fun `an import does not change the default model`() {
        val vm = importing("$relayLink&model=claude-opus-5-5&haikuModel=claude-haiku-5-5")
        // It has models, so the page of providers is next.
        assertThat(vm.confirmed()).isNull()
        val rows = runBlocking { models.observeModels(stored().single().id).first() }
        assertThat(rows.sortedBy { it.sortOrder }.map { it.displayName })
            .containsExactly("Claude Opus 5.5", "Claude Haiku 5.5").inOrder()
        assertThat(runBlocking { settings.settings.first() }.activeModelRef).isNull()
    }

    @Test
    fun `the key of a link can be left out`() {
        val vm = importing(relayLink)
        vm.setSaveKey(false)
        assertThat(vm.confirmed()).isNull()
        assertThat(stored().single().hasApiKey).isFalse()
        assertThat(secrets.snapshot).isEmpty()
    }

    @Test
    fun `without its key a provider is not added either`() {
        secrets.broken = true
        val vm = importing("$relayLink&model=m")
        vm.confirm()
        val state = vm.state.await { it.keyFailed }
        assertThat(state.importing).isFalse()
        assertThat(stored()).isEmpty()
        assertThat(runBlocking { models.observeModels().first() }).isEmpty()

        // Trying again works once the store does, and so does going on without the key.
        vm.setSaveKey(false)
        assertThat(vm.state.value.keyFailed).isFalse()
        vm.confirmed()
        assertThat(stored().single().hasApiKey).isFalse()
    }

    @Test
    fun `a provider without a key and without models can fetch them too`() {
        val ollama =
            """{"type":"personalagent.providers","version":1,"exportedAt":"x","providers":[
              {"name":"Home","apiFormat":"OPENAI_CHAT","baseUrl":"http://192.168.1.20:11434/v1","auth":{"scheme":"NONE"}}]}"""
        val id = importing(ollama).confirmed()
        assertThat(id).isEqualTo(stored().single().id)
    }

    @Test
    fun `providers list - use, duplicate with secrets, move and delete clears the default`() {
        val ed = editor(EditorTarget(presetId = "anthropic"))
        ed.state.await { !it.loading }
        ed.edit { it.copy(apiKeyInput = "sk-test-a") }
        val id = ed.saveAndWait().providerId
        settings.settings.await { it.activeModelRef != null }

        val vm = ProvidersViewModel(providers, models, settings, catalog, gateway, clock, ids).tracked()
        vm.duplicate(id, "Anthropic (copy)")
        val dup = providers.observeProviders().await { it.size == 2 }.single { it.id != id }
        assertThat(dup.name).isEqualTo("Anthropic (copy)")
        models.observeModels(dup.id).await { it.size == 4 } // written last, after the secrets
        assertThat(secrets.snapshot[SecretNames.providerKey(dup.id)]).isEqualTo("sk-test-a")

        vm.use(dup.id)
        val active = settings.settings.await { s ->
            s.activeModelRef != null &&
                runBlocking { models.getModel(s.activeModelRef) }?.providerId == dup.id
        }
        assertThat(active.recentModelRefs).hasSize(2)

        vm.move(dup.id, up = true)
        providers.observeProviders().await { ps -> ps.sortedBy { it.sortOrder }.first().id == dup.id }

        vm.delete(dup.id)
        val after = settings.settings.await { it.activeModelRef == null }
        assertThat(after.recentModelRefs).hasSize(1)
        assertThat(secrets.snapshot.keys.filter { it.contains(dup.id) }).isEmpty()
    }
}
