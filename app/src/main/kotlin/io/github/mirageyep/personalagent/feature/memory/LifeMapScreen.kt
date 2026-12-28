package io.github.mirageyep.personalagent.feature.memory

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.component.marked
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.core.ui.wideWindow
import io.github.mirageyep.personalagent.core.ui.withCost
import io.github.mirageyep.personalagent.domain.chat.HelperCost
import io.github.mirageyep.personalagent.domain.chat.HelperCosts
import io.github.mirageyep.personalagent.domain.memory.LifeMap
import io.github.mirageyep.personalagent.domain.memory.LifeMapView
import io.github.mirageyep.personalagent.domain.memory.LifeMapWriter
import io.github.mirageyep.personalagent.domain.memory.LifeSentence
import io.github.mirageyep.personalagent.domain.memory.LifeTopic
import io.github.mirageyep.personalagent.domain.repository.LifeMapRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import java.util.Objects
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class LifeMapData(
    val loading: Boolean = true,
    /** Null until one was written. */
    val view: LifeMapView? = null,
    val state: LifeMapWriter.State = LifeMapWriter.State.IDLE,
    /** There are more memories than one map can have. */
    val limited: Boolean = false
)

@HiltViewModel
class LifeMapViewModel
@Inject
constructor(
    map: LifeMapRepository,
    memories: MemoryRepository,
    settings: SettingsRepository,
    models: ModelRepository,
    providers: ProviderRepository,
    costs: HelperCosts,
    private val writer: LifeMapWriter
) : ViewModel() {
    val data: StateFlow<LifeMapData> =
        combine(map.observe(), memories.observeMemories(), writer.state) { pages, all, state ->
            LifeMapData(false, LifeMap.view(pages, all), state, LifeMap.usable(all).size > LifeMap.MAX_MEMORIES)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LifeMapData())

    /** Asked again whenever a model, a provider or a choice changes; null while no model can answer. */
    val helper: StateFlow<HelperCost?> =
        combine(settings.settings, models.observeModels(), providers.observeProviders()) { _, _, _ ->
            costs.of(LifeMapWriter.TYPICAL_INPUT, LifeMapWriter.TYPICAL_OUTPUT)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun write() = writer.write()
}

@Composable
fun LifeMapRoute(
    onBack: () -> Unit,
    onOpenSource: (conversationId: String, messageId: String?) -> Unit,
    viewModel: LifeMapViewModel = hiltViewModel(),
    memoryViewModel: MemoryViewModel = hiltViewModel()
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val helper by viewModel.helper.collectAsStateWithLifecycle()
    val memories by memoryViewModel.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LifeMapScreen(
        data = data,
        helper = helper,
        memories = remember(memories, context) { memories.shown.map { it.toUi(context) } },
        actions = memoryActions(memoryViewModel, snackbar, onBack, onOpenSource),
        onWrite = viewModel::write,
        snackbar = snackbar
    )
}

/**
 * The user's memories as short texts by topic. Each sentence opens the memories it was made from: in a sheet, or beside
 * the text in a wide window.
 */
@Composable
fun LifeMapScreen(
    data: LifeMapData,
    helper: HelperCost?,
    memories: List<MemoryUi>,
    actions: MemoryActions,
    onWrite: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    // Not its text, which would end up in the saved state. A new map or a sentence that is gone matches nothing.
    var openedId by rememberSaveable { mutableStateOf<Int?>(null) }
    fun id(sentence: LifeSentence) = Objects.hash(data.view?.createdAt, sentence.text)
    val opened = openedId?.let { id -> data.view?.pages?.flatMap { it.sentences }?.firstOrNull { id(it) == id } }
    val sources = opened?.let { sentence -> memories.filter { it.id in sentence.ids } }.orEmpty()
    val wide = wideWindow()
    var editing by remember { mutableStateOf<MemoryUi?>(null) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { PaTopBar(title = stringResource(R.string.life_map_title), onBack = actions.onBack) }
    ) { padding ->
        if (data.loading) return@Scaffold
        if (wide && data.view != null) {
            val direction = LocalLayoutDirection.current
            Row(Modifier.fillMaxSize().padding(end = padding.calculateEndPadding(direction))) {
                val left = PaddingValues(
                    start = padding.calculateStartPadding(direction),
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding()
                )
                Box(Modifier.weight(1f).semantics { isTraversalGroup = true }) {
                    Pages(left, data, helper, onWrite, opened) { openedId = id(it) }
                }
                VerticalDivider(Modifier.padding(top = padding.calculateTopPadding()))
                Box(
                    Modifier
                        .width(360.dp)
                        .fillMaxHeight()
                        .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
                        .semantics { isTraversalGroup = true }
                ) {
                    if (opened == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Note(stringResource(R.string.life_map_choose))
                        }
                    } else {
                        SourcesContent(sources, { editing = it })
                    }
                }
            }
            return@Scaffold
        }
        Pages(padding, data, helper, onWrite, opened = null) { openedId = id(it) }
    }
    if (opened != null && !wide) {
        CupcakeSheet({ openedId = null }) { _ ->
            SourcesContent(sources, {
                openedId = null
                editing = it
            })
        }
    }
    editing?.let { EditMemorySheet(it, actions) { editing = null } }
}

@Composable
private fun Pages(
    padding: PaddingValues,
    data: LifeMapData,
    helper: HelperCost?,
    onWrite: () -> Unit,
    /** Marked, because its memories stand beside it. */
    opened: LifeSentence?,
    onOpen: (LifeSentence) -> Unit
) {
    PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        val view = data.view
        if (view == null) {
            Start(data.state, helper, onWrite)
            return@PageColumn
        }
        Note(stringResource(R.string.life_map_written, mediumDate(view.createdAt), view.model.orEmpty()))
        if (data.limited) Note(stringResource(R.string.life_map_limit, LifeMap.MAX_MEMORIES))
        for (page in view.pages) {
            RowGroup(title = stringResource(page.topic.title())) {
                for (sentence in page.sentences) Sentence(sentence.text, sentence == opened) { onOpen(sentence) }
            }
        }
        if (view.changed) Note(stringResource(R.string.life_map_changed))
        Again(data.state, helper, onWrite)
    }
}

/** The memories a sentence was made from. */
@Composable
fun SourcesContent(memories: List<MemoryUi>, onOpen: (MemoryUi) -> Unit, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl),
    verticalArrangement = Arrangement.spacedBy(Spacing.s)
) {
    SheetTitle(stringResource(R.string.life_map_from))
    for (memory in memories) {
        MemoryCard(
            memory,
            Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) { onOpen(memory) }
    }
}

/** What it is and what it costs, before the first one. */
@Composable
private fun Start(state: LifeMapWriter.State, helper: HelperCost?, onWrite: () -> Unit) {
    if (helper == null) {
        Note(stringResource(R.string.chat_error_no_model))
        return
    }
    val about = stringResource(R.string.life_map_about, helper.model)
    Text(
        withCost(about, R.string.life_map_cost, helper.cost),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = Spacing.l)
    )
    if (state == LifeMapWriter.State.FAILED) {
        Again(state, helper, onWrite)
    } else {
        val writing = state == LifeMapWriter.State.WRITING
        Button(onClick = onWrite, enabled = !writing, modifier = Modifier.padding(horizontal = Spacing.l)) {
            Text(stringResource(if (writing) R.string.brief_writing else R.string.life_map_write))
        }
    }
}

@Composable
private fun Again(state: LifeMapWriter.State, helper: HelperCost?, onWrite: () -> Unit) = Column {
    TextButton(
        onClick = onWrite,
        enabled = helper != null && state != LifeMapWriter.State.WRITING,
        modifier = Modifier.padding(horizontal = Spacing.xs).semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Text(
            stringResource(
                when (state) {
                    LifeMapWriter.State.IDLE -> R.string.brief_refresh
                    LifeMapWriter.State.WRITING -> R.string.brief_writing
                    LifeMapWriter.State.FAILED -> R.string.brief_failed
                }
            )
        )
    }
    val cost = helper?.let { withCost("", R.string.life_map_cost, it.cost).trim() }
    if (!cost.isNullOrEmpty()) Note(cost)
}

@Composable
private fun Sentence(text: String, selected: Boolean, onClick: () -> Unit) = Text(
    text,
    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else Color.Unspecified,
    style = MaterialTheme.typography.bodyLarge,
    modifier =
        Modifier
            .fillMaxWidth()
            .marked(selected)
            .clickable(onClickLabel = stringResource(R.string.life_map_from), onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.s)
            .wrapContentHeight(Alignment.CenterVertically)
)

@Composable
private fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = Spacing.l)
)

@StringRes
private fun LifeTopic.title(): Int = when (this) {
    LifeTopic.PEOPLE -> R.string.life_people
    LifeTopic.WORK -> R.string.life_work
    LifeTopic.PLACES -> R.string.life_places
    LifeTopic.EVERYDAY -> R.string.life_everyday
    LifeTopic.PLANS -> R.string.life_plans
    LifeTopic.MILESTONES -> R.string.life_milestones
}
