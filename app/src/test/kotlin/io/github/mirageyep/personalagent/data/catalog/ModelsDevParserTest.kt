package io.github.mirageyep.personalagent.data.catalog

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.pricing.ListedModel
import io.github.mirageyep.personalagent.domain.pricing.PriceHost
import io.github.mirageyep.personalagent.domain.pricing.PriceNote
import java.io.File
import java.time.LocalDate
import org.junit.Test

/**
 * `src/test/resources/modelsdev` holds the files of 2026-12-22, cut down to a few models and the fields read here. Claude
 * Opus 5.6 and Sonnet 5.6 come from the file of 2026-12-29.
 */
class ModelsDevParserTest {
    private val today = LocalDate.of(2026, 12, 22)

    private fun file(id: String, day: LocalDate = today) =
        ModelsDevParser.parse(File("src/test/resources/modelsdev/$id.json").readText(), day)!!

    private fun one(cost: String, limit: String = "{}", day: LocalDate = today): ListedModel? = ModelsDevParser.parse(
        """{"models":{"other":{"cost":$PLAIN},"m":{"limit":$limit,"cost":$cost}}}""",
        day
    )!!["m"]

    private fun text(input: String, output: String = "\"price\":10", rules: String = "") =
        """{"text":{"input":{$input},"output":{$output}},"multipliers":[$rules]}"""

    @Test
    fun `the lists give the prices of our catalog`() {
        val catalog = CatalogParser.models(File("src/main/assets/catalog/models.json").readText()).models
        var compared = 0
        for (host in PriceHost.entries.filter { it.presetId != null }) {
            val list = file(host.listId)
            for (model in catalog.filter { it.presetId == host.presetId }) {
                val ours = model.pricing ?: continue
                // Google's lists have no price for cache writes yet.
                val expected = if (host == PriceHost.GOOGLE) ours.copy(cacheWritePerMTok = null) else ours
                assertWithMessage(model.modelId).that(list.getValue(model.modelId).pricing).isEqualTo(expected)
                compared++
            }
        }
        assertThat(compared).isEqualTo(28)
    }

    @Test
    fun `long prompts cost a multiple above or from a limit`() {
        assertThat(file("anthropic").getValue("claude-haiku-5-5").pricing.longPrompt)
            .isEqualTo(LongPromptPrice(100_000, 5.0, 5.0))
        assertThat(file("openai").getValue("gpt-6.2-sol").pricing.longPrompt)
            .isEqualTo(LongPromptPrice(272_000, 2.0, 1.5))
        assertThat(file("google").getValue("deep-research-max-preview-04-2026").pricing.longPrompt)
            .isEqualTo(LongPromptPrice(200_000, 2.0, 1.5))
        // "From 200,000" at xAI.
        assertThat(file("xai").values.map { it.pricing.longPrompt }.distinct())
            .containsExactly(LongPromptPrice(199_999, 2.0, 2.0))
        assertThat(file("anthropic").getValue("claude-sonnet-5-5").pricing.longPrompt).isNull()
    }

    @Test
    fun `a price for a time is a note, not the price`() {
        val half = file("google").getValue("gemini-3.8-flash")
        assertThat(half.pricing).isEqualTo(ModelPricing(1.5, 7.5, 0.15))
        assertThat(half.notes).containsExactly(PriceNote.Until(LocalDate.of(2027, 1, 1)))
        val full = file("google", LocalDate.of(2027, 1, 1)).getValue("gemini-3.8-flash")
        assertThat(full).isEqualTo(half.copy(notes = emptyList()))

        val before = file("google").getValue("gemini-4-hydrogen")
        assertThat(before.pricing).isEqualTo(ModelPricing(1.5, 7.5, 0.075))
        assertThat(before.notes).containsExactly(PriceNote.From(LocalDate.of(2027, 1, 12)))
        val after = file("google", LocalDate.of(2027, 1, 12)).getValue("gemini-4-hydrogen")
        assertThat(after.pricing).isEqualTo(ModelPricing(1.5, 7.5, 0.075, 1.875))
        assertThat(after.notes).isEmpty()
        // "Until and including" ends a day later. A date of another tier or kind of price says nothing.
        val until = """{"when":{"date":{"lte":"2026-12-31"}},"factor":0.5}"""
        assertThat(one(text("\"price\":2", rules = until))!!.notes)
            .containsExactly(PriceNote.Until(LocalDate.of(2027, 1, 1)))
        assertThat(file("openai").getValue("gpt-6.2-sol").notes).isEmpty()
        val audio = """{"when":{"date":{"lt":"2027-01-01"}},"factor":{"audio":0.5}}"""
        assertThat(one(text("\"price\":2", rules = audio))!!.notes).isEmpty()
    }

    @Test
    fun `DeepSeek costs its normal price, with a note about the dear hours`() {
        val list = file("deepseek")
        assertThat(list.getValue("deepseek-flash").pricing).isEqualTo(ModelPricing(0.15, 0.6, 0.003))
        assertThat(list.getValue("deepseek-v4-pro").pricing).isEqualTo(ModelPricing(0.66, 1.98, 0.022))
        assertThat(list.values.flatMap { it.notes }.distinct()).containsExactly(PriceNote.AtHours(2.0))
        assertThat(list.getValue("deepseek-flash").contextWindow to list.getValue("deepseek-flash").maxOutputTokens)
            .isEqualTo(1_048_576 to 393_216)
    }

    @Test
    fun `models without a text price per token in both directions are left out`() {
        assertThat(file("openai").keys).doesNotContain("tts-1")
        assertThat(file("google").keys).containsNoneOf("gemini-3.8-flash-tts", "lyria-3-clip-preview")
        assertThat(file("groq").keys).doesNotContain("canopylabs/orpheus-arabic-saudi")
        assertThat(file("xai").keys).doesNotContain("grok-imagine-video")
        assertThat(one(text("\"price\":2,\"unit\":\"character\""))).isNull()
        assertThat(one(text("\"price\":2,\"unit\":\"token\""))!!.pricing).isEqualTo(ModelPricing(2.0, 10.0))
    }

    @Test
    fun `overrides merge field by field, then every multiplier applies`() {
        val cost =
            text(
                """"price":2,"cache":{"read":0.2,"write":{"5m":2.5,"1h":4}},"overrides":[
                {"when":{"batch":{"equals":false}},"price":3},
                {"when":{"region":{"in":["global","us"]}},"cache":{"read":0.3,"write":{"5m":3.5}}}]""",
                rules =
                    """{"when":{"batch":{"equals":false}},"factor":{"text":{"input":2,"output":{"price":1.5}}}},
                    {"when":{"all":[{"not":{"batch":{"equals":true}}},{"any":[{"batch":{"equals":true}},
                    {"region":{"equals":"global"}}]}]},"factor":0.5}"""
            )
        assertThat(one(cost)!!.pricing).isEqualTo(ModelPricing(3.0, 7.5, 0.3, 3.5))
        // Long prompts that cost less do not fit into a price of ours.
        assertThat(one(text(""""price":2,"overrides":[{"when":{"context":{"gt":9}},"price":1}]"""))).isNull()
    }

    @Test
    fun `rules for other requests and rules that are not understood change nothing`() {
        val rules =
            listOf(
                """{"service_tier":{"equals":"priority"}}""", """{"batch":{"equals":true}}""",
                """{"region":{"equals":"us"}}""", """{"not":{"region":{"equals":"global"}}}""",
                """{"holiday":{"equals":"CN"}}""", """{"moon":{"equals":"full"}}""",
                """{"not":{"moon":{"equals":"full"}}}""", """{"any":[{"batch":{"equals":false}},{"moon":{"gt":1}}]}""",
                """{"context":{"near":5}}""", """{"date":{"gt":"soon"}}""", """{"context":{"gt":1,"lt":5}}""",
                """{"batch":true}""", """{"all":7}"""
            )
        for (rule in rules) {
            val cost = text("\"price\":2", rules = """{"when":$rule,"factor":3}""")
            assertWithMessage(rule).that(one(cost)).isEqualTo(ListedModel("m", ModelPricing(2.0, 10.0), null, null))
        }
    }

    @Test
    fun `numbers that cannot be right cost only their model or limit`() {
        for (price in listOf("-1", "10001", "\"2\"", "null", "1e999999999", "{}")) {
            assertWithMessage(price).that(one(text("\"price\":$price"))).isNull()
        }
        assertThat(one(text("\"price\":2,\"cache\":{\"read\":-1}"))).isNull()
        assertThat(one(text(""""price":0.01,"overrides":[{"when":{"context":{"gt":9}},"price":2}]"""))).isNull()
        assertThat(one(PLAIN, """{"context":0,"output":100000001}""")).isEqualTo(
            ListedModel("m", ModelPricing(2.0, 10.0), null, null)
        )
        assertThat(one(PLAIN, """{"context":200000,"output":"64000"}""")!!.contextWindow).isEqualTo(200_000)
    }

    @Test
    fun `anything else is not a list`() {
        for (text in listOf(
            "",
            "<html>",
            "[]",
            "{}",
            """{"models":[]}""",
            """{"models":{}}""",
            """{"models":{"m":1}}"""
        )) {
            assertWithMessage(text).that(ModelsDevParser.parse(text, today)).isNull()
        }
    }

    private companion object {
        const val PLAIN = """{"text":{"input":{"price":2},"output":{"price":10}}}"""
    }
}
