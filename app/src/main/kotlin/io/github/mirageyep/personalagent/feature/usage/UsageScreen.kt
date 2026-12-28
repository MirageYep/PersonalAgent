package io.github.mirageyep.personalagent.feature.usage

import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.compactTokens
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.usage.UsageAmount
import io.github.mirageyep.personalagent.domain.usage.UsageCsv
import io.github.mirageyep.personalagent.domain.usage.UsageGrouping
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.domain.usage.UsageRow
import io.github.mirageyep.personalagent.domain.usage.UsageSubject
import io.github.mirageyep.personalagent.domain.usage.UsageSummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val MaxCostWidth = 132.dp

@Composable
fun UsageRoute(onBack: () -> Unit, onOpenPrices: () -> Unit, viewModel: UsageViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val resources by rememberUpdatedState(LocalResources.current)
    val snackbar = remember { SnackbarHostState() }
    val export =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri != null) viewModel.export { resolver.openOutputStream(uri, "wt") }
        }
    LaunchedEffect(viewModel) {
        viewModel.exported.collect { ok ->
            val text = if (ok) R.string.usage_exported else R.string.thread_export_failed
            snackbar.showSnackbar(resources.getString(text))
        }
    }
    UsageScreen(
        state,
        onBack = onBack,
        onRange = viewModel::select,
        onOpenPrices = onOpenPrices,
        onExport = { state.report?.let { export.launch(UsageCsv.fileName(it.days)) } },
        snackbar = snackbar
    )
}

/** What Cupcake's calls cost (PLAN §9.4.22). A number that is missing or estimated is named, never shown as $0. */
@Composable
fun UsageScreen(
    state: UsageUiState,
    onBack: () -> Unit,
    onRange: (UsageRange) -> Unit,
    onOpenPrices: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { PaTopBar(title = stringResource(R.string.usage_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding) {
            val report = state.report
            if (state.empty) {
                EmptyState(
                    icon = R.drawable.ic_bar_chart,
                    title = stringResource(R.string.usage_empty_title),
                    body = stringResource(R.string.usage_empty_body),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                // Chips wrap where a large font leaves no room beside each other.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    ChoiceChip(stringResource(R.string.usage_month), state.range == UsageRange.MONTH, {
                        onRange(UsageRange.MONTH)
                    })
                    ChoiceChip(stringResource(R.string.usage_30_days), state.range == UsageRange.LAST_30_DAYS, {
                        onRange(UsageRange.LAST_30_DAYS)
                    })
                    ChoiceChip(stringResource(R.string.usage_all), state.range == UsageRange.ALL, {
                        onRange(UsageRange.ALL)
                    })
                }
                if (report != null) Report(report)
            }
            if (report != null || state.empty) {
                RowGroup(Modifier.padding(top = Spacing.xl)) {
                    ListRow(
                        title = stringResource(R.string.prices_title),
                        supporting =
                            state.pricesUpdatedAt?.let { stringResource(R.string.prices_updated, mediumDate(it)) }
                                ?: stringResource(R.string.prices_about),
                        leadingIcon = R.drawable.ic_refresh,
                        trailing = { Chevron() },
                        onClick = onOpenPrices
                    )
                    if (report != null) {
                        ListRow(
                            title = stringResource(R.string.usage_export),
                            supporting =
                                stringResource(
                                    if (state.exporting) R.string.data_working else R.string.usage_export_about
                                ),
                            leadingIcon = R.drawable.ic_upload,
                            onClick = { if (!state.exporting) onExport() }
                        )
                    }
                }
                Text(
                    stringResource(R.string.usage_footnote),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.l)
                )
            }
        }
    }
}

@Composable
private fun Report(report: UsageReport) {
    val summary = report.summary
    if (summary.total.calls == 0) {
        Text(
            stringResource(R.string.usage_none),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xl)
        )
        return
    }
    Total(summary)
    if (summary.bars.any { it.amount.costUsd != null }) ChartCard(report)
    Lists(report)
    Figures(summary)
}

@Composable
private fun Total(summary: UsageSummary) {
    val total = summary.total
    Column(
        Modifier
            .padding(horizontal = Spacing.l)
            .padding(top = Spacing.l)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        Text(costText(total), style = MaterialTheme.typography.headlineLarge)
        Text(
            listOf(callsText(total.calls), tokensText(summary.tokens)).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (total.estimated > 0) {
            val amount = CostCalculator.format(total.estimatedUsd)
            Remark(pluralStringResource(R.plurals.usage_estimated, total.estimated, total.estimated, amount))
        }
        if (total.unpriced > 0) {
            Remark(pluralStringResource(R.plurals.usage_unpriced, total.unpriced, total.unpriced))
        }
        if (total.silent > 0) Remark(pluralStringResource(R.plurals.usage_silent, total.silent, total.silent))
    }
}

@Composable
private fun Remark(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun ChartCard(report: UsageReport) {
    val bars = report.summary.bars
    val dates = dateFormat(report.days.monthly)
    // At first the newest bar that is not in the future.
    val newest = bars.indexOfLast { it.date <= report.days.today }.coerceAtLeast(0)
    var choice by rememberSaveable(report.range, report.days.today.toEpochDay()) { mutableIntStateOf(newest) }
    val selected = choice.coerceIn(0, bars.lastIndex)
    val bar = bars[selected]
    val label = stringResource(if (report.days.monthly) R.string.usage_chart_months else R.string.usage_chart_days)
    val line =
        listOfNotNull(
            stringResource(
                R.string.usage_bar,
                dates.format(bar.date),
                if (bar.amount.calls == 0) CostCalculator.format(0.0) else costText(bar.amount),
                callsText(bar.amount.calls)
            ),
            withoutCostText(bar.amount)
        ).joinToString(" · ")
    RowGroup(title = label) {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
            // TalkBack reads it as the state of the chart.
            Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics {})
            UsageChart(bars, selected, { choice = it }, label, line, { dates.format(it.date) })
        }
    }
}

@Composable
private fun Lists(report: UsageReport) {
    var grouping by rememberSaveable { mutableStateOf(UsageGrouping.MODEL) }
    val dates = dateFormat(report.days.monthly)
    FlowRow(Modifier.padding(top = Spacing.xl), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        for (choice in UsageGrouping.entries) {
            val label =
                when (choice) {
                    UsageGrouping.MODEL -> R.string.details_model
                    UsageGrouping.PROVIDER -> R.string.details_provider
                    UsageGrouping.PURPOSE -> R.string.usage_by_purpose
                    UsageGrouping.DATE -> if (report.days.monthly) R.string.usage_by_month else R.string.usage_by_day
                }
            ChoiceChip(stringResource(label), grouping == choice, { grouping = choice })
        }
    }
    RowGroup {
        for (row in report.summary.rows.getValue(grouping)) UsageListRow(row, dates)
    }
}

@Composable
private fun UsageListRow(row: UsageRow, dates: DateTimeFormatter) {
    val deleted = stringResource(R.string.usage_provider_deleted)
    val (title, provider) =
        when (val s = row.subject) {
            is UsageSubject.OfModel -> (s.name ?: s.modelId ?: "–") to (s.provider ?: deleted)
            is UsageSubject.OfProvider -> (s.name ?: deleted) to null
            is UsageSubject.OfPurpose -> stringResource(s.purpose.labelRes()) to null
            is UsageSubject.OfDate -> dates.format(s.date) to null
        }
    val tokens = row.tokens.takeIf { it.input > 0 || it.output > 0 }?.let { tokensText(it) }
    ListRow(
        title = title,
        supporting =
            listOfNotNull(provider, callsText(row.amount.calls), tokens, withoutCostText(row.amount))
                .joinToString(" · "),
        trailing = {
            Text(
                costText(row.amount),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.End,
                // "Cost unknown" breaks at the space before it squeezes the name in a large font.
                modifier = Modifier.widthIn(max = MaxCostWidth),
                color =
                    if (row.amount.costUsd == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
            )
        },
        modifier = Modifier.semantics(mergeDescendants = true) {}
    )
}

/** Where the tokens went, and what the cache did for the cost. */
@Composable
private fun Figures(summary: UsageSummary) {
    val t = summary.tokens
    RowGroup(title = stringResource(R.string.usage_tokens)) {
        Column(Modifier.padding(vertical = Spacing.s)) {
            Figure(R.string.details_input, t.input)
            Figure(R.string.details_output, t.output)
            if (t.cacheRead > 0) Figure(R.string.details_cache_read, t.cacheRead)
            if (t.cacheWrite > 0) Figure(R.string.details_cache_write, t.cacheWrite)
            if (t.reasoning > 0) Figure(R.string.details_reasoning, t.reasoning)
            if (t.searches > 0) Figure(R.string.details_web_searches, t.searches)
            val saved = summary.savedByCachingUsd
            if (saved != null && saved != 0.0) {
                val text = if (saved > 0) R.string.usage_cache_saved else R.string.usage_cache_lost
                Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)) {
                    Text(
                        stringResource(text, CostCalculator.format(abs(saved))),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.usage_cache_about),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun Figure(label: Int, count: Long) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.l, vertical = Spacing.s)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.l)
    ) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            String.format(LocalConfiguration.current.locales[0], "%,d", count),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun costText(amount: UsageAmount) =
    amount.costUsd?.let(CostCalculator::format) ?: stringResource(R.string.usage_cost_unknown)

@Composable
private fun callsText(calls: Int) = pluralStringResource(R.plurals.usage_calls, calls, calls)

@Composable
private fun tokensText(tokens: TokenSums) =
    stringResource(R.string.chat_usage, compactTokens(tokens.input), compactTokens(tokens.output))

/** How many calls a cost leaves out; null when it is complete or not known at all. */
@Composable
private fun withoutCostText(amount: UsageAmount): String? =
    amount.unknown.takeIf { it > 0 && amount.costUsd != null }?.let { stringResource(R.string.usage_without_cost, it) }

/** "Dec 22" or "Dec 2026", as the reader's language writes it. */
@Composable
private fun dateFormat(monthly: Boolean): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, monthly) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (monthly) "yMMM" else "MMMd"), locale)
    }
}

private fun UsagePurpose.labelRes() = when (this) {
    UsagePurpose.CHAT -> R.string.usage_purpose_chat
    UsagePurpose.TITLE -> R.string.usage_purpose_title
    UsagePurpose.MEMORY -> R.string.usage_purpose_memory
    UsagePurpose.TEST -> R.string.usage_purpose_test
    UsagePurpose.SUMMARY -> R.string.usage_purpose_summary
    UsagePurpose.TASK -> R.string.usage_purpose_task
    UsagePurpose.BRIEF -> R.string.day_title
    UsagePurpose.TIDY -> R.string.memory_tidy_title
    UsagePurpose.EMBEDDING -> R.string.meaning_title
    UsagePurpose.LIFE_MAP -> R.string.life_map_title
}
