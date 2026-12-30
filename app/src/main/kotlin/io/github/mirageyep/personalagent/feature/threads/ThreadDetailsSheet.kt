package io.github.mirageyep.personalagent.feature.threads

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.DetailRow
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.dateTime
import io.github.mirageyep.personalagent.domain.threads.ThreadDetails

/** What a long press on a chat shows. */
data class ThreadDetailsUi(
    val id: String,
    val title: String,
    val created: String,
    /** Null while nothing was written. */
    val lastMessage: String? = null,
    /** Who answers next. */
    val model: String? = null,
    /** The thinking level, exactly as it is sent; null when none is. */
    val effort: String? = null,
    val persona: String? = null,
    val incognito: Boolean = false,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    /** The chat for all days has a place of its own, so it is neither pinned nor archived. */
    val journal: Boolean = false
)

internal fun ThreadDetails.toUi(context: Context, journal: Boolean) = ThreadDetailsUi(
    id = chat.id,
    title = chat.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.thread_untitled),
    created = dateTime(context, chat.createdAt),
    lastMessage = chat.lastMessageAt?.let { dateTime(context, it) },
    model = model,
    effort = effort?.value,
    persona = persona,
    incognito = chat.incognito,
    pinned = chat.pinned,
    archived = chat.archived,
    journal = journal
)

/** A chat's details and everything that can be done with the chat as a whole. Each action closes the sheet. */
@Composable
internal fun ThreadDetailsContent(
    details: ThreadDetailsUi,
    actions: ThreadsActions,
    onRename: () -> Unit,
    close: () -> Unit,
    modifier: Modifier = Modifier
) {
    @Composable
    fun item(label: Int, @DrawableRes icon: Int, destructive: Boolean = false, onClick: () -> Unit) = ActionRow(
        stringResource(label),
        icon,
        destructive
    ) {
        close()
        onClick()
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.l)) {
        SheetTitle(details.title)
        DetailRow(stringResource(R.string.thread_created), details.created)
        DetailRow(stringResource(R.string.thread_last_message), details.lastMessage)
        DetailRow(stringResource(R.string.details_model), details.model)
        DetailRow(stringResource(R.string.switcher_effort), details.effort)
        DetailRow(stringResource(R.string.plus_persona), details.persona)
        if (details.incognito) {
            DetailRow(stringResource(R.string.incognito), stringResource(R.string.plus_incognito_summary))
        }
        HorizontalDivider(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s))
        item(R.string.thread_rename, R.drawable.ic_edit, onClick = onRename)
        if (!details.journal) {
            if (details.pinned) {
                item(R.string.thread_unpin, R.drawable.ic_keep_off) { actions.onPin(details.id, false) }
            } else {
                item(R.string.thread_pin, R.drawable.ic_keep) { actions.onPin(details.id, true) }
            }
            if (details.archived) {
                item(R.string.thread_unarchive, R.drawable.ic_unarchive) { actions.onArchive(details.id, false) }
            } else {
                item(R.string.thread_archive, R.drawable.ic_archive) { actions.onArchive(details.id, true) }
            }
        }
        item(R.string.thread_export, R.drawable.ic_download) { actions.onExport(details.id, details.title) }
        item(R.string.action_delete, R.drawable.ic_delete, destructive = true) { actions.onDelete(details.id) }
    }
}

@Composable
private fun ActionRow(label: String, @DrawableRes icon: Int, destructive: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l)
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = if (destructive) colors.error else colors.onSurfaceVariant
        )
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (destructive) colors.error else colors.onSurface
        )
    }
}
