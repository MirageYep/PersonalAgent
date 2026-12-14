package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** One option of a [ChoiceRow]. Neighbors with the same [group] are listed under its name. */
data class Choice<out T>(val value: T, val label: String, val supporting: String? = null, val group: String? = null)

/**
 * A row that shows the current choice and opens a sheet with all of them. [about] explains the setting there, where
 * there is room for it. Long lists can be searched.
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    choices: List<Choice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    about: String? = null,
    @DrawableRes leadingIcon: Int? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = choices.firstOrNull { it.value == selected } ?: choices.first()
    RowFrame(
        title = title,
        modifier = modifier.clickable(role = Role.DropdownList) { open = true },
        supporting = listOfNotNull(current.label, current.group).joinToString(" · "),
        leadingIcon = leadingIcon,
        trailing = {
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    )
    if (open) {
        CupcakeSheet(onDismiss = { open = false }) { close ->
            ChoiceSheetContent(
                title = title,
                choices = choices,
                selected = current.value,
                onSelect = {
                    onSelect(it)
                    close()
                },
                about = about
            )
        }
    }
}

/** Body of the sheet of a [ChoiceRow]. */
@Composable
fun <T> ChoiceSheetContent(
    title: String,
    choices: List<Choice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    about: String? = null
) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val shown =
        choices.filter { c ->
            q.isEmpty() || listOf(c.label, c.group).any { it?.contains(q, ignoreCase = true) == true }
        }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
        item { SheetTitle(title, supporting = about) }
        if (choices.size > SEARCH_FROM) {
            item {
                SearchField(
                    query,
                    { query = it },
                    stringResource(R.string.choice_search),
                    Modifier.padding(horizontal = Spacing.l).padding(bottom = Spacing.s)
                )
            }
        }
        shown.forEachIndexed { i, choice ->
            if (choice.group != null && choice.group != shown.getOrNull(i - 1)?.group) {
                item { SectionHeader(choice.group, Modifier.padding(horizontal = Spacing.l)) }
            }
            item {
                OptionRow(choice.label, choice.value == selected, {
                    onSelect(choice.value)
                }, supporting = choice.supporting)
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.threads_search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
                )
            }
        }
    }
}

/** Two or three short options next to each other, for a choice that should be visible without opening anything. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (option, label) ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size)
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Shorter lists are read faster than searched. */
private const val SEARCH_FROM = 10
