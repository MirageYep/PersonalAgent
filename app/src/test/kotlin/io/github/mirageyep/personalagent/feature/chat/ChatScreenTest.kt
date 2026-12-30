package io.github.mirageyep.personalagent.feature.chat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.ui.compactTokens
import io.github.mirageyep.personalagent.core.ui.markdown.SafeUriHandler
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.reading.ReadingUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ChatScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val question = ChatMessageUi("q", fromUser = true, text = "Hi")
    private fun reply(status: MessageStatus, text: String = "", code: String? = null) =
        ChatMessageUi("a", false, text, status, modelName = "Sonnet", providerId = "p", errorCode = code)

    private var state by mutableStateOf(ChatUiState(loading = false, title = "T", modelName = "Sonnet"))
    private val sent = mutableListOf<String>()
    private val drafts = mutableListOf<String>()
    private var stops = 0
    private val actions = mutableListOf<ErrorAction>()
    private val log = mutableListOf<String>()

    private fun launch() = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ChatScreen(
                state,
                onDraft = { drafts += it },
                actions = ChatActions(
                    onSend = { sent += it },
                    onStop = { stops++ },
                    onModelClick = { log += "model" },
                    onError = { _, a -> actions += a },
                    onPickImages = { log += "pick" },
                    onVariant = { log += "variant $it" },
                    onMessage = { m, a -> log += "$a ${m.id}" },
                    onEdit = { id, text -> log += "edit $id $text" },
                    onDeleteMessage = { log += "delete $it" }
                )
            )
        }
    }

    private val field get() = rule.onNode(hasSetTextAction())
    private val send get() = rule.onNodeWithContentDescription("Send")

    @Test
    fun `a tap on a sent file shows what is in it`() {
        val file = TextFile("list.txt", "text/plain", "milk\n\n" + "x".repeat(2_001))
        state = state.copy(messages = listOf(question.copy(files = listOf(file))))
        launch()
        rule.onNodeWithText("list.txt").performClick()
        rule.onNodeWithText("2007 characters").assertIsDisplayed()
        rule.onNodeWithText("milk").assertIsDisplayed()
        // A very long line comes in pieces.
        rule.onNodeWithText("x".repeat(2_000)).assertExists()
    }

    @Test
    fun `send needs text and a model, and clears the field`() {
        launch()
        send.assertIsNotEnabled()
        field.performTextInput("  ")
        send.assertIsNotEnabled()
        field.performTextInput("Hello")
        send.assertIsEnabled().performClick()
        assertThat(sent).containsExactly("  Hello")
        send.assertIsNotEnabled()
        field.performTextInput("more")
        state = state.copy(modelName = null)
        send.assertIsNotEnabled()
    }

    @Test
    fun `hardware enter sends and shift enter adds a line`() {
        launch()
        field.performClick()
        field.performTextInput("one")
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
        assertThat(sent).isEmpty()
        field.performTextInput("two")
        field.performKeyInput { pressKey(Key.Enter) }
        assertThat(sent).containsExactly("one\ntwo")
    }

    @Test
    fun `stop replaces send while streaming and completion is announced`() {
        state = state.copy(generating = true, messages = listOf(question, reply(MessageStatus.STREAMING)))
        launch()
        rule.onNodeWithText("Thinking…").assertIsDisplayed()
        send.assertDoesNotExist()
        rule.onNodeWithContentDescription("Stop").performClick()
        assertThat(stops).isEqualTo(1)
        state = state.copy(generating = false, messages = listOf(question, reply(MessageStatus.COMPLETE, "Done")))
        rule.onNodeWithText("Done").assertIsDisplayed()
        rule.onNodeWithContentDescription("Response complete").assertExists()
        send.assertIsDisplayed()
    }

    @Test
    fun `streamed text is appended and survives completion`() {
        state = state.copy(generating = true, messages = listOf(question, reply(MessageStatus.STREAMING, "One")))
        launch()
        rule.onNodeWithText("One").assertIsDisplayed()
        state = state.copy(messages = listOf(question, reply(MessageStatus.STREAMING, "One two")))
        rule.onNodeWithText("One two").assertIsDisplayed()
        state =
            state.copy(generating = false, messages = listOf(question, reply(MessageStatus.COMPLETE, "One two three")))
        rule.onNodeWithText("One two three").assertIsDisplayed()
    }

    @Test
    fun `error card offers the actions that fit the problem`() {
        state = state.copy(messages = listOf(question, reply(MessageStatus.ERROR, "Half", "unauthorized")))
        launch()
        rule.onNodeWithText("Half").assertIsDisplayed() // partial text stays
        rule.onNodeWithText("The provider rejected your API key.").assertIsDisplayed()
        listOf("Edit provider", "Retry", "Switch model").forEach { rule.onNodeWithText(it).performClick() }
        assertThat(actions)
            .containsExactly(ErrorAction.EDIT_PROVIDER, ErrorAction.RETRY, ErrorAction.SWITCH_MODEL).inOrder()
        state = state.copy(messages = listOf(question, reply(MessageStatus.ERROR, code = "lan_blocked")))
        rule.onNodeWithText("Allow local network access").assertIsDisplayed()
        rule.onNodeWithText("Edit provider").assertDoesNotExist()
    }

    @Test
    fun `a failed reply with finished tool work offers to go on before starting over`() {
        val failed = reply(MessageStatus.ERROR, "Half", "connection_lost")
        state = state.copy(messages = listOf(question, failed))
        launch()
        rule.onNodeWithText("Continue").assertDoesNotExist()
        state = state.copy(messages = listOf(question, failed.copy(canContinue = true)))
        listOf("Continue", "Retry").forEach { rule.onNodeWithText(it).performClick() }
        assertThat(actions).containsExactly(ErrorAction.CONTINUE, ErrorAction.RETRY).inOrder()
        assertThat(errorActions("unauthorized", hasProvider = true, canContinue = true)).containsExactly(
            ErrorAction.EDIT_PROVIDER,
            ErrorAction.CONTINUE,
            ErrorAction.RETRY,
            ErrorAction.SWITCH_MODEL
        ).inOrder()
    }

    @Test
    fun `interrupted replies offer retry only at the end of the thread`() {
        state = state.copy(messages = listOf(question, reply(MessageStatus.INTERRUPTED, "Par")))
        launch()
        rule.onNodeWithText("Interrupted").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        assertThat(actions).containsExactly(ErrorAction.RETRY)
        state = state.copy(messages = state.messages + question.copy(id = "q2", text = "Next"))
        rule.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun `thinking is collapsed, expands, and can be hidden`() {
        val thought = reply(MessageStatus.COMPLETE, "Answer").copy(thinking = "Hmm", thinkingMs = 1_400)
        state = state.copy(messages = listOf(question, thought))
        launch()
        rule.onNodeWithText("Hmm").assertDoesNotExist()
        rule.onNodeWithText("Thought for 1 second").performClick()
        rule.onNodeWithText("Hmm").assertIsDisplayed()
        state = state.copy(showThinking = false)
        rule.onNodeWithText("Thought for 1 second").assertDoesNotExist()
    }

    @Test
    fun `links open only web and mail addresses`() {
        val opened = mutableListOf<String>()
        val handler =
            SafeUriHandler(
                object : UriHandler {
                    override fun openUri(uri: String) {
                        opened += uri
                    }
                }
            )
        listOf(
            "https://a.example",
            "personalagent://import?v=1",
            "intent://x",
            "file:///x",
            "javascript:1",
            "MAILTO:a@b.c"
        )
            .forEach(handler::openUri)
        assertThat(opened).containsExactly("https://a.example", "MAILTO:a@b.c")
    }

    @Test
    fun `token counts are compact`() {
        assertThat(listOf(340, 1_000, 1_234, 1_200_000, null).map(::compactTokens))
            .containsExactly("340", "1K", "1.2K", "1.2M", "?").inOrder()
    }

    @Test
    fun `replies offer copy, regenerate, versions and a menu`() {
        val answer =
            reply(MessageStatus.COMPLETE, "Done").copy(
                variants = Variants(1, 3, "v1", "v3"),
                details = MessageDetails(0, modelId = "claude-sonnet-5-5", providerName = "Anthropic", ttftMs = 1_234)
            )
        state = state.copy(messages = listOf(question, answer))
        launch()
        rule.onNodeWithText("2/3").assertIsDisplayed()
        rule.onNodeWithContentDescription("Previous version").performClick()
        rule.onNodeWithContentDescription("Next version").performClick()
        rule.onNodeWithContentDescription("Copy").performClick()
        rule.onNodeWithContentDescription("Regenerate").performClick()
        assertThat(log).containsExactly("variant v1", "variant v3", "COPY a", "REGENERATE a").inOrder()
        rule.onNodeWithContentDescription("More actions").performClick()
        rule.onNodeWithText("Details").performClick()
        rule.onNodeWithText("claude-sonnet-5-5").assertIsDisplayed()
        rule.onNodeWithText("1.2 s").assertIsDisplayed()
    }

    @Test
    fun `editing a question uses the composer and gives the draft back`() {
        state = state.copy(messages = listOf(question, reply(MessageStatus.COMPLETE, "Done")))
        launch()
        field.performTextInput("unsent")
        rule.onNodeWithText("Hi").performTouchInput { longClick() }
        rule.onNodeWithText("Edit").performClick()
        rule.onNodeWithText("Editing your message").assertIsDisplayed()
        field.assertTextContains("Hi")
        field.performTextReplacement("Hi again")
        rule.waitForIdle()
        // The sent message that is being changed is no draft.
        assertThat(drafts.last()).isEqualTo("unsent")
        assertThat(drafts).containsNoneOf("Hi", "Hi again")
        send.performClick()
        assertThat(log).containsExactly("edit q Hi again")
        rule.onNodeWithText("Editing your message").assertDoesNotExist()
        field.assertTextContains("unsent")
    }

    @Test
    fun `deleting a message asks first`() {
        state = state.copy(messages = listOf(question, reply(MessageStatus.COMPLETE, "Done")))
        launch()
        rule.onNodeWithText("Hi").performTouchInput { longClick() }
        rule.onNodeWithText("Delete").performClick()
        assertThat(log).isEmpty()
        rule.onNodeWithText("Delete this message?").assertIsDisplayed()
        rule.onNodeWithText("Delete").performClick()
        assertThat(log).containsExactly("delete q")
    }

    /** From the plus next to Send. */
    private fun addImage() {
        rule.onNodeWithContentDescription("Add to message").performClick()
        rule.onNodeWithText("Image").performClick()
        rule.waitForIdle()
    }

    @Test
    fun `images need a model that can see them`() {
        launch()
        addImage()
        rule.onNodeWithText("Sonnet is listed as text only.", substring = true).assertIsDisplayed()
        assertThat(log).isEmpty()
        rule.onNodeWithText("Switch model").performClick()
        rule.waitForIdle()
        assertThat(log).containsExactly("model")
        log.clear()
        state = state.copy(vision = true, draftImages = DraftImages(listOf(ImageUi("1.jpg", "/none/1.jpg"))))
        addImage()
        assertThat(log).containsExactly("pick")
        rule.onNodeWithContentDescription("Image 1").assertExists()
        send.assertIsEnabled() // an image alone is a message
        state = state.copy(draftImages = state.draftImages.copy(loading = 1))
        send.assertIsNotEnabled()
        state = state.copy(vision = false, draftImages = state.draftImages.copy(loading = 0))
        send.assertIsNotEnabled()
    }

    @Test
    fun `an answer can be read aloud and stopped, a question cannot`() {
        val answer = ChatMessageUi("a", fromUser = false, text = "Water them daily.")
        var reading by mutableStateOf(ReadingUi(possible = true))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ChatScreen(
                    state.copy(messages = listOf(question, answer)),
                    ChatActions(
                        onMessage = { m, a -> log += "$a ${m.id}" },
                        onStopReading = { log += "stop" },
                        onOpenVoices = { log += "voices" }
                    ),
                    aloud = reading
                )
            }
        }
        rule.onNodeWithText("Hi").performTouchInput { longClick() }
        rule.onNodeWithText("Read aloud").assertDoesNotExist()
        rule.onNodeWithText("Copy").performClick()
        rule.onNodeWithContentDescription("More actions").performClick()
        rule.onNodeWithText("Read aloud").performClick()

        reading = ReadingUi(true, SpeakerState.Reading("a"))
        rule.waitForIdle()
        rule.onNodeWithText("Reading aloud").assertIsDisplayed()
        // Nobody talks over the voice.
        assertThat(
            rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes()
        ).isEmpty()
        rule.onNodeWithText("Stop").performClick()
        rule.onNodeWithContentDescription("More actions").performClick()
        rule.onNodeWithText("Stop reading").performClick()

        reading = ReadingUi(true, SpeakerState.NoVoice("zh"))
        rule.waitForIdle()
        rule.onNodeWithText("Your phone has no voice for Chinese that works without the internet.").assertIsDisplayed()
        rule.onNodeWithText("Voices").performClick()
        rule.onNodeWithText("Close").performClick()
        assertThat(log).containsExactly("COPY q", "READ_ALOUD a", "stop", "STOP_READING a", "voices", "stop").inOrder()
    }

    @Test
    fun `text that was not sent goes back before what is typed since`() {
        var taken = 0
        var state by mutableStateOf(ChatUiState(loading = false, modelName = "Sonnet"))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) { ChatScreen(state, ChatActions(onUnsentTaken = { taken++ })) }
        }
        rule.onNode(hasSetTextAction()).performTextInput("and more")
        state = state.copy(unsent = "Good night")
        rule.waitForIdle()
        rule.onNodeWithText("Good night\nand more").assertExists()
        assertThat(taken).isEqualTo(1)
    }

    @Test
    fun `the summary opens from its line and from the menu, and can be corrected`() {
        val saved = mutableListOf<String>()
        val state =
            ChatUiState(
                loading = false,
                journal = true,
                summary = SummaryUi("User bakes.", through = 0, beforeId = "q"),
                messages = listOf(question)
            )
        rule.setContent {
            CupcakeTheme(reduceMotion = true) { ChatScreen(state, ChatActions(onSummary = { saved += it })) }
        }
        rule.onNodeWithText("Earlier entries are sent as a summary").performClick()
        rule.onNodeWithText("User bakes.").performTextReplacement("User bakes bread.")
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        assertThat(saved).containsExactly("User bakes bread.")
        rule.onNodeWithContentDescription("Thread options").performClick()
        rule.onNodeWithText("Summary of earlier entries").assertExists()
        // The chat as a whole is managed in the list of the chats.
        for (item in listOf("Rename", "Pin", "Export as Markdown", "Delete")) {
            rule.onNodeWithText(item).assertDoesNotExist()
        }
    }

    @Test
    fun `in Home's place the chats are at the side, and over another page there is a way back`() {
        val log = mutableListOf<String>()
        var inHome by mutableStateOf(true)
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ChatScreen(
                    ChatUiState(loading = false, title = "Garden"),
                    ChatActions(
                        onBack = { log += "back" },
                        onOpenChats = if (inHome) ({ log += "chats" }) else null,
                        onNewChat = if (inHome) ({ log += "new" }) else null
                    )
                )
            }
        }
        rule.onNodeWithContentDescription("Back").assertDoesNotExist()
        rule.onNodeWithContentDescription("Chats").performClick()
        rule.onNodeWithContentDescription("New chat").performClick()
        inHome = false
        rule.onNodeWithContentDescription("Chats").assertDoesNotExist()
        rule.onNodeWithContentDescription("New chat").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick()
        assertThat(log).containsExactly("chats", "new", "back").inOrder()
    }
}
