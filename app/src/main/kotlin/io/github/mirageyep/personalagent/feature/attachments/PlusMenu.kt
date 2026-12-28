package io.github.mirageyep.personalagent.feature.attachments

import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleAction
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleChoice
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleHeader
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleMenu
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleSwitch
import io.github.mirageyep.personalagent.core.designsystem.component.ComposerPlusButton
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.modes.modeSummary

/**
 * The plus next to Send and its bubble: add a picture or a file, and turn terminal mode on for the chat. The persona
 * and incognito are offered when [personaName] or [incognito] is set, and the user's modes below.
 */
@Composable
fun PlusMenu(
    onImage: () -> Unit,
    onFile: () -> Unit,
    terminal: Boolean,
    onTerminal: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Whether Termux is ready, in words. */
    terminalStatus: String? = null,
    personaName: String? = null,
    onPersona: () -> Unit = {},
    incognito: Boolean? = null,
    onIncognito: (Boolean) -> Unit = {},
    modes: List<ModeUi> = emptyList(),
    onMode: (String) -> Unit = {},
    onManageModes: () -> Unit = {},
    /** Offers to speak instead of typing; null once the microphone is in the composer. */
    onSpeak: (() -> Unit)? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }

    fun then(action: () -> Unit): () -> Unit = {
        open = false
        action()
    }

    // A switch closes the bubble too: the composer then shows what is on.
    fun toggle(action: (Boolean) -> Unit): (Boolean) -> Unit = {
        open = false
        action(it)
    }
    ComposerPlusButton(onClick = { open = true }, modifier = modifier) {
        BubbleMenu(open, { open = false }) {
            BubbleAction(stringResource(R.string.plus_image), then(onImage), R.drawable.ic_image)
            BubbleAction(
                stringResource(R.string.plus_file),
                then(onFile),
                R.drawable.ic_attach_file,
                supporting = stringResource(R.string.plus_file_summary)
            )
            if (onSpeak != null) {
                BubbleAction(
                    stringResource(R.string.voice_speak),
                    then(onSpeak),
                    R.drawable.ic_mic,
                    supporting = stringResource(R.string.voice_speak_about)
                )
            }
            BubbleSwitch(
                stringResource(R.string.plus_terminal),
                terminal,
                toggle(onTerminal),
                R.drawable.ic_terminal,
                supporting = terminalStatus ?: stringResource(R.string.plus_terminal_summary)
            )
            if (personaName != null || incognito != null) HorizontalDivider()
            if (personaName != null) {
                BubbleAction(
                    stringResource(R.string.plus_persona),
                    then(onPersona),
                    R.drawable.ic_person,
                    supporting = personaName
                )
            }
            if (incognito != null) {
                BubbleSwitch(
                    stringResource(R.string.incognito),
                    incognito,
                    toggle(onIncognito),
                    R.drawable.ic_visibility_off,
                    supporting = stringResource(R.string.plus_incognito_summary)
                )
            }
            if (modes.isNotEmpty()) {
                HorizontalDivider()
                BubbleHeader(stringResource(R.string.modes_title))
                modes.forEach { mode ->
                    BubbleChoice(mode.name, mode.current, then { onMode(mode.id) }, supporting = modeSummary(mode))
                }
                BubbleAction(stringResource(R.string.modes_manage), then(onManageModes), R.drawable.ic_tune)
            }
        }
    }
}
