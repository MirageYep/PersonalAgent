package io.github.mirageyep.personalagent.feature.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.ComposerPanelState
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.ModelPill
import io.github.mirageyep.personalagent.core.designsystem.component.PillInset
import io.github.mirageyep.personalagent.core.designsystem.component.StateChip
import io.github.mirageyep.personalagent.core.designsystem.component.rememberComposerPanelState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.LocalPageCovered
import io.github.mirageyep.personalagent.core.ui.sidewaysScroll
import io.github.mirageyep.personalagent.feature.attachments.AttachmentStrip
import io.github.mirageyep.personalagent.feature.attachments.DraftFiles
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetActions
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetContent
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetState

/** What the composer shows for a chat, or on Home for the one that begins there. */
data class ComposerUiState(
    /** Null while there is no model that could answer. */
    val modelName: String? = null,
    val target: ModelSheetState = ModelSheetState(),
    val vision: Boolean = false,
    val enterToSend: Boolean = false,
    val generating: Boolean = false,
    val images: DraftImages = DraftImages(),
    val files: DraftFiles = DraftFiles(),
    val photos: RecentPhotosUi = RecentPhotosUi(),
    val terminal: Boolean = false,
    val incognito: Boolean = false,
    /** Null while loading. */
    val personaName: String? = null
)

/** Everything the composer can ask for. */
class ComposerActions(
    val onSend: (String) -> Unit = {},
    val onStop: () -> Unit = {},
    val target: ModelSheetActions = ModelSheetActions(),
    val onPickImages: () -> Unit = {},
    val onRemoveImage: (String) -> Unit = {},
    val onPickFiles: () -> Unit = {},
    val onRemoveFile: (Int) -> Unit = {},
    /** The panel opens: its pictures should be the newest. */
    val onShowPhotos: () -> Unit = {},
    val onAllowPhotos: () -> Unit = {},
    /** Attaches a picture from the panel, or takes it out again. */
    val onPhoto: (String) -> Unit = {},
    val onTerminal: (Boolean) -> Unit = {},
    /** What terminal mode may do in this chat; null while there is no chat. */
    val onTerminalDetails: (() -> Unit)? = null,
    val onPersona: () -> Unit = {},
    val onIncognito: (Boolean) -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onOpenMemory: () -> Unit = {}
)

/** Changing a sent message in the place of a new one. */
class Editing(val onCancel: () -> Unit)

/** The [Composer] of Home and of every chat, with the model's sheet and the panel under the plus. */
@Composable
fun MessageComposer(
    draft: TextFieldState,
    state: ComposerUiState,
    actions: ComposerActions,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    panel: ComposerPanelState = rememberComposerPanelState(),
    modelSheet: Boolean = false,
    onModelSheet: (Boolean) -> Unit = {},
    editing: Editing? = null
) {
    val pictures = state.images
    val files = state.files
    // Choosing pictures for a model that cannot see them says so above the panel, and nothing else happens.
    var explainVision by remember(state.modelName) { mutableStateOf(false) }

    fun withVision(action: () -> Unit) {
        if (state.vision || state.modelName == null) action() else explainVision = true
    }
    val covered = LocalPageCovered.current
    LaunchedEffect(covered, editing != null) { if (covered || editing != null) panel.close() }
    val showPhotos by rememberUpdatedState(actions.onShowPhotos)
    // Also when somebody comes back to the open panel, from the camera or from Android's settings.
    LifecycleResumeEffect(panel.isOpen) {
        if (panel.isOpen) showPhotos() else explainVision = false
        onPauseOrDispose {}
    }

    Composer(
        state = draft,
        onSend = { actions.onSend(draft.text.toString()) },
        canSend =
            state.modelName != null && pictures.loading == 0 && files.loading == 0 &&
                (state.vision || pictures.images.isEmpty()),
        placeholder = placeholder,
        generating = state.generating,
        onStop = actions.onStop,
        enterToSend = state.enterToSend,
        hasAttachments = editing == null && (pictures.images.isNotEmpty() || files.files.isNotEmpty()),
        busy = modelSheet || editing != null || !pictures.isEmpty || !files.isEmpty,
        focusRequester = focusRequester,
        marks =
            if (state.terminal || state.incognito) {
                { Marks(state.terminal, state.incognito) }
            } else {
                null
            },
        header = {
            Column(Modifier.fillMaxWidth()) {
                if (editing != null) {
                    EditingHeader(editing.onCancel)
                } else {
                    States(state, actions)
                    AttachmentStrip(
                        pictures,
                        actions.onRemoveImage,
                        warning =
                            stringResource(R.string.image_no_vision, state.modelName.orEmpty())
                                .takeIf { !state.vision && (pictures.images.isNotEmpty() || explainVision) },
                        files = files,
                        onRemoveFile = actions.onRemoveFile
                    )
                }
            }
        },
        choice = {
            val efforts = state.target.efforts
            ModelPill(
                model = state.modelName,
                level =
                    if (efforts.isEmpty()) {
                        null
                    } else {
                        (state.target.effort ?: state.target.defaultEffort)?.value
                            ?: stringResource(R.string.effort_default)
                    },
                onClick = { onModelSheet(true) }
            )
        },
        panelState = panel,
        panel =
            if (editing != null) {
                null
            } else {
                {
                    PlusPanel(
                        state,
                        ComposerActions(
                            onPickImages = {
                                withVision {
                                    panel.close()
                                    actions.onPickImages()
                                }
                            },
                            onPickFiles = actions.onPickFiles,
                            onAllowPhotos = actions.onAllowPhotos,
                            onPhoto = { uri -> withVision { actions.onPhoto(uri) } },
                            onTerminal = actions.onTerminal,
                            onPersona = actions.onPersona,
                            onIncognito = actions.onIncognito,
                            onOpenNotes = actions.onOpenNotes,
                            onOpenMemory = actions.onOpenMemory
                        ),
                        onDone = panel::close
                    )
                }
            },
        modifier = modifier
    )
    if (modelSheet) {
        CupcakeSheet(onDismiss = { onModelSheet(false) }) {
            val target = actions.target
            ModelSheetContent(
                state.target,
                ModelSheetActions(
                    onModel = target.onModel,
                    onEffort = target.onEffort,
                    onMode = target.onMode,
                    onManageModels = {
                        onModelSheet(false)
                        target.onManageModels()
                    },
                    onManageModes = {
                        onModelSheet(false)
                        target.onManageModes()
                    }
                )
            )
        }
    }
}

/** What is on for the chat, as small signs while the composer rests. */
@Composable
private fun Marks(terminal: Boolean, incognito: Boolean) {
    val size = Modifier.size(20.dp)
    if (terminal) {
        Icon(
            painterResource(R.drawable.ic_terminal),
            contentDescription = stringResource(R.string.terminal_on),
            tint = MaterialTheme.colorScheme.primary,
            modifier = size
        )
    }
    if (incognito) {
        Icon(
            painterResource(R.drawable.ic_visibility_off),
            contentDescription = stringResource(R.string.incognito_on),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = size
        )
    }
}

/** The same in words, each with a way to turn it off again. */
@Composable
private fun States(state: ComposerUiState, actions: ComposerActions) {
    if (!state.terminal && !state.incognito) return
    Row(
        Modifier.sidewaysScroll().padding(start = PillInset, end = PillInset, top = PillInset),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        if (state.terminal) {
            StateChip(
                stringResource(R.string.plus_terminal),
                R.drawable.ic_terminal,
                stringResource(R.string.terminal_on_turn_off),
                onOff = { actions.onTerminal(false) },
                onOpen = actions.onTerminalDetails
            )
        }
        if (state.incognito) {
            StateChip(
                stringResource(R.string.incognito),
                R.drawable.ic_visibility_off,
                stringResource(R.string.incognito_turn_off),
                onOff = { actions.onIncognito(false) }
            )
        }
    }
}

@Composable
private fun EditingHeader(onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xs, top = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.message_editing),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onCancel) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.message_editing_cancel),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
