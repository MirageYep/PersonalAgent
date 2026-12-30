package io.github.mirageyep.personalagent.feature.switcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.OptionRow
import io.github.mirageyep.personalagent.core.designsystem.component.SearchField
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.lowWindow
import io.github.mirageyep.personalagent.core.ui.sidewaysScroll
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withTimeoutOrNull

/** Who answers the next message, and how hard it thinks. */
data class ModelSheetState(
    /** Every model there is to choose from. */
    val models: SwitcherUiState = SwitcherUiState(),
    val modelRef: String? = null,
    /** The levels the model takes; empty when there is nothing to choose. */
    val efforts: List<ReasoningEffort> = emptyList(),
    /** Null follows [defaultEffort]. */
    val effort: ReasoningEffort? = null,
    val defaultEffort: ReasoningEffort? = null,
    val modes: List<ModeUi> = emptyList()
)

class ModelSheetActions(
    val onModel: (String) -> Unit = {},
    val onEffort: (ReasoningEffort?) -> Unit = {},
    val onMode: (String) -> Unit = {},
    val onManageModels: () -> Unit = {},
    val onManageModes: () -> Unit = {}
)

/**
 * The model and its thinking level, in one sheet: the user's modes, which set both, then the models, and always in reach
 * at the lower edge the levels of the chosen one. It stays open after a choice, because there are two to make.
 */
@Composable
fun ModelSheetContent(state: ModelSheetState, actions: ModelSheetActions, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val models = state.models
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = Spacing.l, end = Spacing.s, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.model_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            if (!models.isEmpty) {
                IconButton(onClick = actions.onManageModels) {
                    Icon(
                        painterResource(R.drawable.ic_tune),
                        contentDescription = stringResource(R.string.switcher_manage),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (models.isEmpty) {
            EmptyState(
                icon = R.drawable.ic_key,
                title = stringResource(R.string.today_empty_title),
                body = stringResource(R.string.today_empty_body),
                action = {
                    Button(onClick = actions.onManageModels) { Text(stringResource(R.string.providers_add)) }
                }
            )
            return@Column
        }
        if (state.modes.isNotEmpty()) Modes(state.modes, actions)
        @Composable
        fun Search() = SearchField(
            query,
            { query = it },
            stringResource(R.string.choice_search),
            Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs)
        )
        val searchable = models.groups.sumOf { it.models.size } > SEARCH_FROM
        // It stays above a long list. In a low window it scrolls along, or nothing would be left of the list.
        val low = lowWindow()
        if (searchable && !low) Search()
        val searchScrolls = searchable && low
        val rows = rows(models, query.trim())
        val list = rememberLazyListState()
        val chosen = rows.indexOfFirst { it is SheetRow.Model && it.model.ref == state.modelRef }
        StartAt(list, if (chosen < 0) -1 else chosen + if (searchScrolls) 1 else 0, ready = rows.isNotEmpty())
        LazyColumn(
            Modifier.weight(1f, fill = false).fillMaxWidth(),
            list,
            contentPadding = PaddingValues(bottom = Spacing.m)
        ) {
            if (searchScrolls) item(key = "search") { Search() }
            items(rows, key = { it.key }) { row ->
                when (row) {
                    is SheetRow.Header ->
                        SectionHeader(row.name ?: stringResource(R.string.switcher_favorites), HeaderPadding)

                    is SheetRow.Model ->
                        OptionRow(
                            row.model.name,
                            row.model.ref == state.modelRef,
                            { actions.onModel(row.model.ref) },
                            supporting = row.model.providerName.takeIf { row.favorite }
                        )
                }
            }
            if (rows.isEmpty() && !models.loading) {
                item(key = "nothing") {
                    Text(
                        stringResource(R.string.threads_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Levels(state, actions.onEffort)
    }
}

/** What stands in the list of the models. */
private sealed interface SheetRow {
    val key: String

    /** Null for the favorites. */
    data class Header(val name: String?, override val key: String) : SheetRow

    data class Model(val model: SwitcherModel, val favorite: Boolean) : SheetRow {
        override val key get() = model.ref
    }
}

/** The favorites, then the models of each provider. A favorite stands at the top only, so that one row is marked. */
private fun rows(models: SwitcherUiState, query: String): List<SheetRow> = buildList {
    fun List<SwitcherModel>.found() =
        filter { m -> query.isEmpty() || listOf(m.name, m.modelId, m.providerName).any { it.contains(query, true) } }

    val favorites = models.favorites.found()
    if (favorites.isNotEmpty()) add(SheetRow.Header(null, "favorites"))
    favorites.mapTo(this) { SheetRow.Model(it, favorite = true) }
    val above = models.favorites.map { it.ref }.toSet()
    val named = above.isNotEmpty() || models.groups.size > 1
    models.groups.forEachIndexed { i, group ->
        val found = group.models.filter { it.ref !in above }.found()
        if (named && found.isNotEmpty()) add(SheetRow.Header(group.providerName, "group $i"))
        found.mapTo(this) { SheetRow.Model(it, favorite = false) }
    }
}

/** When the sheet opens, the row at [index] is in sight, with some of the list above it. Later only the user scrolls. */
@Composable
private fun StartAt(list: LazyListState, index: Int, ready: Boolean) {
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (started || !ready) return@LaunchedEffect
        started = true
        if (index < 0) return@LaunchedEffect
        withTimeoutOrNull(OPENS_MILLIS) {
            // Every height anew: what fits in the end needs no scrolling.
            snapshotFlow { list.layoutInfo.viewportSize.height }.filter { it > 0 }.collect { height ->
                list.scrollToItem(0)
                val row = list.layoutInfo.visibleItemsInfo.find { it.index == index }
                if (row == null || row.offset + row.size > list.layoutInfo.viewportEndOffset) {
                    list.scrollToItem(index, -height / 3)
                }
            }
        }
    }
}

/** The user's modes: one tap for persona, model and level. */
@Composable
private fun Modes(modes: List<ModeUi>, actions: ModelSheetActions) {
    Row(
        Modifier.sidewaysScroll().padding(horizontal = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        modes.forEach { ChoiceChip(it.name, it.current, { actions.onMode(it.id) }) }
        IconButton(onClick = actions.onManageModes) {
            Icon(
                painterResource(R.drawable.ic_edit),
                contentDescription = stringResource(R.string.modes_manage),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** The values themselves, as they are sent. The place stays as high as it is when a model has none. */
@Composable
private fun Levels(state: ModelSheetState, onEffort: (ReasoningEffort?) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = Spacing.m, bottom = Spacing.l)) {
        Row(Modifier.padding(horizontal = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Text(
                stringResource(R.string.switcher_effort),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            // What stands behind the choice, where its value does not say it.
            val meaning =
                when {
                    state.efforts.isEmpty() -> null

                    state.effort == null ->
                        state.defaultEffort?.let { stringResource(R.string.switcher_level_now, it.value) }

                    else ->
                        state.effort.labelRes()?.let { stringResource(it) }
                            ?.takeIf { !it.equals(state.effort.value, ignoreCase = true) }
                }
            if (meaning != null) {
                Text(
                    meaning,
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alignByBaseline()
                )
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget), contentAlignment = Alignment.CenterStart) {
            if (state.efforts.isEmpty()) {
                Text(
                    stringResource(R.string.switcher_no_levels),
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    modifier = Modifier.padding(horizontal = Spacing.l)
                )
            } else {
                // The chosen one is in sight with its margin, also when it is the last of many.
                val chosen = remember { BringIntoViewRequester() }
                var size by remember { mutableStateOf(IntSize.Zero) }
                val margin = with(LocalDensity.current) { Spacing.l.toPx() }
                LaunchedEffect(state.modelRef, state.effort, size) {
                    if (size != IntSize.Zero) chosen.bringIntoView(size.toSize().toRect().inflate(margin))
                }

                @Composable
                fun level(label: String, effort: ReasoningEffort?) = ChoiceChip(
                    label,
                    effort == state.effort,
                    { onEffort(effort) },
                    if (effort == state.effort) {
                        Modifier.bringIntoViewRequester(chosen).onSizeChanged { size = it }
                    } else {
                        Modifier
                    }
                )
                Row(
                    Modifier.sidewaysScroll().padding(horizontal = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    level(stringResource(R.string.effort_default), null)
                    state.efforts.forEach { level(it.value, it) }
                }
            }
        }
    }
}

private val HeaderPadding = Modifier.padding(horizontal = Spacing.l)

/** Shorter lists are read faster than searched. */
private const val SEARCH_FROM = 10

/** Until the sheet has come up and the keyboard, which it takes away, has gone. */
private const val OPENS_MILLIS = 800L
