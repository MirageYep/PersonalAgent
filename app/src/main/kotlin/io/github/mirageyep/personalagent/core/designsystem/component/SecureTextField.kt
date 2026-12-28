package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/**
 * Masked text field driven by a plain [value]/[onValueChange] pair (form state lives in a ViewModel).
 * [revealed] shows the text; otherwise only the last typed character flashes briefly. [onDone] takes the place of what
 * the keyboard's [imeAction] would do.
 */
@Composable
fun SecureTextField(
    value: String,
    onValueChange: (String) -> Unit,
    revealed: Boolean,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Default,
    onDone: (() -> Unit)? = null
) {
    OutlinedSecureTextField(
        state = rememberLinkedTextFieldState(value, onValueChange, saved = false),
        modifier = modifier,
        label = label?.let { l -> { l() } },
        placeholder = placeholder,
        supportingText = supportingText,
        trailingIcon = trailingIcon,
        isError = isError,
        keyboardOptions =
            KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = imeAction),
        onKeyboardAction = onDone?.let { done -> KeyboardActionHandler { done() } },
        textObfuscationMode = if (revealed) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped
    )
}
