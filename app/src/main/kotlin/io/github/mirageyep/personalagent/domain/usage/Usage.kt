package io.github.mirageyep.personalagent.domain.usage

import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import java.time.LocalDate

/** The time the usage page looks at. */
enum class UsageRange { MONTH, LAST_30_DAYS, ALL }

/** Time in epoch milliseconds, [until] excluded, in which a zone keeps one UTC offset. */
data class UsageStretch(val from: Long, val until: Long, val offsetMillis: Long)

/**
 * The calls of one local day that share a purpose, a model and whether they have a recorded cost and a long prompt.
 * [silent] of the [calls] came back without token counts.
 */
data class UsageSum(
    val day: LocalDate,
    val purpose: UsagePurpose,
    val providerId: String?,
    val modelId: String?,
    val recorded: Boolean,
    val longPrompt: Boolean,
    val calls: Int,
    val silent: Int,
    val costUsd: Double,
    val tokens: TokenSums
)

/**
 * What some calls cost. [estimated], [unpriced] and [silent] count calls without a recorded cost: priced at today's
 * prices, of a model without a price, and without token counts. The last two are in no cost.
 */
data class UsageAmount(
    val recordedUsd: Double = 0.0,
    val estimatedUsd: Double = 0.0,
    val calls: Int = 0,
    val estimated: Int = 0,
    val unpriced: Int = 0,
    val silent: Int = 0
) {
    /** Calls whose cost nobody knows. */
    val unknown: Int get() = unpriced + silent

    /** Null when the cost of no call is known, which is not the same as $0. */
    val costUsd: Double? get() = (recordedUsd + estimatedUsd).takeIf { calls > unknown }

    operator fun plus(other: UsageAmount) = UsageAmount(
        recordedUsd + other.recordedUsd,
        estimatedUsd + other.estimatedUsd,
        calls + other.calls,
        estimated + other.estimated,
        unpriced + other.unpriced,
        silent + other.silent
    )
}
