package io.github.mirageyep.personalagent.feature.providers

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.InlineButton
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.SecureTextField
import io.github.mirageyep.personalagent.core.designsystem.component.cutAt
import io.github.mirageyep.personalagent.core.designsystem.component.hairline
import io.github.mirageyep.personalagent.core.designsystem.component.keepOnly
import io.github.mirageyep.personalagent.core.designsystem.component.lineLimits
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.paper
import io.github.mirageyep.personalagent.core.ui.SecureWindow
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.ProviderHosts
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ReasoningDialect
import io.github.mirageyep.personalagent.domain.provider.DraftError
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.HeaderDraft
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Applies an edit to the draft; the field (if any) is marked as touched so its error shows. */
typealias DraftEdit = (DraftField?, (ProviderDraft) -> ProviderDraft) -> Unit

@Composable
fun ProviderEditorRoute(
    target: EditorTarget,
    onClose: () -> Unit,
    onSaved: (providerId: String, isNew: Boolean) -> Unit
) {
    val viewModel = hiltViewModel<ProviderEditorViewModel, ProviderEditorViewModel.Factory> { it.create(target) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var confirmDiscard by remember { mutableStateOf(false) }

    SecureWindow()
    val lanLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), viewModel::onLanPermissionResult)
    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is EditorEvent.Saved -> onSaved(e.providerId, e.isNew)

                EditorEvent.RequestLanPermission ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                        lanLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                    }
            }
        }
    }
    BackHandler(enabled = state.dirty) { confirmDiscard = true }

    ProviderEditorScreen(
        state = state,
        onEdit = viewModel::edit,
        onFormat = viewModel::setFormat,
        onAddModel = viewModel::addModel,
        onShowCode = viewModel::showCode,
        onSave = viewModel::save,
        onTest = viewModel::test,
        onPasteKey = {
            scope.launch {
                val text = clipboard.getClipEntry()?.clipData?.takeIf {
                    it.itemCount > 0
                }?.getItemAt(0)?.coerceToText(context)?.toString()
                if (!text.isNullOrBlank()) {
                    viewModel.edit(DraftField.API_KEY) {
                        it.copy(apiKeyInput = text.trim(), clearStoredKey = false)
                    }
                }
            }
        },
        onOpenKeyHelp = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }
    )
    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.editor_discard_title),
            text = stringResource(R.string.editor_discard_body),
            confirmLabel = stringResource(R.string.action_discard),
            onConfirm = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false },
            destructive = true
        )
    }
}

@Composable
fun ProviderEditorScreen(
    state: ProviderEditorUiState,
    onEdit: DraftEdit,
    onFormat: (ApiFormat) -> Unit,
    onSave: () -> Unit,
    onTest: () -> Unit,
    onPasteKey: () -> Unit,
    onOpenKeyHelp: (String) -> Unit,
    modifier: Modifier = Modifier,
    onAddModel: () -> Unit = {},
    onShowCode: (Boolean) -> Unit = {},
    initiallyAdvanced: Boolean = false
) {
    val d = state.draft
    val e = state.errors
    val advanced = rememberSaveable(saver = OpenSaver) { MutableTransitionState(initiallyAdvanced) }
    val at = firstMistake(state, advanced)
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = stringResource(if (state.isNew) R.string.editor_title_new else R.string.editor_title_edit),
                actions = {
                    TextButton(onClick = onSave, enabled = !state.saving && !state.loading) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            if (state.presetName != null || state.keyHelpUrl != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    state.presetName?.let {
                        Text(
                            stringResource(R.string.editor_preset, it),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    } ?: Spacer(Modifier.weight(1f))
                    state.keyHelpUrl?.let { url ->
                        InlineButton(onClick = { onOpenKeyHelp(url) }, edge = Alignment.End) {
                            Text(stringResource(R.string.editor_get_key))
                        }
                    }
                }
            }
            Field(
                value = d.name,
                onValue = { v -> onEdit(DraftField.NAME) { it.copy(name = v) } },
                label = stringResource(R.string.editor_name),
                error = e[DraftField.NAME],
                modifier = at(DraftField.NAME)
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                // A dropdown: three long labels do not fit side by side at large font sizes.
                ChoiceField(
                    label = stringResource(R.string.editor_format),
                    options = SupportedFormats,
                    selected = d.apiFormat,
                    optionLabel = { stringResource(it.labelRes()) },
                    onSelect = onFormat
                )
                FormatNote(d, onFormat)
            }
            Field(
                value = d.baseUrl,
                onValue = { v -> onEdit(DraftField.BASE_URL) { it.copy(baseUrl = v) } },
                label = stringResource(R.string.editor_base_url),
                error = e[DraftField.BASE_URL],
                modifier = at(DraftField.BASE_URL),
                hint = stringResource(R.string.editor_base_url_hint),
                keyboardType = KeyboardType.Uri
            )
            ChoiceField(
                label = stringResource(R.string.editor_auth),
                options = AuthScheme.entries,
                selected = d.authScheme,
                optionLabel = { stringResource(it.labelRes()) },
                onSelect = { s -> onEdit(DraftField.API_KEY) { it.copy(authScheme = s) } }
            )
            if (d.authScheme == AuthScheme.CUSTOM_HEADER) {
                Field(
                    value = d.authHeaderName,
                    onValue = { v -> onEdit(DraftField.AUTH_HEADER) { it.copy(authHeaderName = v) } },
                    label = stringResource(R.string.editor_auth_header),
                    error = e[DraftField.AUTH_HEADER],
                    modifier = at(DraftField.AUTH_HEADER)
                )
            }
            if (d.authScheme != AuthScheme.NONE) {
                ApiKeyField(
                    draft = d,
                    error = e[DraftField.API_KEY],
                    onValue = { v -> onEdit(DraftField.API_KEY) { it.copy(apiKeyInput = v, clearStoredKey = false) } },
                    onPaste = onPasteKey,
                    onRemoveStored = {
                        onEdit(DraftField.API_KEY) { it.copy(apiKeyInput = "", clearStoredKey = true) }
                    },
                    modifier = at(DraftField.API_KEY)
                )
            }
            ModelsSection(
                d,
                showProblem = DraftField.MODELS in e,
                onEdit,
                onAddModel,
                onShowCode,
                problemModifier = at(DraftField.MODELS)
            )
            HeadersSection(d.headers, e[DraftField.HEADERS], at(DraftField.HEADERS)) { change ->
                onEdit(DraftField.HEADERS) { it.copy(headers = change(it.headers)) }
            }

            InlineButton(onClick = { advanced.targetState = !advanced.targetState }) {
                Text(stringResource(R.string.editor_advanced))
                Icon(
                    painterResource(
                        if (advanced.targetState) R.drawable.ic_expand_more else R.drawable.ic_chevron_right
                    ),
                    contentDescription = null,
                    modifier = Modifier.padding(start = Spacing.xs).size(20.dp)
                )
            }
            AnimatedVisibility(advanced) {
                AdvancedSection(d, e, at, onEdit)
            }

            OutlinedButton(onClick = onTest, enabled = !state.testing, modifier = Modifier.fillMaxWidth()) {
                if (state.testing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(Spacing.s))
                }
                Text(stringResource(R.string.editor_test))
            }
            state.testResult?.let { TestResultRow(it, state.now) }
            Button(onClick = onSave, enabled = !state.saving, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.isNew) R.string.editor_save_new else R.string.action_save))
            }
        }
    }
}

private val OpenSaver = Saver<MutableTransitionState<Boolean>, Boolean>({ it.targetState }, ::MutableTransitionState)

/**
 * Shows why Save or Test was refused: the first mistake comes into sight, for which [advanced] opens if it has to.
 * Returns the place of a field, for its modifier.
 */
@Composable
private fun firstMistake(
    state: ProviderEditorUiState,
    advanced: MutableTransitionState<Boolean>
): (DraftField) -> Modifier {
    val first = DraftField.entries.firstOrNull { it in state.errors }
    val place = remember { BringIntoViewRequester() }
    // Not once more after the screen was turned.
    val before = remember { state.refused }
    LaunchedEffect(state.refused) {
        if (state.refused == before || first == null) return@LaunchedEffect
        if (first >= DraftField.CHAT_PATH) {
            advanced.targetState = true
            snapshotFlow { advanced.isIdle && advanced.currentState }.first { it }
        }
        place.bringIntoView()
    }
    return { field -> if (field == first) Modifier.bringIntoViewRequester(place) else Modifier }
}

/** Masked key entry: the saved key shows only its last four characters; a typed key can be revealed. */
@Composable
fun ApiKeyField(
    draft: ProviderDraft,
    error: DraftError?,
    onValue: (String) -> Unit,
    onPaste: () -> Unit,
    onRemoveStored: () -> Unit,
    modifier: Modifier = Modifier
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    val showStored = draft.hasStoredKey && !draft.clearStoredKey && draft.apiKeyInput.isEmpty()
    val supporting =
        when {
            error != null -> stringResource(error.messageRes())
            showStored -> stringResource(R.string.editor_key_saved, "••••" + draft.storedKeyLast4.orEmpty())
            draft.hasStoredKey && draft.clearStoredKey -> stringResource(R.string.editor_key_removed)
            else -> stringResource(R.string.editor_key_hint)
        }
    Column(modifier) {
        SecureTextField(
            value = draft.apiKeyInput,
            onValueChange = onValue,
            revealed = visible,
            label = { Text(stringResource(R.string.editor_api_key)) },
            placeholder = if (showStored) ({ Text("••••••••" + draft.storedKeyLast4.orEmpty()) }) else null,
            isError = error != null,
            supportingText = { Text(supporting) },
            trailingIcon = {
                Row {
                    IconButton(onClick = onPaste) {
                        Icon(
                            painterResource(R.drawable.ic_content_paste),
                            contentDescription = stringResource(R.string.editor_key_paste)
                        )
                    }
                    IconToggleButton(checked = visible, onCheckedChange = { visible = it }) {
                        Icon(
                            painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                            contentDescription = stringResource(
                                if (visible) R.string.editor_key_hide else R.string.editor_key_show
                            )
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (showStored) {
            InlineButton(onClick = onRemoveStored, modifier = Modifier.padding(start = Spacing.l)) {
                Text(stringResource(R.string.editor_key_remove))
            }
        }
    }
}

/** [headers] may be a little older than what was typed, so every change is made to the list as it is by then. */
@Composable
private fun HeadersSection(
    headers: List<HeaderDraft>,
    error: DraftError?,
    errorModifier: Modifier,
    onChange: ((List<HeaderDraft>) -> List<HeaderDraft>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionHeader(stringResource(R.string.editor_headers), trailing = {
            InlineButton(onClick = { onChange { it + HeaderDraft() } }, edge = Alignment.End) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.editor_header_add), Modifier.padding(start = Spacing.xs))
            }
        })
        headers.forEachIndexed { i, h ->
            fun update(change: (HeaderDraft) -> HeaderDraft) =
                onChange { list -> list.mapIndexed { j, header -> if (j == i) change(header) else header } }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                OutlinedTextField(
                    state =
                        rememberLinkedTextFieldState(h.name, { v -> update { it.copy(name = v) } }, saved = false),
                    label = { Text(stringResource(R.string.editor_header_name)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.weight(1f)
                )
                if (h.secret) {
                    SecureTextField(
                        value = h.value,
                        onValueChange = { v -> update { it.copy(value = v) } },
                        revealed = false,
                        label = {
                            val saved = h.hasStoredSecret && h.value.isEmpty()
                            Text(
                                stringResource(
                                    if (saved) R.string.editor_header_value_saved else R.string.editor_header_value
                                )
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    OutlinedTextField(
                        // Not in the saved state: it may be a secret that is not marked as one yet.
                        state =
                            rememberLinkedTextFieldState(h.value, { v ->
                                update { it.copy(value = v) }
                            }, saved = false),
                        label = { Text(stringResource(R.string.editor_header_value)) },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.weight(1f)
                    )
                }
                IconToggleButton(checked = h.secret, onCheckedChange = { on -> update { it.copy(secret = on) } }) {
                    Icon(
                        painterResource(R.drawable.ic_key),
                        contentDescription = stringResource(R.string.editor_header_secret),
                        tint = if (h.secret) MaterialTheme.colorScheme.primary else LocalContentColor.current
                    )
                }
                // A second tap that comes too fast must not take the next header as well.
                IconButton(onClick = {
                    onChange { list ->
                        if (list.size == headers.size) list.filterIndexed { j, _ -> j != i } else list
                    }
                }) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.editor_header_remove)
                    )
                }
            }
        }
        if (error != null) {
            Text(
                stringResource(error.messageRes()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = errorModifier
            )
        } else if (headers.isEmpty()) {
            Text(
                stringResource(R.string.editor_headers_none),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * The one-tap switch for OpenAI's and Google's own APIs on the compatible format, or what the vendor's own format is
 * (PLAN §9.4.20, §9.4.21).
 */
@Composable
private fun FormatNote(d: ProviderDraft, onFormat: (ApiFormat) -> Unit) {
    val compatible = d.apiFormat == ApiFormat.OPENAI_CHAT
    val toResponses = compatible && ProviderHosts.isOpenAiHost(d.baseUrl)
    val toGemini = compatible && ProviderHosts.isGeminiHost(d.baseUrl)
    val note =
        when {
            toResponses -> R.string.editor_format_switch_hint
            toGemini -> R.string.editor_format_switch_gemini_hint
            d.apiFormat == ApiFormat.OPENAI_RESPONSES -> R.string.editor_format_responses_about
            d.apiFormat == ApiFormat.GEMINI_INTERACTIONS -> R.string.editor_format_gemini_about
            else -> return
        }
    Column(Modifier.padding(horizontal = Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (toResponses) {
            InlineButton(onClick = { onFormat(ApiFormat.OPENAI_RESPONSES) }) {
                Text(stringResource(R.string.editor_format_switch))
            }
        }
        if (toGemini) {
            InlineButton(onClick = { onFormat(ApiFormat.GEMINI_INTERACTIONS) }) {
                Text(stringResource(R.string.editor_format_switch_gemini))
            }
        }
    }
}

@Composable
private fun WebSearchChoice(d: ProviderDraft, openAi: Boolean, onEdit: DraftEdit) {
    ChoiceField(
        label = stringResource(if (openAi) R.string.editor_web_search_openai else R.string.editor_web_search),
        options = listOf(null, true, false),
        selected = d.webSearch,
        optionLabel = {
            stringResource(
                when (it) {
                    null -> if (openAi) R.string.editor_web_search_auto_openai else R.string.editor_web_search_auto
                    true -> R.string.editor_web_search_on
                    false -> R.string.editor_web_search_off
                }
            )
        },
        onSelect = { v -> onEdit(null) { it.copy(webSearch = v) } }
    )
    Text(
        stringResource(if (openAi) R.string.editor_web_search_about_openai else R.string.editor_web_search_about),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun AdvancedSection(
    d: ProviderDraft,
    e: Map<DraftField, DraftError>,
    at: (DraftField) -> Modifier,
    onEdit: DraftEdit
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        if (d.apiFormat == ApiFormat.OPENAI_CHAT) {
            Field(
                d.chatPath,
                { v -> onEdit(DraftField.CHAT_PATH) { it.copy(chatPath = v) } },
                stringResource(R.string.editor_chat_path),
                e[DraftField.CHAT_PATH],
                at(DraftField.CHAT_PATH)
            )
            Field(
                d.modelsPath,
                { v -> onEdit(DraftField.MODELS_PATH) { it.copy(modelsPath = v) } },
                stringResource(R.string.editor_models_path),
                e[DraftField.MODELS_PATH],
                at(DraftField.MODELS_PATH)
            )
            ChoiceField(
                label = stringResource(R.string.editor_system_role),
                options = listOf("system", "developer"),
                selected = d.systemRole,
                optionLabel = { it },
                onSelect = { v -> onEdit(null) { it.copy(systemRole = v) } }
            )
            ChoiceField(
                label = stringResource(R.string.editor_max_tokens_field),
                options = listOf("max_tokens", "max_completion_tokens"),
                selected = d.maxTokensField,
                optionLabel = { it },
                onSelect = { v -> onEdit(null) { it.copy(maxTokensField = v) } }
            )
            ChoiceField(
                label = stringResource(R.string.editor_reasoning),
                options = ReasoningDialect.entries,
                selected = d.reasoningDialect,
                optionLabel = { stringResource(it.labelRes()) },
                onSelect = { v -> onEdit(null) { it.copy(reasoningDialect = v) } }
            )
            SwitchRow(stringResource(R.string.editor_stream_usage), d.sendStreamUsage) { v ->
                onEdit(null) { it.copy(sendStreamUsage = v) }
            }
            ChoiceField(
                label = stringResource(R.string.editor_replay_reasoning),
                options = listOf(null, true, false),
                selected = d.replayReasoning,
                optionLabel = {
                    stringResource(
                        when (it) {
                            null -> R.string.editor_replay_reasoning_auto
                            true -> R.string.editor_replay_reasoning_on
                            false -> R.string.editor_replay_reasoning_off
                        }
                    )
                },
                onSelect = { v -> onEdit(null) { it.copy(replayReasoning = v) } }
            )
        }
        if (d.apiFormat == ApiFormat.OPENAI_RESPONSES) {
            Field(
                d.modelsPath,
                { v -> onEdit(DraftField.MODELS_PATH) { it.copy(modelsPath = v) } },
                stringResource(R.string.editor_models_path),
                e[DraftField.MODELS_PATH],
                at(DraftField.MODELS_PATH)
            )
            // Other Responses servers may not have OpenAI's search tool, so Automatic is on only for OpenAI.
            WebSearchChoice(d, openAi = true, onEdit = onEdit)
        }
        if (d.apiFormat == ApiFormat.ANTHROPIC_MESSAGES) {
            Field(
                d.anthropicVersion,
                { v -> onEdit(DraftField.ANTHROPIC_VERSION) { it.copy(anthropicVersion = v) } },
                stringResource(R.string.editor_anthropic_version),
                e[DraftField.ANTHROPIC_VERSION],
                at(DraftField.ANTHROPIC_VERSION)
            )
            // Other Anthropic-format endpoints may not have Claude's search tool, so Automatic is on only for Anthropic.
            WebSearchChoice(d, openAi = false, onEdit = onEdit)
            // Other servers' cache billing is unknown, so Automatic is on only for Anthropic (PLAN §9.4.4).
            ChoiceField(
                label = stringResource(R.string.editor_prompt_cache),
                options = listOf(null, true, false),
                selected = d.promptCaching,
                optionLabel = {
                    stringResource(
                        when (it) {
                            null -> R.string.editor_prompt_cache_auto
                            true -> R.string.editor_prompt_cache_on
                            false -> R.string.editor_prompt_cache_off
                        }
                    )
                },
                onSelect = { v -> onEdit(null) { it.copy(promptCaching = v) } }
            )
            Text(
                stringResource(R.string.editor_prompt_cache_about),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Field(
            value = d.extraBodyText,
            onValue = { v -> onEdit(DraftField.EXTRA_BODY) { it.copy(extraBodyText = v) } },
            label = stringResource(R.string.editor_extra_body),
            error = e[DraftField.EXTRA_BODY],
            modifier = at(DraftField.EXTRA_BODY),
            hint = stringResource(R.string.editor_extra_body_hint),
            lines = 3
        )
        Field(
            value = d.timeoutSecText,
            onValue = { v -> onEdit(DraftField.TIMEOUT) { it.copy(timeoutSecText = v) } },
            label = stringResource(R.string.editor_timeout),
            error = e[DraftField.TIMEOUT],
            modifier = at(DraftField.TIMEOUT),
            keyboardType = KeyboardType.Number,
            only = Seconds
        )
        SwitchRow(
            stringResource(R.string.editor_allow_http),
            d.allowInsecureHttp,
            stringResource(R.string.editor_allow_http_hint)
        ) { v ->
            onEdit(DraftField.BASE_URL) { it.copy(allowInsecureHttp = v) }
        }
    }
}

/** Test outcome: status pill plus what went wrong and what to try. */
@Composable
fun TestResultRow(result: ConnectionTestResult, now: Long, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        TestResultPill(result, now)
        val detail =
            when (result.status) {
                ConnectionStatus.OK -> result.modelsFound?.let {
                    pluralStringResource(R.plurals.test_models_found, it, it)
                }

                ConnectionStatus.LAN_PERMISSION_NEEDED -> stringResource(R.string.test_lan_needed_hint)

                ConnectionStatus.AUTH_FAILED -> stringResource(R.string.test_auth_failed_hint)

                ConnectionStatus.INSECURE_URL -> stringResource(R.string.test_insecure_hint)

                ConnectionStatus.NO_MODEL_LIST -> stringResource(R.string.test_no_list_hint)

                else -> result.message.takeIf { it.isNotBlank() }
            }
        detail?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val Seconds = keepOnly(Char::isDigit).then(cutAt(4))

/** Its text is not in the saved state: an address or the extra JSON can contain a key. */
@Composable
private fun Field(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    error: DraftError?,
    modifier: Modifier = Modifier,
    hint: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    lines: Int = 1,
    only: InputTransformation? = null
) {
    OutlinedTextField(
        state = rememberLinkedTextFieldState(value, onValue, saved = false),
        label = { Text(label) },
        isError = error != null,
        supportingText = (error?.let { stringResource(it.messageRes()) } ?: hint)?.let { { Text(it) } },
        inputTransformation = only,
        lineLimits = lineLimits(lines),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
        modifier = modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceField(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = optionLabel(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.paper,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = hairline()
        ) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(optionLabel(o)) }, onClick = {
                    expanded = false
                    onSelect(o)
                })
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(vertical = Spacing.xs)
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            hint?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun AuthScheme.labelRes(): Int = when (this) {
    AuthScheme.NONE -> R.string.auth_none
    AuthScheme.BEARER -> R.string.auth_bearer
    AuthScheme.X_API_KEY -> R.string.auth_x_api_key
    AuthScheme.X_GOOG_API_KEY -> R.string.auth_x_goog_api_key
    AuthScheme.CUSTOM_HEADER -> R.string.auth_custom
}

private fun ReasoningDialect.labelRes(): Int = when (this) {
    ReasoningDialect.NONE -> R.string.reasoning_none
    ReasoningDialect.OPENAI_EFFORT -> R.string.reasoning_openai
    ReasoningDialect.OPENROUTER -> R.string.reasoning_openrouter
}

fun DraftError.messageRes(): Int = when (this) {
    DraftError.REQUIRED -> R.string.error_required
    DraftError.INVALID_URL -> R.string.error_invalid_url
    DraftError.UNSUPPORTED_SCHEME -> R.string.error_unsupported_scheme
    DraftError.CREDENTIALS_IN_URL -> R.string.error_credentials_in_url
    DraftError.INSECURE_HTTP -> R.string.error_insecure_http
    DraftError.INVALID_KEY -> R.string.error_invalid_key
    DraftError.INVALID_HEADER_NAME -> R.string.error_header_name
    DraftError.INVALID_HEADER_VALUE -> R.string.error_header_value
    DraftError.DUPLICATE_HEADER -> R.string.error_header_duplicate
    DraftError.RESERVED_HEADER -> R.string.error_header_reserved
    DraftError.INVALID_PATH -> R.string.error_path
    DraftError.INVALID_VERSION -> R.string.error_version
    DraftError.INVALID_JSON -> R.string.error_json
    DraftError.OUT_OF_RANGE -> R.string.error_timeout
}
