package io.github.mirageyep.personalagent.feature.home

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.IncognitoChip
import io.github.mirageyep.personalagent.core.designsystem.component.ModelChip
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.PersonaChip
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.TabTopBar
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.OnKeyShortcut
import io.github.mirageyep.personalagent.feature.attachments.AttachmentStrip
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.rememberImagePicker
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.feature.memory.MemoryIcon
import io.github.mirageyep.personalagent.feature.personas.PersonaPickerContent
import io.github.mirageyep.personalagent.feature.switcher.ModelSwitcherRoute
import io.github.mirageyep.personalagent.feature.threads.ThreadRow
import io.github.mirageyep.personalagent.feature.threads.ThreadRowUi
import io.github.mirageyep.personalagent.feature.threads.toRow
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class Greeting { Morning, Afternoon, Evening, Night }

/** Picks the greeting for an hour of the day (0–23). */
fun greetingFor(hour: Int): Greeting = when (hour) {
    in 5..11 -> Greeting.Morning
    in 12..16 -> Greeting.Afternoon
    in 17..21 -> Greeting.Evening
    else -> Greeting.Night
}

data class TodayUiState(
    val dateText: String,
    val greeting: Greeting,
    val modelName: String? = null,
    /** Shows the hint to add a provider; off until the database has been read. */
    val needsProvider: Boolean = modelName == null,
    val enterToSend: Boolean = false,
    val vision: Boolean = false,
    val draftImages: DraftImages = DraftImages(),
    /** Null while loading. */
    val personaName: String? = null,
    val personaGreeting: String? = null,
    val incognito: Boolean = false,
    val rememberedToday: Int = 0,
    /** Newest first. */
    val recent: List<ThreadRowUi> = emptyList()
)

@Composable
fun TodayRoute(
    onOpenProviders: () -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenPersonas: () -> Unit,
    onOpenMemory: () -> Unit,
    request: LaunchRequest? = null,
    onRequestConsumed: () -> Unit = {},
    viewModel: TodayViewModel = hiltViewModel()
) {
    val locale = LocalConfiguration.current.locales[0]
    val context = LocalContext.current
    val data by viewModel.data.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val images by viewModel.draftImages.collectAsStateWithLifecycle()
    val pickImages = rememberImagePicker(viewModel::addImages)
    val currentOpenChat by rememberUpdatedState(onOpenChat)
    LaunchedEffect(viewModel) { viewModel.startedFlow.collect { currentOpenChat(it) } }
    var switching by rememberSaveable { mutableStateOf(false) }
    var choosingPersona by rememberSaveable { mutableStateOf(false) }
    val text = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(request) {
        when (request) {
            null, is LaunchRequest.ImportProviders -> return@LaunchedEffect

            LaunchRequest.NewThread -> focus.requestFocus()

            LaunchRequest.SwitchModel -> switching = true

            is LaunchRequest.Share -> {
                if (request.images.isNotEmpty()) viewModel.addImages(request.images)
                // What was already typed stays.
                if (request.text.isNotEmpty()) {
                    text.edit { append(if (length == 0) request.text else "\n" + request.text) }
                }
                focus.requestFocus()
            }
        }
        onRequestConsumed()
    }
    OnKeyShortcut(KeyShortcut.SwitchModel) { switching = true }
    val base =
        remember(locale) {
            val now = LocalDateTime.now()
            val pattern = DateFormat.getBestDateTimePattern(locale, "EEEMMMd")
            TodayUiState(
                dateText = now.format(DateTimeFormatter.ofPattern(pattern, locale)),
                greeting = greetingFor(now.hour)
            )
        }
    TodayScreen(
        state =
            base.copy(
                modelName = data.modelName,
                needsProvider = !data.loading && !data.hasModels,
                enterToSend = data.enterToSend,
                vision = data.vision,
                draftImages = images,
                personaName = data.persona?.name,
                personaGreeting = data.persona?.greeting,
                incognito = data.incognito,
                rememberedToday = data.rememberedToday,
                recent = remember(recent, context) { recent.map { it.toRow(context) } }
            ),
        onModelClick = { switching = true },
        onAddProvider = onOpenProviders,
        onSend = viewModel::start,
        onPickImages = pickImages,
        onRemoveImage = viewModel::removeImage,
        onOpenChat = onOpenChat,
        onPersonaClick = { choosingPersona = true },
        onIncognito = viewModel::setIncognito,
        onOpenMemory = onOpenMemory,
        draft = text,
        focusRequester = focus
    )
    if (choosingPersona) {
        CupcakeSheet(onDismiss = { choosingPersona = false }) { close ->
            PersonaPickerContent(
                personas = data.personas,
                selectedId = data.persona?.id,
                onSelect = {
                    viewModel.setPersona(it)
                    close()
                },
                onManage = {
                    choosingPersona = false
                    onOpenPersonas()
                }
            )
        }
    }
    if (switching) {
        CupcakeSheet(onDismiss = { switching = false }) { close ->
            ModelSwitcherRoute(
                onDone = close,
                onManageProviders = {
                    switching = false
                    onOpenProviders()
                }
            )
        }
    }
}

/** Home: date, greeting, the composer one tap away, the model chip and recent threads. */
@Composable
fun TodayScreen(
    state: TodayUiState,
    modifier: Modifier = Modifier,
    onModelClick: () -> Unit = {},
    onAddProvider: () -> Unit = {},
    onSend: (String) -> Unit = {},
    onPickImages: () -> Unit = {},
    onRemoveImage: (String) -> Unit = {},
    onOpenChat: (String) -> Unit = {},
    onPersonaClick: () -> Unit = {},
    onIncognito: (Boolean) -> Unit = {},
    onOpenMemory: () -> Unit = {},
    draft: TextFieldState = rememberTextFieldState(),
    focusRequester: FocusRequester? = null
) {
    Scaffold(
        modifier = modifier,
        topBar = { TabTopBar(title = state.dateText, quiet = true) }
    ) { padding ->
        PageColumn(padding) {
            Text(
                text = stringResource(state.greeting.textRes()),
                style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.padding(top = Spacing.l).semantics { heading() }
            )
            Text(
                text = state.personaGreeting ?: stringResource(R.string.today_prompt),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TodayComposer(
                state = state,
                draft = draft,
                focusRequester = focusRequester,
                onSend = onSend,
                onPickImages = onPickImages,
                onRemoveImage = onRemoveImage,
                modifier = Modifier.padding(top = Spacing.xl)
            )
            Row(
                Modifier.padding(top = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Takes what the others leave, so everything stays on one line.
                ModelChip(state.modelName, onModelClick, Modifier.weight(1f, fill = false))
                if (state.personaName != null) {
                    PersonaChip(state.personaName, onPersonaClick, Modifier.widthIn(max = 160.dp))
                }
                IncognitoChip(state.incognito, onIncognito)
            }
            if (state.incognito) IncognitoNote(Modifier.padding(top = Spacing.xs))
            if (state.needsProvider) {
                EmptyState(
                    icon = R.drawable.ic_key,
                    title = stringResource(R.string.today_empty_title),
                    body = stringResource(R.string.today_empty_body),
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.l),
                    action = { Button(onClick = onAddProvider) { Text(stringResource(R.string.providers_add)) } }
                )
            }
            if (state.recent.isNotEmpty()) {
                SectionHeader(stringResource(R.string.today_recent), Modifier.padding(top = Spacing.m))
                state.recent.forEach { row -> ThreadRow(row, { onOpenChat(row.id) }, inset = 0.dp) }
            }
            if (state.rememberedToday > 0) {
                TextButton(onClick = onOpenMemory, contentPadding = PaddingValues(0.dp)) {
                    MemoryIcon()
                    Text(
                        pluralStringResource(R.plurals.today_remembered, state.rememberedToday, state.rememberedToday),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = Spacing.s)
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayComposer(
    state: TodayUiState,
    draft: TextFieldState,
    focusRequester: FocusRequester?,
    onSend: (String) -> Unit,
    onPickImages: () -> Unit,
    onRemoveImage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = LocalFocusManager.current
    val pictures = state.draftImages
    // Tapping the image button with a model that cannot see images explains why nothing opens.
    var explainVision by remember(state.modelName) { mutableStateOf(false) }
    Composer(
        state = draft,
        onSend = {
            onSend(draft.text.toString())
            draft.clearText()
            focus.clearFocus() // closes the keyboard, so the reply has the whole screen
        },
        canSend = state.modelName != null && pictures.loading == 0 && (state.vision || pictures.images.isEmpty()),
        hasAttachments = pictures.images.isNotEmpty(),
        onAttach = { if (state.vision || state.modelName == null) onPickImages() else explainVision = true },
        header = {
            val noVision = stringResource(R.string.image_no_vision, state.modelName.orEmpty())
            val blocked = !state.vision && (pictures.images.isNotEmpty() || explainVision)
            AttachmentStrip(pictures, onRemoveImage, warning = noVision.takeIf { blocked })
        },
        enterToSend = state.enterToSend,
        focusRequester = focusRequester,
        modifier = modifier.fillMaxWidth()
    )
}

/** Says in words what the tinted chip means. */
@Composable
private fun IncognitoNote(modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(stringResource(R.string.incognito_on), style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(R.string.incognito_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun Greeting.textRes(): Int = when (this) {
    Greeting.Morning -> R.string.greeting_morning
    Greeting.Afternoon -> R.string.greeting_afternoon
    Greeting.Evening -> R.string.greeting_evening
    Greeting.Night -> R.string.greeting_night
}
