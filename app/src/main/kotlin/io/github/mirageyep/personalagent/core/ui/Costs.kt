package io.github.mirageyep.personalagent.core.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.domain.llm.CostCalculator

/** [about] with what it costs, or null for an unknown price. A free model needs no word about that. */
@Composable
fun withCost(about: String, @StringRes costs: Int, cost: Double?): String {
    val text =
        when (cost) {
            null -> stringResource(R.string.helper_cost_unknown)
            0.0 -> return about
            else -> stringResource(costs, CostCalculator.format(cost))
        }
    // Chinese has no space between sentences.
    return if (about.endsWith("。")) about + text else "$about $text"
}
