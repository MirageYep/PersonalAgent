package io.github.mirageyep.personalagent.feature.composer

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Picture
import io.github.mirageyep.personalagent.core.designsystem.component.PillInset
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.onPaperContainer
import io.github.mirageyep.personalagent.core.ui.dateTime
import io.github.mirageyep.personalagent.core.ui.sidewaysScroll
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto

/**
 * What rises out of the composer when the plus is tapped, in two rows that scroll sideways: the newest pictures on the
 * phone, where a tap attaches one, and below them everything else a message or a chat can get.
 */
@Composable
fun PlusPanel(state: ComposerUiState, actions: ComposerActions, onDone: () -> Unit, modifier: Modifier = Modifier) {
    fun then(action: () -> Unit): () -> Unit = {
        onDone()
        action()
    }
    Column(
        modifier.fillMaxWidth().padding(top = Spacing.xs, bottom = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.l)
    ) {
        Photos(state, actions)
        // Large names are wider than their icons and would touch the edge.
        Row(Modifier.sidewaysScroll().padding(horizontal = if (largeText()) Spacing.s else 0.dp)) {
            // It closes the panel itself, unless there is a reason why no picture can be added.
            Tile(stringResource(R.string.plus_image), R.drawable.ic_image, actions.onPickImages)
            Tile(stringResource(R.string.plus_file), R.drawable.ic_attach_file, then(actions.onPickFiles))
            // The two switches leave the panel open: what they did shows right above it.
            Tile(
                stringResource(R.string.plus_terminal),
                R.drawable.ic_terminal,
                { actions.onTerminal(!state.terminal) },
                on = state.terminal
            )
            Tile(
                stringResource(R.string.plus_persona),
                R.drawable.ic_person,
                then(actions.onPersona),
                description = state.personaName?.let { stringResource(R.string.plus_persona_current, it) }
            )
            Tile(
                stringResource(R.string.incognito),
                R.drawable.ic_visibility_off,
                { actions.onIncognito(!state.incognito) },
                on = state.incognito
            )
            Tile(stringResource(R.string.nav_notes), R.drawable.ic_sticky_note_2, then(actions.onOpenNotes))
            Tile(stringResource(R.string.nav_memory), R.drawable.ic_neurology, then(actions.onOpenMemory))
        }
    }
}

@Composable
private fun Photos(state: ComposerUiState, actions: ComposerActions) {
    val recent = state.photos
    val photos = recent.photos
    when {
        recent.access == PhotoAccess.NONE -> AllowPhotos(actions.onAllowPhotos)

        photos == null ->
            Row(Modifier.sidewaysScroll().padding(horizontal = PillInset), Arrangement.spacedBy(Spacing.s)) {
                repeat(PLACEHOLDERS) {
                    Box(
                        Modifier
                            .size(PhotoSize)
                            .background(MaterialTheme.colorScheme.onPaperContainer, PhotoShape)
                    )
                }
            }

        photos.isEmpty() && recent.access == PhotoAccess.ALL ->
            Box(Modifier.fillMaxWidth().height(PhotoSize), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.photos_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

        else -> {
            // With a newer picture, such as one just taken, the row begins anew. A list keeps its first item where it is, so
            // what comes before it would be out of sight.
            val list = key(photos.firstOrNull()?.uri) { rememberLazyListState() }
            LazyRow(
                state = list,
                contentPadding = PaddingValues(horizontal = PillInset),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                // What fits leaves a swipe to Home's neighbors.
                userScrollEnabled = list.canScrollForward || list.canScrollBackward
            ) {
                items(photos, key = { it.uri }) { photo ->
                    val chosen = photo.uri in state.images.sources
                    Photo(
                        photo,
                        chosen,
                        enabled = chosen || !state.images.isFull,
                        onClick = { actions.onPhoto(photo.uri) }
                    )
                }
                if (recent.access == PhotoAccess.SOME) {
                    item(key = "more") { MorePhotos(actions.onAllowPhotos) }
                }
            }
        }
    }
}

@Composable
private fun Photo(photo: RecentPhoto, chosen: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.photo_from, dateTime(LocalContext.current, photo.savedAt))
    // A chosen picture steps back a little and shows a ring and a check mark.
    val inset by animateDpAsState(if (chosen) 5.dp else 0.dp, label = "inset")
    Box(
        Modifier
            .size(PhotoSize)
            .clip(PhotoShape)
            .toggleable(chosen, enabled = enabled, role = Role.Checkbox) { onClick() }
            .semantics { contentDescription = description }
    ) {
        Picture(
            photo.uri,
            description = null,
            alpha = if (enabled) 1f else 0.4f,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(inset)
                    .clip(RoundedCornerShape(PhotoRadius - inset))
                    .background(colors.onPaperContainer)
        )
        // White pictures, such as screenshots, would have no edge.
        if (!chosen) Box(Modifier.fillMaxSize().border(1.dp, colors.onSurface.copy(alpha = 0.08f), PhotoShape))
        if (chosen) {
            Box(Modifier.fillMaxSize().border(2.dp, colors.primary, PhotoShape))
            Box(
                Modifier.align(Alignment.TopEnd).padding(9.dp).size(22.dp).background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** Android lets Cupcake see only some pictures: the way to choose others. */
@Composable
private fun MorePhotos(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // One long line has room where two high ones do not.
    val large = largeText()
    Column(
        Modifier
            .height(PhotoSize)
            .then(if (large) Modifier.widthIn(min = PhotoSize) else Modifier.width(PhotoSize))
            .clip(PhotoShape)
            .background(colors.onPaperContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterVertically)
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = colors.onSurfaceVariant)
        Text(
            stringResource(R.string.photos_more),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = if (large) 1 else 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun largeText() = LocalDensity.current.fontScale > 1.5f

/** In place of the pictures, until Android lets Cupcake see them. */
@Composable
private fun AllowPhotos(onAllow: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PillInset)
            .clip(PhotoShape)
            .background(colors.onPaperContainer)
            .heightIn(min = PhotoSize)
            .padding(horizontal = Spacing.l, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.photos_allow_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            // With a large font the button goes below it.
            modifier = Modifier.weight(1f).widthIn(min = with(LocalDensity.current) { 140.sp.toDp() })
        )
        Button(onClick = onAllow) { Text(stringResource(R.string.photos_allow)) }
    }
}

/** An icon with its name below. With [on] it is a switch, and filled while it is on. */
@Composable
private fun Tile(
    label: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    on: Boolean? = null,
    description: String? = null
) {
    val colors = MaterialTheme.colorScheme
    val field by animateColorAsState(if (on == true) colors.primary else colors.onPaperContainer, label = "field")
    val sign by animateColorAsState(if (on == true) colors.onPrimary else colors.onSurface, label = "sign")
    val tap =
        if (on == null) {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        } else {
            Modifier.toggleable(on, role = Role.Switch) { onClick() }
        }
    Column(
        Modifier
            .clip(TileShape)
            .then(tap)
            .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })
            .widthIn(min = 72.dp)
            .padding(horizontal = 6.dp, vertical = Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(52.dp).background(field, TileShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = sign)
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (on == true) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1
        )
    }
}

private val PhotoSize = 84.dp
private val PhotoRadius = 18.dp
private val PhotoShape = RoundedCornerShape(PhotoRadius)
private val TileShape = RoundedCornerShape(18.dp)

private const val PLACEHOLDERS = 5
