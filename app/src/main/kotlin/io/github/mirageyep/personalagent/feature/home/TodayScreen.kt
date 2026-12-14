package io.github.mirageyep.personalagent.feature.home

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ModelChip
import io.github.mirageyep.personalagent.core.designsystem.component.PersonaChip
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.feature.switcher.ModelSwitcherRoute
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
    val personaName: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayRoute(onOpenSettings: () -> Unit, onOpenProviders: () -> Unit, viewModel: TodayViewModel = hiltViewModel()) {
    val locale = LocalConfiguration.current.locales[0]
    val modelName by viewModel.activeModelName.collectAsStateWithLifecycle()
    var switching by rememberSaveable { mutableStateOf(false) }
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
        state = base.copy(modelName = modelName),
        onOpenSettings = onOpenSettings,
        onModelClick = { switching = true },
        onAddProvider = onOpenProviders
    )
    if (switching) {
        ModalBottomSheet(onDismissRequest = { switching = false }) {
            ModelSwitcherRoute(
                onDone = { switching = false },
                onManageProviders = {
                    switching = false
                    onOpenProviders()
                }
            )
        }
    }
}

/** Home: date, greeting, the composer one tap away, and the model/persona chips. */
@Composable
fun TodayScreen(
    state: TodayUiState,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onModelClick: () -> Unit = {},
    onPersonaClick: () -> Unit = {},
    onAddProvider: () -> Unit = {}
) {
    val draft = rememberTextFieldState()
    Surface(modifier = modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(
                modifier =
                    Modifier
                        .widthIn(max = Spacing.contentMaxWidth)
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.screenCompact)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = state.dateText,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.settings_title)
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xxl))
                Text(
                    text = stringResource(state.greeting.textRes()),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = stringResource(R.string.today_prompt),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Spacing.xl))
                Composer(
                    state = draft,
                    onSend = {},
                    canSend = state.modelName != null,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    modifier = Modifier.padding(top = Spacing.xs)
                ) {
                    ModelChip(modelName = state.modelName, onClick = onModelClick)
                    PersonaChip(
                        personaName = state.personaName ?: stringResource(R.string.persona_default),
                        onClick = onPersonaClick
                    )
                }
                if (state.modelName == null) {
                    EmptyState(
                        icon = R.drawable.ic_key,
                        title = stringResource(R.string.today_empty_title),
                        body = stringResource(R.string.today_empty_body),
                        modifier = Modifier.fillMaxWidth().padding(top = Spacing.l),
                        action = { Button(onClick = onAddProvider) { Text(stringResource(R.string.providers_add)) } }
                    )
                }
            }
        }
    }
}

private fun Greeting.textRes(): Int = when (this) {
    Greeting.Morning -> R.string.greeting_morning
    Greeting.Afternoon -> R.string.greeting_afternoon
    Greeting.Evening -> R.string.greeting_evening
    Greeting.Night -> R.string.greeting_night
}
