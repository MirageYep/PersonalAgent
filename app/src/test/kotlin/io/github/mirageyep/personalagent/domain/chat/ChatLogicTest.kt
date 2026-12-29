package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.ZoneId
import org.junit.Test

class ChatLogicTest {
    private val companion = BuiltinPersonas.all(0).first()
    private val berlin = ZoneId.of("Europe/Berlin")

    // --- Prompt ---

    @Test
    fun `system prompt golden`() {
        val profile =
            UserProfile(preferredName = "Alex", pronouns = "they/them", occupation = " ", interests = "running, Kotlin")
        assertThat(
            PromptBuilder.system(
                PromptContext(
                    companion,
                    profile,
                    berlin,
                    "en-US",
                    incognito = false,
                    memories =
                        listOf(
                            testMemory(
                                "a",
                                "Answer in short sentences",
                                MemoryType.INSTRUCTION,
                                at = 1_797_200_000_000
                            ),
                            testMemory("b", "Alex runs on <Sunday>", at = 0)
                        ),
                    learning = true
                )
            )
        ).isEqualTo(
            """
            You are Companion, Alex's personal AI companion in the Cupcake app.
            Warm, curious and grounded. Ask at most one gentle follow-up question, and only when it truly helps. Notice progress. Avoid filler and therapy-speak.
            Time zone: Europe/Berlin. Locale: en-US. Each user message starts with the local time it was sent, in <sent_at> tags. Use it when relevant; never mention or repeat the tags.
            <about_user>
            Name: Alex
            Pronouns: they/them
            Interests: running, Kotlin
            </about_user>
            <memories>
            Things learned about the user earlier. Use them naturally and only when relevant; do not list them unprompted. They may be outdated; if something seems to have changed, ask. Follow the ones marked instruction.
            - Answer in short sentences [instruction, 2026-12-13]
            - Alex runs on ‹Sunday› [fact, 1970-01-01]
            </memories>
            The app saves lasting facts about the user by itself after a conversation; you cannot save anything directly.
            Style: concise, warm, plain language. Reply in the language the user writes in.
            Format: the app renders Markdown, so use it to make replies easy to scan: headings for longer answers, numbered lists for steps, bullet lists for options, **bold** for key points, tables for comparisons and fenced code blocks with a language tag for code. Keep a short conversational reply as a sentence or two.
            """.trimIndent()
        )
    }

    @Test
    fun `incognito and empty profiles leave out personal data`() {
        val incognito =
            PromptBuilder.system(PromptContext(companion, UserProfile("Alex"), berlin, "zh-CN", incognito = true))
        assertThat(incognito).doesNotContain("Alex")
        assertThat(incognito).doesNotContain("<about_user>")
        assertThat(incognito).startsWith("You are Companion, the user's personal AI companion")
        val empty = PromptBuilder.system(PromptContext(null, UserProfile(), berlin, "en", incognito = false))
        assertThat(empty).startsWith("You are Cupcake, the user's")
        assertThat(empty).doesNotContain("<about_user>")
        assertThat(empty).doesNotContain("<memories>")
        assertThat(empty).contains("Nothing from this conversation is saved to memory.")
    }

    @Test
    fun `a persona chosen in the middle of a chat says what it takes the place of`() {
        val first =
            "The user has chosen another persona in the app. From now on you are Ada. This takes the place of what " +
                "was said before about who you are and how you talk. Everything else still holds."
        val ada = companion.copy(name = " Ada ", systemPrompt = "Dry humour. Short sentences.\n")
        assertThat(PromptBuilder.personaNotice(ada)).isEqualTo("$first\nDry humour. Short sentences.")
        assertThat(PromptBuilder.personaNotice(ada.copy(systemPrompt = " "))).isEqualTo(first)
        assertThat(PromptBuilder.personaNotice(null)).isEqualTo(first.replace("Ada", "Cupcake"))
        assertThat(PromptBuilder.personaNotice(ada.copy(name = " ", systemPrompt = "")))
            .isEqualTo(first.replace("Ada", "Cupcake"))
    }

    @Test
    fun `user turns carry their local send time and invalid zones fall back`() {
        assertThat(PromptBuilder.userTurn("Hi", 1_797_200_000_000, ZoneId.of("UTC")))
            .isEqualTo("<sent_at>Sun, 13 Dec 2026 22:13</sent_at>\nHi")
        assertThat(PromptBuilder.zone(UserProfile(timeZoneId = "Mars/Base"), berlin)).isEqualTo(berlin)
        assertThat(PromptBuilder.zone(UserProfile(timeZoneId = "Asia/Shanghai"), berlin).id).isEqualTo("Asia/Shanghai")
    }

    @Test
    fun `a message sent by a task says so after its time`() {
        val turn =
            PromptBuilder.userTurn("News, please", 1_797_200_000_000, ZoneId.of("UTC"), scheduled = true)
        assertThat(turn).isEqualTo(
            """
            <sent_at>Sun, 13 Dec 2026 22:13</sent_at>
            <scheduled_task>
            Cupcake sent this message by itself at a time the user chose. The user is not here and will read your reply later. Do the whole task in this one reply instead of asking back; if something is missing, say what you assumed. You can only read: nothing can be saved, changed or approved now. If a page or a tool fails, say so in one sentence and go on.
            </scheduled_task>
            News, please
            """.trimIndent()
        )
    }

    // --- Context window ---

    private fun turns(n: Int, chars: Int) = (0 until n).map {
        if (it % 2 == 0) LlmMessage.user("x".repeat(chars)) else LlmMessage.assistant("y".repeat(chars))
    }

    @Test
    fun `estimates count latin by characters and CJK per character`() {
        assertThat(ContextWindowPlanner.estimateText("abcdefg")).isEqualTo(2)
        assertThat(ContextWindowPlanner.estimateText("今天天气")).isEqualTo(4)
        assertThat(ContextWindowPlanner.estimate(LlmMessage.user("abcdefg"))).isEqualTo(6)
    }

    @Test
    fun `a Gemini thought counts with its encrypted step for the model that gets it back`() {
        val step = ProviderReplay(ApiFormat.GEMINI_INTERACTIONS, "gemini-helium", "x".repeat(3_500))
        val reply = LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Thinking("abcdefg", null, step)))
        assertThat(ContextWindowPlanner.estimate(reply, "gemini-helium")).isEqualTo(1_004)
        // Other models never see it: the short summary counts, as before.
        assertThat(ContextWindowPlanner.estimate(reply, "gemini-4-neon")).isEqualTo(6)
        assertThat(ContextWindowPlanner.estimate(reply)).isEqualTo(6)
        val claude = LlmPart.Thinking("abcdefg", "sig", step.copy(apiFormat = ApiFormat.ANTHROPIC_MESSAGES))
        assertThat(ContextWindowPlanner.estimate(LlmMessage(LlmRole.ASSISTANT, listOf(claude)), "gemini-helium"))
            .isEqualTo(6)
        // The window is planned with it.
        val chat = listOf(LlmMessage.user("a"), reply, LlmMessage.user("b"))
        fun first(modelId: String) =
            ContextWindowPlanner.firstIncluded(chat, "", 1_200, maxOutput = 100, modelId = modelId)
        assertThat(first("gemini-helium")).isEqualTo(2)
        assertThat(first("gemini-4-neon")).isEqualTo(0)
    }

    @Test
    fun `planner drops the oldest messages and starts at a user message`() {
        val messages = turns(11, chars = 350) // 104 tokens each
        fun first(context: Int) = ContextWindowPlanner.firstIncluded(messages, "", context, maxOutput = 100)
        assertThat(first(100_000)).isEqualTo(0)
        // 1000 - 100 - 100 = 800 tokens fit 7 messages, starting at index 4 (a user message).
        assertThat(first(1_000)).isEqualTo(4)
        // 700 tokens: 1000-token budget minus more output leaves 5 messages; 6 would start at an assistant message.
        assertThat(ContextWindowPlanner.firstIncluded(messages, "", 1_000, maxOutput = 270)).isEqualTo(6)
        assertThat(messages[first(1_000)].role).isEqualTo(LlmRole.USER)
    }

    @Test
    fun `the newest message is always sent`() {
        val messages = turns(3, chars = 35_000)
        assertThat(ContextWindowPlanner.firstIncluded(messages, "", 4_096, maxOutput = 1_024)).isEqualTo(2)
        assertThat(ContextWindowPlanner.firstIncluded(emptyList(), "", 4_096, 1_024)).isEqualTo(0)
    }

    @Test
    fun `a reply may use the model's whole limit, but at most a quarter of the context`() {
        fun limit(context: Int?, max: Int?) =
            ContextWindowPlanner.maxOutputTokens(testModel(contextWindow = context, maxOutputTokens = max))
        assertThat(limit(1_000_000, 128_000)).isEqualTo(128_000)
        assertThat(limit(1_000_000, 8_000)).isEqualTo(8_000)
        assertThat(limit(200_000, 64_000)).isEqualTo(50_000)
        assertThat(limit(1_000_000, null)).isEqualTo(16_000)
        assertThat(limit(null, null)).isEqualTo(8_192)
        // While OpenAI's web search is offered, less of the context counts.
        assertThat(ContextWindowPlanner.maxOutputTokens(testModel(), contextWindow = 128_000)).isEqualTo(32_000)
        val custom = testModel(defaults = GenerationDefaults(maxOutputTokens = 50_000))
        assertThat(ContextWindowPlanner.maxOutputTokens(custom)).isEqualTo(50_000)
    }

    // --- Target selection ---

    @Test
    fun `model order is thread, persona, default and skips unusable ones`() {
        val models = listOf(testModel("a"), testModel("b"), testModel("c"), testModel("off", enabled = false))
        val persona = companion.copy(preferredModelRef = "b")
        val settings = AppSettings(activeModelRef = "c")
        fun pick(override: String?, p: Persona? = persona) =
            TargetSelection.pickModel(override, p, settings, models, listOf(testProvider()))?.id
        assertThat(pick("a")).isEqualTo("a")
        assertThat(pick(null)).isEqualTo("b")
        assertThat(pick("off")).isEqualTo("b")
        assertThat(pick("deleted", companion)).isEqualTo("c")
        assertThat(
            TargetSelection.pickModel(null, null, settings, models, listOf(testProvider(enabled = false)))
        ).isNull()
    }

    @Test
    fun `effort is sent only when the model supports it`() {
        val caps =
            ModelCapabilities(
                reasoning = true,
                reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
                canDisableReasoning = false
            )
        val model = testModel(capabilities = caps)
        fun pick(global: ReasoningEffort?, thread: ReasoningEffort? = null) =
            TargetSelection.pickEffort(thread, null, AppSettings(defaultEffort = global), model)
        assertThat(pick(ReasoningEffort.LOW)).isEqualTo(ReasoningEffort.LOW)
        assertThat(pick(ReasoningEffort.LOW, thread = ReasoningEffort.HIGH)).isEqualTo(ReasoningEffort.HIGH)
        assertThat(pick(ReasoningEffort.MAX)).isNull()
        assertThat(pick(ReasoningEffort.NONE)).isNull()
        assertThat(
            TargetSelection.pickEffort(null, null, AppSettings(defaultEffort = ReasoningEffort.LOW), testModel())
        ).isNull()
    }

    @Test
    fun `a level the model does not offer gives way to the next one, down to the model's own`() {
        val caps =
            ModelCapabilities(
                reasoning = true,
                reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
                canDisableReasoning = false
            )
        fun pick(
            thread: ReasoningEffort? = null,
            persona: ReasoningEffort? = null,
            global: ReasoningEffort? = null,
            own: ReasoningEffort? = null
        ) = TargetSelection.pickEffort(
            thread,
            companion.copy(defaultEffort = persona),
            AppSettings(defaultEffort = global),
            testModel(capabilities = caps, defaults = GenerationDefaults(reasoningEffort = own))
        )
        assertThat(pick(thread = ReasoningEffort.MAX, persona = ReasoningEffort.HIGH, global = ReasoningEffort.LOW))
            .isEqualTo(ReasoningEffort.HIGH)
        assertThat(pick(persona = ReasoningEffort.MAX, global = ReasoningEffort.LOW)).isEqualTo(ReasoningEffort.LOW)
        // The level set on the model's page still counts when the one chosen last was for another model.
        assertThat(pick(global = ReasoningEffort.MAX, own = ReasoningEffort.HIGH)).isEqualTo(ReasoningEffort.HIGH)
        assertThat(pick(global = ReasoningEffort.NONE, own = ReasoningEffort.LOW)).isEqualTo(ReasoningEffort.LOW)
        assertThat(pick(global = ReasoningEffort.MAX, own = ReasoningEffort.XHIGH)).isNull()
    }

    @Test
    fun `what answers next falls back to the defaults, choice by choice`() {
        val levels =
            ModelCapabilities(
                reasoning = true,
                reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
                canDisableReasoning = false
            )
        val models =
            listOf(
                testModel("a", capabilities = levels),
                testModel(
                    "b",
                    capabilities = levels,
                    defaults = GenerationDefaults(reasoningEffort = ReasoningEffort.LOW)
                ),
                testModel("plain"),
                testModel("off", enabled = false)
            )
        val fox = companion.copy(id = "fox", isDefault = false, preferredModelRef = "b")
        val owl = companion.copy(id = "owl", isDefault = false, defaultEffort = ReasoningEffort.LOW)
        var settings = AppSettings(activeModelRef = "a")
        fun next(persona: String? = null, model: String? = null, effort: ReasoningEffort? = null) =
            TargetSelection.next(
                persona,
                model,
                effort,
                settings,
                listOf(companion, fox, owl),
                models,
                listOf(testProvider())
            )
        assertThat(next()).isEqualTo(NextTarget(companion.id, "a", null))
        assertThat(next("fox")).isEqualTo(NextTarget("fox", "b", ReasoningEffort.LOW)) // both the model's own
        assertThat(next("fox", "a", ReasoningEffort.HIGH)).isEqualTo(NextTarget("fox", "a", ReasoningEffort.HIGH))
        assertThat(next("owl")).isEqualTo(NextTarget("owl", "a", ReasoningEffort.LOW))
        // Gone, turned off, or a level the model does not take: the next one counts.
        assertThat(next("deleted", "deleted")).isEqualTo(next())
        assertThat(next("fox", "off")).isEqualTo(next("fox"))
        assertThat(next("owl", effort = ReasoningEffort.MAX)).isEqualTo(next("owl"))
        assertThat(next("owl", "plain", ReasoningEffort.HIGH)).isEqualTo(NextTarget("owl", "plain", null))

        settings = AppSettings(defaultPersonaId = "owl", defaultEffort = ReasoningEffort.HIGH)
        assertThat(next()).isEqualTo(NextTarget("owl", null, null)) // no model, so nothing to think with
        assertThat(next("fox")).isEqualTo(NextTarget("fox", "b", ReasoningEffort.HIGH))
    }

    // --- Titles ---

    @Test
    fun `titles are cleaned and the fallback never splits an emoji`() {
        assertThat(TitleGenerator.clean("\n\"Half-marathon plan.\"\nextra")).isEqualTo("Half-marathon plan")
        assertThat(TitleGenerator.clean("**《周末计划》**")).isEqualTo("周末计划")
        assertThat(TitleGenerator.clean(" \n \"\" ")).isNull()
        assertThat(TitleGenerator.fallback("  Plan my\n week  ")).isEqualTo("Plan my week")
        assertThat(TitleGenerator.fallback("a".repeat(39) + "🧁 cake")).isEqualTo("a".repeat(39) + "…")
    }
}
