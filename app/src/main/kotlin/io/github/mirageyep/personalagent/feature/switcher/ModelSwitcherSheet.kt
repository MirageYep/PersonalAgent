package io.github.mirageyep.personalagent.feature.switcher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.providers.CapabilityTags
import io.github.mirageyep.personalagent.feature.providers.modelMeta

private const val GROUP_PREVIEW = 8

@Composable
fun ModelSwitcherRoute(
    onDone: () -> Unit,
    onManageProviders: () -> Unit,
    conversationId: String? = null,
    viewModel: ModelSwitcherViewModel =
        hiltViewModel<ModelSwitcherViewModel, ModelSwitcherViewModel.Factory>(key = "switcher:$conversationId") {
            it.create(conversationId)
        }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ModelSwitcherContent(
        state = state,
        onSelect = { ref, forThread ->
            viewModel.select(ref, forThread)
            onDone()
        },
        onEffort = viewModel::setEffort,
        onManageProviders = onManageProviders
    )
}

/** Body of the model switcher bottom sheet (PLAN §6.5). */
@Composable
fun ModelSwitcherContent(
    state: SwitcherUiState,
    onSelect: (ref: String, forThread: Boolean) -> Unit,
    onEffort: (effort: ReasoningEffort?, forThread: Boolean) -> Unit,
    onManageProviders: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    var threadTab by rememberSaveable { mutableStateOf(true) }
    val applyToThread = threadTab && state.thread != null
    val choice = (if (applyToThread) state.thread else null) ?: state.default
    val expanded = remember { mutableStateOf(setOf<String>()) }
    val q = query.trim()
    fun matches(m: SwitcherModel) =
        q.isEmpty() || m.name.contains(q, true) || m.modelId.contains(q, true) || m.providerName.contains(q, true)

    if (state.isEmpty) {
        Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(
                icon = R.drawable.ic_key,
                title = stringResource(R.string.switcher_empty_title),
                body = stringResource(R.string.today_empty_body),
                action = { Button(onClick = onManageProviders) { Text(stringResource(R.string.providers_add)) } }
            )
        }
        return
    }
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Spacing.xxl)
    ) {
        item {
            Text(
                stringResource(R.string.switcher_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = Spacing.l)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                placeholder = { Text(stringResource(R.string.switcher_search)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)
            )
            if (state.thread != null) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Spacing.l)) {
                    SegmentedButton(applyToThread, { threadTab = true }, SegmentedButtonDefaults.itemShape(0, 2)) {
                        Text(stringResource(R.string.switcher_apply_thread))
                    }
                    SegmentedButton(!applyToThread, {
                        threadTab = false
                    }, SegmentedButtonDefaults.itemShape(1, 2)) {
                        Text(stringResource(R.string.switcher_apply_default))
                    }
                }
            }
            if (choice.efforts.isNotEmpty()) {
                SectionHeader(stringResource(R.string.switcher_effort), Modifier.padding(horizontal = Spacing.l))
                FlowRow(
                    Modifier.padding(horizontal = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    FilterChip(selected = choice.effort == null, onClick = {
                        onEffort(null, applyToThread)
                    }, label = { Text(stringResource(R.string.effort_default)) })
                    choice.efforts.forEach { e ->
                        FilterChip(selected = choice.effort == e, onClick = {
                            onEffort(e, applyToThread)
                        }, label = { Text(stringResource(e.labelRes())) })
                    }
                }
            }
        }
        val favorites = state.favorites.filter(::matches)
        if (favorites.isNotEmpty()) {
            item {
                SectionHeader(stringResource(R.string.switcher_favorites), Modifier.padding(horizontal = Spacing.l))
                FlowRow(
                    Modifier.padding(horizontal = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    favorites.forEach { m ->
                        FilterChip(selected = m.ref == choice.ref, onClick = {
                            onSelect(m.ref, applyToThread)
                        }, label = { Text(m.name) })
                    }
                }
            }
        }
        val recents = state.recents.filter(::matches)
        if (recents.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.switcher_recent), Modifier.padding(horizontal = Spacing.l)) }
            items(recents, key = {
                "recent:" + it.ref
            }) { m -> ModelOption(m, m.ref == choice.ref, showProvider = true) { onSelect(m.ref, applyToThread) } }
        }
        state.groups.forEach { g ->
            val models = g.models.filter(::matches)
            if (models.isEmpty()) return@forEach
            val open = g.providerId in expanded.value || q.isNotEmpty()
            item(key = "group:" + g.providerId) {
                SectionHeader("${g.providerName} (${models.size})", Modifier.padding(horizontal = Spacing.l))
            }
            items(if (open) models else models.take(GROUP_PREVIEW), key = { "model:" + it.ref }) { m ->
                ModelOption(m, m.ref == choice.ref, showProvider = false) { onSelect(m.ref, applyToThread) }
            }
            if (!open && models.size > GROUP_PREVIEW) {
                item(key = "more:" + g.providerId) {
                    TextButton(onClick = {
                        expanded.value += g.providerId
                    }, modifier = Modifier.padding(horizontal = Spacing.s)) {
                        Text(stringResource(R.string.switcher_show_all, models.size))
                    }
                }
            }
        }
        item {
            TextButton(
                onClick = onManageProviders,
                modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.s)
            ) {
                Text(stringResource(R.string.switcher_manage))
            }
        }
    }
}

@Composable
private fun ModelOption(m: SwitcherModel, active: Boolean, showProvider: Boolean, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        ),
        supportingContent = modelMeta(m.contextWindow, m.pricing).takeIf { it.isNotEmpty() }?.let { { Text(it) } },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                CapabilityTags(m.capabilities)
                if (active) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        modifier = Modifier.semantics { selected = active }.clickable(role = Role.RadioButton, onClick = onClick)
    ) {
        Text(
            if (showProvider) stringResource(R.string.switcher_model_with_provider, m.name, m.providerName) else m.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

fun ReasoningEffort.labelRes(): Int = when (this) {
    ReasoningEffort.NONE -> R.string.effort_none
    ReasoningEffort.LOW -> R.string.effort_low
    ReasoningEffort.MEDIUM -> R.string.effort_medium
    ReasoningEffort.HIGH -> R.string.effort_high
    ReasoningEffort.XHIGH -> R.string.effort_xhigh
    ReasoningEffort.MAX -> R.string.effort_max
}
