package io.github.mirageyep.personalagent.feature.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.SecureTextField
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.backup.Passphrase

/**
 * Asks for the passphrase of a new file, twice, or of one that is being opened. What is typed is only remembered here
 * and never saved, so after a rotation the fields are empty.
 */
@Composable
fun PassphraseContent(
    ask: PassphraseAsk,
    busy: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    initialText: String = "",
    initialRepeat: String = ""
) {
    val new = ask == PassphraseAsk.NEW
    var text by remember { mutableStateOf(initialText) }
    var repeat by remember { mutableStateOf(initialRepeat) }
    var visible by remember { mutableStateOf(false) }
    // Enter was pressed although something is missing, so say what.
    var tried by remember { mutableStateOf(false) }
    // The mark of a wrong passphrase goes when it is changed.
    var changed by remember { mutableStateOf(false) }

    fun isLongEnough() = Passphrase.of(text).length >= if (new) Passphrase.MIN_CHARS else 1

    fun isSame() = !new || Passphrase.of(text).reveal() == Passphrase.of(repeat).reveal()

    // Reads the fields when it runs: Compose may keep the first of these functions, because they compare as equal.
    fun submit() {
        tried = true
        if (!isLongEnough() || !isSame()) return
        changed = false
        onSubmit(text)
    }

    val longEnough = isLongEnough()
    val same = isSame()
    val wrong = ask == PassphraseAsk.OPEN_WRONG && !changed && !busy
    val differs = !same && ((tried && longEnough) || !text.startsWith(repeat))

    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        Text(
            stringResource(if (new) R.string.passphrase_new_title else R.string.passphrase_open_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            stringResource(if (new) R.string.passphrase_new_about else R.string.passphrase_open_about),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SecureTextField(
            value = text,
            onValueChange = {
                text = it
                changed = true
            },
            revealed = visible,
            label = { Text(stringResource(R.string.passphrase_field)) },
            supportingText =
                when {
                    new -> ({ Text(stringResource(R.string.passphrase_hint)) })
                    wrong -> ({ Text(stringResource(R.string.passphrase_wrong)) })
                    else -> null
                },
            isError = wrong || (new && tried && !longEnough),
            trailingIcon = {
                // For both fields.
                IconToggleButton(checked = visible, onCheckedChange = { visible = it }) {
                    Icon(
                        painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        contentDescription =
                            stringResource(if (visible) R.string.passphrase_hide else R.string.passphrase_show)
                    )
                }
            },
            imeAction = if (new) ImeAction.Next else ImeAction.Done,
            onDone = if (new) null else ({ submit() }),
            modifier = Modifier.fillMaxWidth()
        )
        if (new) {
            SecureTextField(
                value = repeat,
                onValueChange = { repeat = it },
                revealed = visible,
                label = { Text(stringResource(R.string.passphrase_repeat)) },
                supportingText = if (differs) ({ Text(stringResource(R.string.passphrase_differs)) }) else null,
                isError = differs,
                imeAction = ImeAction.Done,
                onDone = { submit() },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (busy) {
            val label = stringResource(R.string.data_working)
            LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
        }
        Column {
            Button(onClick = { submit() }, enabled = !busy && longEnough && same, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (new) R.string.passphrase_save else R.string.passphrase_open))
            }
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}
