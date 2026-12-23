package io.github.mirageyep.personalagent.feature.usage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.pricing.PriceChange
import io.github.mirageyep.personalagent.domain.pricing.PriceNote
import io.github.mirageyep.personalagent.domain.pricing.PriceTargets
import io.github.mirageyep.personalagent.feature.providers.ModelFormat
import io.github.mirageyep.personalagent.feature.providers.longPromptText

@Composable
fun PricesRoute(onBack: () -> Unit, viewModel: PricesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources by rememberUpdatedState(LocalResources.current)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.saved.collect { snackbar.showSnackbar(resources.getString(R.string.prices_saved)) }
    }
    PricesScreen(
        state,
        onBack = onBack,
        onLoad = viewModel::load,
        onChoose = viewModel::choose,
        onWithLimits = viewModel::setWithLimits,
        onSave = viewModel::save,
        snackbar = snackbar
    )
}

/** Reads public price lists when the user asks for them, and saves only what the user has seen and chosen. */
@Composable
fun PricesScreen(
    state: PricesUiState,
    onBack: () -> Unit,
    onLoad: () -> Unit,
    onChoose: (PriceChange, Boolean) -> Unit,
    onWithLimits: (Boolean) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { PaTopBar(title = stringResource(R.string.prices_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding) {
            val targets = state.targets ?: return@PageColumn
            val step = state.step
            when {
                targets.listed.isEmpty() -> {
                    EmptyState(
                        icon = R.drawable.ic_bar_chart,
                        title = stringResource(R.string.prices_none_title),
                        body = stringResource(R.string.prices_none_body),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Skipped(targets)
                }

                step is PricesStep.Preview -> Preview(state, step, onChoose, onWithLimits, onSave)

                else -> Question(targets, step, onLoad)
            }
        }
    }
}

/** What will be asked, before anything is. */
@Composable
private fun Question(targets: PriceTargets, step: PricesStep, onLoad: () -> Unit) {
    val loading = step == PricesStep.Loading
    Line(stringResource(R.string.prices_intro))
    RowGroup {
        for (provider in targets.listed) {
            ListRow(title = provider.name, supporting = ModelFormat.host(provider.baseUrl))
        }
    }
    Skipped(targets)
    if (step == PricesStep.Offline) Line(stringResource(R.string.prices_offline), MaterialTheme.colorScheme.error)
    if (loading) {
        val label = stringResource(R.string.prices_loading)
        LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
    }
    Button(onClick = onLoad, enabled = !loading, modifier = Modifier.padding(Spacing.l)) {
        Text(stringResource(if (loading) R.string.prices_loading else R.string.prices_get))
    }
}

@Composable
private fun Preview(
    state: PricesUiState,
    preview: PricesStep.Preview,
    onChoose: (PriceChange, Boolean) -> Unit,
    onWithLimits: (Boolean) -> Unit,
    onSave: () -> Unit
) {
    if (preview.unusable.isNotEmpty()) {
        Line(stringResource(R.string.prices_unusable, preview.unusable.joinToString { it.name }))
    }
    val rows = state.rows
    if (rows.isNotEmpty()) {
        RowGroup { for (row in rows) ChangeRow(row, state.isChosen(row), state.withLimits) { onChoose(row, it) } }
    } else if (state.targets?.listed.orEmpty().any { it !in preview.unusable }) {
        Line(stringResource(R.string.prices_current))
    }
    if (state.limitsMissing) {
        RowGroup(Modifier.padding(top = Spacing.l)) {
            SwitchRow(
                title = stringResource(R.string.prices_limits),
                checked = state.withLimits,
                onChange = onWithLimits,
                supporting = stringResource(R.string.prices_limits_about)
            )
        }
    }
    if (preview.unlisted.isNotEmpty()) {
        Line(
            stringResource(R.string.prices_unlisted, preview.unlisted.joinToString { it.displayName }),
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (rows.isNotEmpty()) {
        val count = state.chosen.size
        Button(onClick = onSave, enabled = count > 0, modifier = Modifier.padding(Spacing.l)) {
            Text(pluralStringResource(R.plurals.prices_save, count, count))
        }
    }
}

@Composable
private fun ChangeRow(change: PriceChange, chosen: Boolean, withLimits: Boolean, onChoose: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = chosen, role = Role.Checkbox, onValueChange = onChoose)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l)
    ) {
        Checkbox(checked = chosen, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(change.model.displayName, style = MaterialTheme.typography.bodyLarge)
            Small(change.providerName)
            if (change.changesPrice) {
                PriceLines(change.model.pricing, change.pricing)
                if (change.own) Small(stringResource(R.string.price_own), MaterialTheme.colorScheme.onSurface)
                if (change.far) Small(stringResource(R.string.price_far), MaterialTheme.colorScheme.onSurface)
                for (note in change.notes) Small(noteText(note))
            }
            if (withLimits && change.addsLimits) {
                Small(
                    stringResource(
                        R.string.prices_limits_line,
                        limitText(change.model.contextWindow ?: change.contextWindow),
                        limitText(change.model.maxOutputTokens ?: change.maxOutputTokens)
                    ),
                    MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** One line for each price that changes. */
@Composable
private fun PriceLines(old: ModelPricing?, new: ModelPricing) {
    val lines =
        listOf(
            Triple(R.string.model_price_in, old?.inputPerMTok, new.inputPerMTok),
            Triple(R.string.model_price_out, old?.outputPerMTok, new.outputPerMTok),
            Triple(R.string.model_price_cache_read, old?.cacheReadPerMTok, new.cacheReadPerMTok),
            Triple(R.string.model_price_cache_write, old?.cacheWritePerMTok, new.cacheWritePerMTok)
        )
    for ((label, before, after) in lines) {
        if (before != after) Change(stringResource(label), priceText(before), priceText(after))
    }
    val long = new.longPrompt
    when {
        long == old?.longPrompt -> Unit
        long != null -> Small(longPromptText(long), MaterialTheme.colorScheme.onSurface)
        else -> old?.longPrompt?.let { Small("${longPromptText(it)} → ${stringResource(R.string.price_none)}") }
    }
}

@Composable
private fun Change(label: String, before: String, after: String) {
    // An arrow is not read out.
    val spoken = stringResource(R.string.price_change_cd, label, before, after)
    Text(
        stringResource(R.string.price_change, label, before, after),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.semantics { contentDescription = spoken }
    )
}

@Composable
private fun noteText(note: PriceNote): String = when (note) {
    is PriceNote.Until -> stringResource(R.string.price_until, mediumDate(note.date))
    is PriceNote.From -> stringResource(R.string.price_from, mediumDate(note.date))
    is PriceNote.AtHours -> stringResource(R.string.price_hours, ModelFormat.factor(note.factor))
}

@Composable
private fun priceText(usd: Double?): String = usd?.let(ModelFormat::full) ?: stringResource(R.string.price_none)

@Composable
private fun limitText(tokens: Int?): String = tokens?.let(ModelFormat::tokens) ?: stringResource(R.string.price_none)

@Composable
private fun Skipped(targets: PriceTargets) {
    if (targets.others.isEmpty()) return
    Line(
        stringResource(R.string.prices_skipped, targets.others.joinToString { it.name }),
        MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun Line(text: String, color: Color = MaterialTheme.colorScheme.onSurface) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = color,
    modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)
)

@Composable
private fun Small(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
