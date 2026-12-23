package io.github.mirageyep.personalagent.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.pricing.PriceChange
import io.github.mirageyep.personalagent.domain.pricing.PriceNote
import io.github.mirageyep.personalagent.domain.pricing.PriceTargets
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.feature.usage.PricesScreen
import io.github.mirageyep.personalagent.feature.usage.PricesStep
import io.github.mirageyep.personalagent.feature.usage.PricesUiState
import io.github.mirageyep.personalagent.feature.usage.UsageScreen
import io.github.mirageyep.personalagent.feature.usage.UsageUiState
import io.github.mirageyep.personalagent.testing.UsageSamples
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The usage page (PLAN §9.4.22). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1300dp-xhdpi")
class UsageScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun snap(
        name: String,
        darkTheme: Boolean = false,
        fontScale: Float = 1f,
        click: String? = null,
        content: @Composable () -> Unit
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) { content() }
            }
        }
        click?.let { composeRule.onNodeWithText(it).performClick() }
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage(
            "src/test/screenshots/$name.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)
            )
        )
    }

    @Composable
    private fun Usage(events: List<UsageEvent>, range: UsageRange = UsageRange.MONTH) =
        UsageScreen(UsageUiState(range, UsageSamples.report(events, range)), {}, {}, {}, {})

    @Test
    fun usage() = snap("usage") { Usage(UsageSamples.month) }

    @Test
    @Config(qualifiers = "w411dp-h1300dp-night-xhdpi")
    fun usage_dark() = snap("usage_dark", darkTheme = true, click = "Purpose") { Usage(UsageSamples.month) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1300dp-xhdpi")
    fun usage_zh() = snap("usage_zh") {
        val years = (0L..30L).map { m -> UsageSamples.call(3, cost = 1.0 + m % 7).ago(m * 30) }
        Usage(UsageSamples.month + years, UsageRange.ALL)
    }

    @Test
    @Config(qualifiers = "w360dp-h2200dp-xhdpi")
    fun usage_fontScale2() = snap("usage_font2x", fontScale = 2f) { Usage(UsageSamples.month) }

    @Test
    fun usage_first_day() = snap("usage_first_day") { Usage(listOf(UsageSamples.call(22))) }

    @Test
    fun usage_spike() = snap("usage_spike") {
        Usage(UsageSamples.month + UsageSamples.call(11, cost = 48.0, hour = 20), UsageRange.LAST_30_DAYS)
    }

    @Test
    fun usage_cost_unknown() = snap("usage_cost_unknown") {
        val flash = UsageSamples.models.last()
        Usage(
            listOf(
                UsageSamples.call(20, flash, TokenUsage(120_000, 3_000), cost = null),
                UsageSamples.call(21, flash, TokenUsage(), cost = null)
            )
        )
    }

    @Test
    @Config(qualifiers = PHONE)
    fun usage_empty() = snap("usage_empty") { UsageScreen(UsageUiState(empty = true), {}, {}, {}, {}) }

    private val flash = UsageSamples.models.last()
    private val preview =
        PricesStep.Preview(
            listOf(
                change(
                    flash.copy(contextWindow = null, maxOutputTokens = null),
                    ModelPricing(0.15, 0.6, 0.003),
                    "DeepSeek"
                )
                    .copy(
                        contextWindow = 1_048_576,
                        maxOutputTokens = 393_216,
                        notes = listOf(PriceNote.AtHours(2.0))
                    ),
                change(
                    UsageSamples.models[1].copy(pricing = ModelPricing(0.1, 0.5, 0.01, 0.125)),
                    UsageSamples.models[1].pricing!!,
                    "Anthropic"
                ),
                change(UsageSamples.models[2], ModelPricing(3.0, 12.0, 0.15, 3.75), "OpenAI").copy(own = true),
                change(
                    testModel(displayName = "Gemini 3.8 Flash", pricing = ModelPricing(0.1, 0.4)),
                    ModelPricing(1.5, 7.5, 0.15),
                    "Google"
                )
                    .copy(far = true, notes = listOf(PriceNote.Until(LocalDate.of(2027, 1, 1))))
            ),
            unlisted = listOf(testModel(displayName = "gpt-experimental")),
            unusable = listOf(testProvider(name = "Mistral"))
        )

    private fun change(model: ModelConfig, new: ModelPricing, provider: String) =
        PriceChange(model, provider, new, null, null, emptyList(), own = false, far = false)

    @Composable
    private fun Prices(step: PricesStep, withLimits: Boolean = false) {
        val others = listOf(testProvider(name = "OpenRouter"), testProvider(name = "Ollama"))
        val state = PricesUiState(PriceTargets(UsageSamples.providers, others), step, withLimits)
        PricesScreen(state, {}, {}, { _, _ -> }, {}, {})
    }

    @Test
    @Config(qualifiers = PHONE)
    fun prices() = snap("prices") { Prices(PricesStep.Ready) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun prices_offline() = snap("prices_offline", darkTheme = true) { Prices(PricesStep.Offline) }

    @Test
    fun prices_preview() = snap("prices_preview") { Prices(preview) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1300dp-xhdpi")
    fun prices_preview_zh() = snap("prices_preview_zh") { Prices(preview, withLimits = true) }

    @Test
    @Config(qualifiers = "w360dp-h2200dp-xhdpi")
    fun prices_preview_fontScale2() = snap("prices_preview_font2x", fontScale = 2f) {
        Prices(preview, withLimits = true)
    }

    private fun UsageEvent.ago(days: Long) = copy(id = "$id-$days", at = at - days * 86_400_000)
}
