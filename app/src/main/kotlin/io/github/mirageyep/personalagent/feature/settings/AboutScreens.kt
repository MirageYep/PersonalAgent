package io.github.mirageyep.personalagent.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val PrivacySections =
    listOf(
        R.string.privacy_local_title to R.string.privacy_local_body,
        R.string.privacy_sent_title to R.string.privacy_sent_body,
        R.string.privacy_cache_title to R.string.privacy_cache_body,
        R.string.privacy_openai_title to R.string.privacy_openai_body,
        R.string.privacy_gemini_title to R.string.privacy_gemini_body,
        R.string.privacy_keys_title to R.string.privacy_keys_body,
        R.string.privacy_memory_title to R.string.privacy_memory_body,
        R.string.privacy_images_title to R.string.privacy_images_body,
        R.string.privacy_camera_title to R.string.privacy_camera_body,
        R.string.privacy_reading_title to R.string.privacy_reading_body,
        R.string.privacy_tools_title to R.string.privacy_tools_body,
        R.string.privacy_web_title to R.string.privacy_web_body,
        R.string.privacy_prices_title to R.string.privacy_prices_body,
        R.string.privacy_reminders_title to R.string.privacy_reminders_body,
        R.string.privacy_tasks_title to R.string.privacy_tasks_body,
        R.string.today_settings_title to R.string.privacy_today_body,
        R.string.lock_title to R.string.privacy_lock_body,
        R.string.widgets_title to R.string.privacy_widgets_body,
        R.string.privacy_control_title to R.string.privacy_control_body
    )

@Composable
fun PrivacyScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.privacy_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            PrivacySections.forEach { (title, body) ->
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = Spacing.l).semantics { heading() }
                )
                Text(
                    stringResource(body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** One entry of `assets/licenses/third_party.json`, written by `scripts/update-licenses.py`. */
@Serializable
data class ThirdParty(val name: String, val license: String, val file: String, val components: List<String>)

@Composable
fun LicensesRoute(onBack: () -> Unit) {
    val assets = LocalContext.current.applicationContext.assets
    var openFile by rememberSaveable { mutableStateOf<String?>(null) }

    suspend fun read(file: String) =
        withContext(Dispatchers.IO) { assets.open("licenses/$file").bufferedReader().use { it.readText() } }
    val entries by produceState(emptyList<ThirdParty>()) { value = Json.decodeFromString(read("third_party.json")) }
    val text by produceState<String?>(null, openFile) { value = openFile?.let { read(it) } }
    BackHandler(enabled = openFile != null) { openFile = null }
    LicensesScreen(
        entries = entries,
        text = text.takeIf { openFile != null },
        onOpen = { openFile = it.file },
        onBack = { if (openFile != null) openFile = null else onBack() }
    )
}

/** The list, or one license [text]. */
@Composable
fun LicensesScreen(
    entries: List<ThirdParty>,
    text: String?,
    onOpen: (ThirdParty) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.licenses_title), onBack = onBack, inside = text != null) }
    ) { padding ->
        if (text != null) {
            SelectionContainer(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier =
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = Spacing.screenCompact, vertical = Spacing.s)
                )
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                item {
                    Text(
                        stringResource(R.string.licenses_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
                    )
                }
                items(entries) { e ->
                    ListRow(
                        title = e.name,
                        supporting = e.license,
                        trailing = { Chevron() },
                        onClick = { onOpen(e) }
                    )
                }
            }
        }
    }
}
