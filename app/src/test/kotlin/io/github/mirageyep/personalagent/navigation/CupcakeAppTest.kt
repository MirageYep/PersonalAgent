package io.github.mirageyep.personalagent.navigation

import android.Manifest
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.backup.BackupManager
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import io.github.mirageyep.personalagent.domain.provider.ProviderValidator
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeechEvent
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.FakeSecretStore
import io.github.mirageyep.personalagent.testing.FakeSpeechInput
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class CupcakeAppTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var personas: PersonaRepository

    @Inject lateinit var backups: BackupManager

    @Inject lateinit var journal: Journal

    @Inject lateinit var chats: ConversationRepository

    @Inject lateinit var providers: ProviderRepository

    @Inject lateinit var models: ModelRepository

    @Inject lateinit var gateway: FakeLlmGateway

    @Inject lateinit var secrets: FakeSecretStore

    @Inject lateinit var speech: FakeSpeechInput

    private fun launch() {
        hilt.inject()
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp() }
        }
    }

    private fun await(text: String) = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun awaitGone(text: String) = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
    }

    /** Home, by its New chat button: the greeting changes with the time of day. */
    private fun awaitHome(newChat: String = "New chat") = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithContentDescription(newChat).fetchSemanticsNodes().isNotEmpty()
    }

    /** What the app was told about being set up, each time it was drawn. */
    private val seenFresh = mutableListOf<Boolean?>()

    /** The app as the activity shows it, with its own view of whether anything is set up. */
    private fun launchFresh() {
        hilt.inject()
        composeRule.setContent {
            val app by hiltViewModel<AppViewModel>().state.collectAsStateWithLifecycle()
            val fresh = app?.fresh
            SideEffect { seenFresh += fresh }
            CupcakeTheme(reduceMotion = true) { app?.let { CupcakeApp(onboarding = it.fresh) } }
        }
        await("Hello, I'm Cupcake.")
    }

    @Test
    fun `first run leads through the steps to Today, and deleting everything brings it back`() {
        launchFresh()
        composeRule.onNodeWithText("Next").performClick()
        await("Connect a model")
        await("OpenRouter")
        composeRule.onNodeWithText("OpenRouter").performScrollTo().performClick()
        await("Base URL")
        composeRule.onNodeWithContentDescription("Back").performClick()
        await("Connect a model")
        composeRule.onNodeWithText("Not now").performClick()
        await("About you")
        composeRule.onNodeWithText("Start").performClick()
        awaitHome()
        composeRule.waitUntil(10_000) { runBlocking { settings.settings.first().onboardingDone } }

        // Deleting takes several screens, so the app has long noticed that it is set up.
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            seenFresh.last() == false
        }
        runBlocking { backups.deleteEverything() }
        await("Hello, I'm Cupcake.")
        composeRule.onNodeWithText("Skip setup").performClick()
        awaitHome()
    }

    @Test
    fun `deleting everything also takes what was typed and not sent`() {
        launchFresh()
        chat("Garden")
        composeRule.onNodeWithText("Skip setup").performClick()
        awaitHome()
        composeRule.onNode(hasSetTextAction()).performTextInput("A half-written thought")
        composeRule.onNodeWithContentDescription("Chats").performClick()
        await("Garden")
        composeRule.onNodeWithContentDescription("Show archived threads").performClick()
        await("Nothing archived")
        composeRule.onNodeWithContentDescription("Back").performClick()
        await("Garden")
        composeRule.onNode(hasText(searchHint) and hasSetTextAction()).performTextInput("Where was it")
        await("Nothing found")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        await("Your data")
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            seenFresh.last() == false
        }

        runBlocking { backups.deleteEverything() }
        await("Hello, I'm Cupcake.")
        composeRule.onNodeWithText("Skip setup").performClick()
        awaitHome()
        composeRule.onNodeWithText("A half-written thought").assertDoesNotExist()
        chat("Oslo")
        composeRule.onNodeWithContentDescription("Chats").performClick()
        // Not looking for anything: the new chat is in the list, and the search is empty.
        await("Oslo")
        composeRule.onNode(hasText(searchHint) and hasSetTextAction()).assertIsDisplayed()
        val saved = savedState()
        // The new Home is in it, the old one is not.
        assertThat(saved).contains("HomeKey 1")
        assertThat(saved).doesNotContain("HomeKey 0")
        assertThat(saved).doesNotContain("half-written")
        assertThat(saved).doesNotContain("Where was it")
    }

    private val searchHint = "Search threads, messages and notes"

    @Test
    fun `a share waits in the composer and is not sent`() {
        hilt.inject()
        var request by mutableStateOf<LaunchRequest?>(LaunchRequest.Share("A page\nhttps://a.example", emptyList()))
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp(request = request, onRequestConsumed = { request = null }) }
        }
        await("A page\nhttps://a.example")
        assertThat(request).isNull()
        assertThat(gateway.streamed).isEmpty()
        // A picture without text adds nothing to what is there.
        val broken = Uri.parse("content://nowhere/1")
        shadowOf(composeRule.activity.contentResolver).registerInputStream(broken, "no image".byteInputStream())
        request = LaunchRequest.Share("", listOf(broken.toString()))
        composeRule.waitUntil(10_000) { request == null }
        composeRule.onNodeWithText("A page\nhttps://a.example").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Memory").performClick()
        await("Nothing remembered yet")
        request = LaunchRequest.SwitchModel
        composeRule.waitForIdle()
        await("No models to switch to")
    }

    @Test
    fun `a check-in puts its question into the composer and sends nothing`() {
        hilt.inject()
        var request by mutableStateOf<LaunchRequest?>(LaunchRequest.CheckIn(0))
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp(request = request, onRequestConsumed = { request = null }) }
        }
        await("> How are you today?\n\n")
        assertThat(request).isNull()
        // A question without an answer makes room for the next one, what the user wrote does not.
        request = LaunchRequest.CheckIn(1)
        await("> What is on your mind?\n\n")
        composeRule.onNodeWithText("> What is on your mind?\n\n").assertIsFocused().performTextInput("Cake")
        request = LaunchRequest.CheckIn(2)
        await("> What is on your mind?\n\nCake\n\n> What went well lately?\n\n")
        assertThat(gateway.streamed).isEmpty()
    }

    @Test
    fun `with a journal a check-in goes there, and what is typed stays`() {
        hilt.inject()
        runBlocking { journal.setOn(true, "Journal") }
        var request by mutableStateOf<LaunchRequest?>(LaunchRequest.CheckIn(0))
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp(request = request, onRequestConsumed = { request = null }) }
        }
        await("> How are you today?\n\n")
        await("What was today like?")
        composeRule.onNodeWithText("> How are you today?\n\n").assertIsFocused().performTextInput("Fine")
        request = LaunchRequest.CheckIn(1)
        await("> How are you today?\n\nFine\n\n> What is on your mind?\n\n")
        assertThat(gateway.streamed).isEmpty()

        // Back on Home, its button leads to the same chat.
        back()
        awaitHome()
        composeRule.onNodeWithContentDescription("Journal").performClick()
        await("What was today like?")
        assertThat(runBlocking { chats.observeConversations().first() }).hasSize(1)
    }

    @Test
    fun `a tap on a widget leads Home, behind the lock only after it opens`() {
        hilt.inject()
        var locked by mutableStateOf(false)
        var request by mutableStateOf<LaunchRequest?>(null)
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) {
                CupcakeApp(request = request, onRequestConsumed = { request = null }, locked = locked)
            }
        }
        awaitHome()
        composeRule.onNodeWithContentDescription("Notes").performClick()
        composeRule.waitForIdle()
        locked = true
        await("Cupcake is locked")
        request = LaunchRequest.OpenHome
        composeRule.waitForIdle()
        assertThat(request).isEqualTo(LaunchRequest.OpenHome)
        locked = false
        awaitHome()
        composeRule.waitUntil(10_000) { request == null }
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    /** Its title is its id. */
    private fun chat(title: String, at: Long = 1) = runBlocking {
        chats.saveConversation(
            Conversation(
                id = title,
                title = title,
                titleSource = TitleSource.USER,
                personaId = null,
                modelOverrideRef = null,
                effortOverride = null,
                activeLeafId = null,
                pinned = false,
                archived = false,
                incognito = false,
                memoryCursorMessageId = null,
                createdAt = at,
                updatedAt = at,
                lastMessageAt = at
            )
        )
    }

    @Test
    fun `a message that was begun stays with its chat`() {
        hilt.inject()
        var request by mutableStateOf<LaunchRequest?>(null)
        val ids = listOf("Garden", "Oslo").onEach { chat(it) }
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) {
                CupcakeApp(request = request, onRequestConsumed = { request = null })
            }
        }
        awaitHome()
        request = LaunchRequest.OpenChat(ids[0], null)
        await("Garden")
        composeRule.onNode(hasSetTextAction()).performTextInput("Half a thought")
        composeRule.waitForIdle()
        request = LaunchRequest.OpenChat(ids[1], null)
        await("Oslo")
        composeRule.onNodeWithText("Half a thought").assertDoesNotExist()
        back()
        awaitGone("Oslo")
        request = LaunchRequest.OpenChat(ids[0], null)
        await("Half a thought")
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.waitForIdle()
        request = LaunchRequest.OpenHome
        awaitHome()
        request = LaunchRequest.OpenChat(ids[0], null)
        await("Garden")
        composeRule.onNodeWithText("Half a thought").assertDoesNotExist()
    }

    @Test
    fun `while locked no page is there, and all of them come back as they were`() {
        hilt.inject()
        var locked by mutableStateOf(false)
        var request by mutableStateOf<LaunchRequest?>(null)
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) {
                CupcakeApp(request = request, onRequestConsumed = { request = null }, locked = locked)
            }
        }
        awaitHome()
        composeRule.onNode(hasSetTextAction()).performTextInput("A half-written thought")
        composeRule.onNodeWithContentDescription("Notes").performClick()
        composeRule.waitForIdle()

        locked = true
        await("Cupcake is locked")
        val texts =
            composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
                .flatMap { it.config[SemanticsProperties.Text] }.map { it.text }
        assertThat(texts.toSet()).containsExactly("Cupcake is locked", "Unlock")
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()

        // What another app asks for waits, and the newer one counts.
        request = LaunchRequest.ImportProviders(linkWithKey)
        composeRule.waitForIdle()
        request = LaunchRequest.OpenSettings
        composeRule.waitForIdle()
        assertThat(request).isEqualTo(LaunchRequest.OpenSettings)
        composeRule.onNodeWithText("Settings").assertDoesNotExist()

        locked = false
        await("Settings")
        assertThat(request).isNull()
        composeRule.onNodeWithContentDescription("Back").performClick()
        await("A half-written thought")
    }

    @Test
    fun `the lock ends listening, and what was heard is there afterwards`() {
        hilt.inject()
        shadowOf(composeRule.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        speech.recognizers = listOf(Recognizer.OnPhone)
        runBlocking { settings.update { it.copy(voiceInput = true) } }
        var locked by mutableStateOf(false)
        composeRule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp(locked = locked) } }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("Speak").fetchSemanticsNodes().isNotEmpty()
        }
        fun listenTo(text: String) {
            composeRule.onNodeWithContentDescription("Speak").performClick()
            composeRule.waitUntil(10_000) { speech.listening }
            speech.say(SpeechEvent.Ready, SpeechEvent.Partial(text))
            await(text)
        }
        listenTo("water the plants")
        locked = true
        await("Cupcake is locked")
        composeRule.waitUntil(10_000) { !speech.listening }
        locked = false
        awaitHome()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(
                hasSetTextAction() and hasText("water the plants")
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Home is still there under the page of the chats, but out of sight.
        listenTo("today")
        composeRule.onNodeWithContentDescription("Chats").performClick()
        composeRule.waitUntil(10_000) { !speech.listening }
    }

    @Test
    fun `a chat that the chats cover does not listen either`() {
        hilt.inject()
        shadowOf(composeRule.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        speech.recognizers = listOf(Recognizer.OnPhone)
        runBlocking { settings.update { it.copy(voiceInput = true) } }
        chat("Garden")
        composeRule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }
        awaitHome()
        open("Garden")
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("Speak").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Speak").performClick()
        composeRule.waitUntil(10_000) { speech.listening }
        speech.say(SpeechEvent.Ready, SpeechEvent.Partial("water the plants"))
        await("water the plants")
        composeRule.onNodeWithContentDescription("Chats").performClick()
        composeRule.waitUntil(10_000) { !speech.listening }
        back()
        // What was heard is in its field.
        await("water the plants")
    }

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    /** From the list of the chats, as a user does. */
    private fun open(title: String) {
        composeRule.onNodeWithContentDescription("Chats").performClick()
        await(searchHint)
        composeRule.onNodeWithText(title).performClick()
        awaitGone(searchHint)
        await(title)
    }

    @Test
    fun `a chat from the list is shown in Home's place, and the list is a swipe away`() {
        hilt.inject()
        listOf("Garden", "Oslo").forEach { chat(it) }
        composeRule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }
        awaitHome()
        composeRule.onNode(hasSetTextAction()).performTextInput("A half-written thought")
        open("Garden")
        // It is no page of its own: no arrow, and the way to the chats is where it was.
        composeRule.onNodeWithContentDescription("Back").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Chats").assertIsDisplayed()
        composeRule.onNodeWithText("A half-written thought").assertDoesNotExist()

        composeRule.onRoot().performTouchInput { swipeRight() }
        await(searchHint)
        composeRule.onNode(hasText("Garden") and isSelected()).assertIsDisplayed()
        composeRule.onNode(hasText("Oslo") and isSelected()).assertDoesNotExist()
        composeRule.onNodeWithText("Oslo").performClick()
        awaitGone(searchHint)
        composeRule.onNodeWithText("Oslo").assertIsDisplayed()
        composeRule.onNodeWithText("Garden").assertDoesNotExist()
        // The tasks are on the other side, as on Home.
        composeRule.onRoot().performTouchInput { swipeLeft() }
        await("Nothing here yet")
        back()
        awaitGone("Nothing here yet")
        composeRule.onNodeWithText("Oslo").assertIsDisplayed()

        // Two chats are not two steps.
        back()
        await("A half-written thought")
        composeRule.onNodeWithText("Oslo").assertDoesNotExist()
    }

    @Test
    fun `a new chat takes Home's place when it is sent, and New chat leaves it again`() {
        hilt.inject()
        runBlocking {
            personas.ensureBuiltins()
            providers.saveProvider(testProvider())
            models.saveModels(listOf(testModel()))
            settings.update { it.copy(activeModelRef = "m1") }
        }
        composeRule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("Model: Claude Sonnet 5.5").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("Hello there")
        composeRule.onNodeWithContentDescription("Send").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("Thread options").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Back").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("New chat").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("Thread options").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertThat(runBlocking { chats.observeConversations().first() }).hasSize(1)
    }

    @Test
    fun `a chat is managed from the list, and a deleted one leaves Home's place`() {
        hilt.inject()
        listOf("Garden", "Oslo").forEach { chat(it) }
        composeRule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }
        awaitHome()
        open("Garden")
        composeRule.onNodeWithContentDescription("Chats").performClick()
        await(searchHint)
        composeRule.onNodeWithText("Garden").performTouchInput { longClick() }
        await("Export as Markdown")
        composeRule.onNodeWithText("Pin").performScrollTo().performClick()
        awaitGone("Export as Markdown")
        await("PINNED")
        composeRule.onNodeWithText("Garden").performTouchInput { longClick() }
        await("Unpin")
        composeRule.onNodeWithText("Delete").performScrollTo().performClick()
        awaitGone("Garden")
        await("Undo")
        back()
        awaitGone(searchHint)
        composeRule.onNodeWithContentDescription("Memory").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Thread options").assertDoesNotExist()
    }

    @Test
    fun `an import link that waits behind the lock is not in the saved state`() {
        hilt.inject()
        composeRule.setContent {
            val app = hiltViewModel<AppViewModel>()
            LaunchedEffect(Unit) { app.request = LaunchRequest.ImportProviders(linkWithKey) }
            CupcakeTheme(reduceMotion = true) {
                CupcakeApp(request = app.request, onRequestConsumed = { app.request = null }, locked = true)
            }
        }
        await("Cupcake is locked")
        assertThat(savedState()).doesNotContain("sk-test")
    }

    private fun openLink(link: String) {
        hilt.inject()
        var request by mutableStateOf<LaunchRequest?>(LaunchRequest.ImportProviders(link))
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp(request = request, onRequestConsumed = { request = null }) }
        }
    }

    private fun isSecure() = composeRule.activity.window.attributes.flags and LayoutParams.FLAG_SECURE != 0

    @Test
    fun `an import link opens its page, and the saved state does not contain it`() {
        val provider =
            ProviderValidator.toProvider(
                ProviderDraft(name = "Relay", baseUrl = "https://relay.example/v1"),
                "p",
                sortOrder = 0,
                createdAt = 0,
                now = 0
            )
        val link = TransferCodec.toDeepLink(TransferCodec.export(listOf(provider to emptyList()), "2026-12-27"))
        openLink(link)
        await("Relay")
        assertThat(isSecure()).isFalse()

        val saved = savedState()
        // The page is on the saved back stack.
        assertThat(saved).contains("ImportKey")
        assertThat(saved).doesNotContain(link.substringAfter("data=").take(20))
        assertThat(saved).doesNotContain("relay.example")
    }

    private val linkWithKey =
        "ccswitch://v1/import?resource=provider&app=claude&name=Relay&endpoint=https://relay.example" +
            "&apiKey=sk-test-from-a-link"

    @Test
    fun `the key of a CC Switch link is in no screenshot and no saved state`() {
        openLink(linkWithKey)
        await("Save the key from the link")
        assertThat(isSecure()).isTrue()
        val saved = savedState()
        assertThat(saved).contains("ImportKey")
        assertThat(saved).doesNotContain("sk-test")
    }

    @Test
    fun `a CC Switch link leads to the models of its provider`() {
        openLink(linkWithKey)
        await("Import 1 provider")
        composeRule.onNodeWithText("Import 1 provider").performClick()
        await("No models yet")
        assertThat(secrets.snapshot.values).containsExactly("sk-test-from-a-link")
        // The import is done, so Back does not return to it.
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitHome()
        assertThat(isSecure()).isFalse()
        assertThat(savedState()).doesNotContain("sk-test")
    }

    /**
     * What Android keeps of the activity, on disk too, as text in both encodings that a [Parcel] uses. The activity is
     * stopped afterwards, so this comes last.
     */
    private fun savedState(): String {
        val state = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, state)
        }
        val parcel = Parcel.obtain()
        parcel.writeBundle(state)
        val bytes = parcel.marshall()
        parcel.recycle()
        return String(bytes, Charsets.UTF_16LE) + String(bytes, Charsets.ISO_8859_1)
    }

    @Test
    fun `a long press on the tile opens Settings over Home, from wherever the app was`() {
        hilt.inject()
        var request by mutableStateOf<LaunchRequest?>(null)
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp(request = request, onRequestConsumed = { request = null }) }
        }
        awaitHome()
        composeRule.onNodeWithContentDescription("Memory").performClick()
        await("Nothing remembered yet")
        request = LaunchRequest.OpenSettings
        await("Helper model")
        assertThat(request).isNull()
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitHome()
        composeRule.onNodeWithText("Nothing remembered yet").assertDoesNotExist()
    }

    @Test
    fun `opens on Home with the composer and model chip, and no navigation bar`() {
        launch()
        awaitHome()
        composeRule.onNodeWithContentDescription("Model: Choose a model").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertDoesNotExist()
        composeRule.onNodeWithText("Tasks").assertDoesNotExist()
    }

    @Test
    fun `Memory opens from the top of Home, and the tasks with a swipe`() {
        launch()
        awaitHome()
        composeRule.onNodeWithContentDescription("Memory").performClick()
        // Shown once the database has answered.
        await("Nothing remembered yet")
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitHome()

        composeRule.onRoot().performTouchInput { swipeLeft() }
        await("Nothing here yet")
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitGone("Nothing here yet")
        composeRule.onNodeWithContentDescription("Model: Choose a model").assertIsDisplayed()
    }

    @Test
    fun `a task made on the Tasks page is listed there, and a tap opens it again`() {
        launch()
        awaitHome()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        await("Nothing here yet")
        composeRule.onNodeWithText("New task").performClick()
        await("What to do")
        composeRule.onNode(hasText("Name") and hasSetTextAction()).performTextInput("Morning news")
        composeRule.onNode(hasText("What to do") and hasSetTextAction()).performTextInput("Find three good stories.")
        composeRule.onNodeWithText("Save").performClick()
        awaitGone("What to do")
        await("Morning news")
        composeRule.onNodeWithText("Every day at", substring = true).assertIsDisplayed()

        composeRule.onNodeWithText("Morning news").performClick()
        await("Edit task")
        await("Find three good stories.")
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitGone("Edit task")
        composeRule.onNodeWithText("Morning news").assertIsDisplayed()
    }

    @Test
    fun `the chats open from Today and lead to Settings, and back returns`() {
        launch()
        composeRule.onNodeWithContentDescription("Chats").performClick()
        await("No conversations yet")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("Language").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Models & providers").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Component gallery").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        // The page that Settings was opened from.
        await("No conversations yet")
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitGone("No conversations yet")
        awaitHome()
        composeRule.onNodeWithContentDescription("Model: Choose a model").assertIsDisplayed()
    }

    @Test
    fun `the weekly reflection is a task only after it was saved`() {
        launch()
        runBlocking { personas.ensureBuiltins() }
        awaitHome()
        composeRule.onNodeWithContentDescription("Chats").performClick()
        await("No conversations yet")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        await("Check-ins and quiet hours")
        composeRule.onNodeWithText("Check-ins and quiet hours").performScrollTo().performClick()
        await("Weekly reflection")

        fun open() {
            composeRule.onNodeWithText("Weekly reflection").performClick()
            await("What to do")
            await("Journal")
        }
        open()
        composeRule.onNodeWithContentDescription("Back").performClick()
        awaitGone("What to do")
        composeRule.onNodeWithText("Sunday at 6:00", substring = true).assertDoesNotExist()
        open()
        composeRule.onNodeWithText("Save").performClick()
        awaitGone("What to do")
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("Sunday at 6:00", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `a mode made in Settings can be chosen on Home`() {
        launch()
        runBlocking { personas.ensureBuiltins() }
        awaitHome()
        composeRule.onNodeWithContentDescription("Chats").performClick()
        await("No conversations yet")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        await("Modes")
        composeRule.onNodeWithText("Modes").performScrollTo().performClick()
        await("No modes yet")
        composeRule.onNodeWithText("New mode").performClick()
        await("Effort")
        composeRule.onNode(hasSetTextAction()).performTextInput("Tutor time")
        composeRule.onNodeWithText("Persona").performClick()
        await("Coach")
        composeRule.onNodeWithText("Coach").performClick()
        composeRule.onNodeWithText("Save").performClick()
        // The name is in the editor too, so first wait for that to close.
        awaitGone("Effort")
        await("Tutor time")
        composeRule.onNodeWithContentDescription("Back").performClick()
        await("Settings")
        composeRule.onNodeWithContentDescription("Back").performClick()
        await("No conversations yet")
        back()
        awaitGone("No conversations yet")
        awaitHome()

        fun openPlus() = composeRule.onNodeWithContentDescription("Add to message").performClick()
        openPlus()
        composeRule.onNode(hasText("Tutor time") and isSelected()).assertDoesNotExist()
        composeRule.onNodeWithText("Tutor time").performScrollTo().performClick()
        // Its persona answers next, so it has the check mark.
        openPlus()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("Tutor time") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Manage modes").performScrollTo().performClick()
        await("Coach")
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `chinese labels`() {
        launch()
        awaitHome("新对话")
        composeRule.onNodeWithContentDescription("记忆").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [37])
    fun `runs on sdk 37`() {
        launch()
        awaitHome()
    }
}
