package io.github.mirageyep.personalagent.feature.providers

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import java.math.BigDecimal
import java.net.URI
import java.util.Locale

/** Pure formatting helpers shared by the provider, model and switcher screens. */
object ModelFormat {
    /** 200000 → "200K", 1000000 → "1M", 1050000 → "1.05M". */
    fun tokens(n: Int): String = when {
        n >= 1_000_000 -> trim(n / 1_000_000.0) + "M"
        n >= 1_000 -> trim(n / 1_000.0, decimals = 0) + "K"
        else -> n.toString()
    }

    /** "$2/$10" (USD per million input/output tokens), or null when the price is unknown. */
    fun price(p: ModelPricing?): String? {
        val input = p?.inputPerMTok ?: return null
        val output = p.outputPerMTok ?: return null
        return "$" + trim(input) + "/$" + trim(output)
    }

    /** A price in full: "2", "0.003". */
    fun full(usd: Double): String = BigDecimal.valueOf(usd).stripTrailingZeros().toPlainString()

    /** A multiple of a price: "5", "1.5". */
    fun factor(v: Double): String = trim(v)

    /** Host (and non-default port) of a base URL, for display. */
    fun host(url: String): String = runCatching {
        val u = URI(url.trim())
        val h = u.host ?: return url
        if (u.port > 0) "$h:${u.port}" else h
    }.getOrDefault(url)

    private fun trim(v: Double, decimals: Int = 2): String {
        val s = String.format(Locale.ROOT, "%.${decimals}f", v)
        return if ('.' in s) s.trimEnd('0').trimEnd('.') else s
    }
}

@StringRes
fun ApiFormat.labelRes(): Int = when (this) {
    ApiFormat.ANTHROPIC_MESSAGES -> R.string.format_anthropic
    ApiFormat.OPENAI_CHAT -> R.string.format_openai
    ApiFormat.OPENAI_RESPONSES -> R.string.format_openai_responses
    ApiFormat.GEMINI_INTERACTIONS -> R.string.format_gemini
}

/** Formats the gateway can talk to today. */
val SupportedFormats =
    listOf(
        ApiFormat.OPENAI_CHAT,
        ApiFormat.OPENAI_RESPONSES,
        ApiFormat.ANTHROPIC_MESSAGES,
        ApiFormat.GEMINI_INTERACTIONS
    )

@StringRes
fun ConnectionStatus.labelRes(): Int = when (this) {
    ConnectionStatus.OK -> R.string.test_ok
    ConnectionStatus.AUTH_FAILED -> R.string.test_auth_failed
    ConnectionStatus.UNREACHABLE -> R.string.test_unreachable
    ConnectionStatus.LAN_PERMISSION_NEEDED -> R.string.test_lan_needed
    ConnectionStatus.INSECURE_URL -> R.string.test_insecure
    ConnectionStatus.NO_MODEL_LIST -> R.string.test_no_list
    ConnectionStatus.ERROR -> R.string.test_error
}

fun ConnectionStatus.pillStatus(): Status = when (this) {
    ConnectionStatus.OK -> Status.Ok

    ConnectionStatus.LAN_PERMISSION_NEEDED, ConnectionStatus.INSECURE_URL, ConnectionStatus.NO_MODEL_LIST ->
        Status.Warning

    else -> Status.Error
}

/** "OK · 142 ms · 2 min. ago": status, latency and age, never color alone. */
@Composable
fun TestResultPill(result: ConnectionTestResult, now: Long, modifier: Modifier = Modifier) {
    val parts = mutableListOf(stringResource(result.status.labelRes()))
    if (result.status ==
        ConnectionStatus.OK
    ) {
        result.latencyMs?.let { parts += stringResource(R.string.test_latency, it) }
    }
    parts +=
        if (now - result.at < DateUtils.MINUTE_IN_MILLIS) {
            stringResource(R.string.test_just_now)
        } else {
            DateUtils
                .getRelativeTimeSpanString(result.at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
                .toString()
        }
    StatusPill(result.status.pillStatus(), parts.joinToString(" · "), modifier)
}

/** [V] [R] [T] capability tags with a spoken description. */
@Composable
fun CapabilityTags(caps: ModelCapabilities, modifier: Modifier = Modifier) {
    val tags =
        buildList {
            if (caps.vision) add("V" to R.string.cap_vision)
            if (caps.reasoning) add("R" to R.string.cap_reasoning)
            if (caps.tools) add("T" to R.string.cap_tools)
        }
    if (tags.isEmpty()) return
    val description = tags.map { stringResource(it.second) }.joinToString()
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xxs),
        modifier = modifier.clearAndSetSemantics { contentDescription = description }
    ) {
        tags.forEach { (letter, _) -> Tag(letter) }
    }
}

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, emphasized: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = if (emphasized) c.primaryContainer else c.surfaceContainerHighest,
        contentColor = if (emphasized) c.onPrimaryContainer else c.onSurfaceVariant,
        modifier = modifier
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(
                horizontal = Spacing.xs,
                vertical =
                    Spacing.xxs / 2
            )
        )
    }
}

/** What long prompts cost, in words. */
@Composable
fun longPromptText(price: LongPromptPrice): String = stringResource(
    R.string.price_long,
    ModelFormat.tokens(price.aboveTokens),
    ModelFormat.factor(price.inputFactor),
    ModelFormat.factor(price.outputFactor)
)

/** "1M · $4/$20" style meta line for a model. */
fun modelMeta(contextWindow: Int?, pricing: ModelPricing?): String =
    listOfNotNull(contextWindow?.let { ModelFormat.tokens(it) }, ModelFormat.price(pricing)).joinToString(" · ")
