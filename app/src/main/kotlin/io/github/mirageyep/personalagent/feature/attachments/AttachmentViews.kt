package io.github.mirageyep.personalagent.feature.attachments

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import java.io.File

/** Opens the system photo picker, which needs no storage permission. */
@Composable
fun rememberImagePicker(onPicked: (List<String>) -> Unit): () -> Unit {
    val contract = remember { ActivityResultContracts.PickMultipleVisualMedia(AttachmentDraft.MAX_IMAGES) }
    val launcher =
        rememberLauncherForActivityResult(contract) { uris ->
            if (uris.isNotEmpty()) onPicked(uris.map { it.toString() })
        }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

private val THUMBNAIL = 64.dp

/** Thumbnails above the composer. [warning] explains why the message cannot be sent as it is. */
@Composable
fun AttachmentStrip(
    draft: DraftImages,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
    warning: String? = null
) {
    if (draft.isEmpty && !draft.failed && warning == null) return
    Column(modifier.fillMaxWidth()) {
        if (!draft.isEmpty) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(Spacing.s),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                draft.images.forEachIndexed { i, image ->
                    Box(Modifier.size(THUMBNAIL)) {
                        Thumbnail(
                            image,
                            stringResource(R.string.image_number, i + 1),
                            Modifier.fillMaxSize().clip(MaterialTheme.shapes.small)
                        )
                        FilledTonalIconButton(
                            onClick = { onRemove(image.path) },
                            modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xxs).size(24.dp)
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.image_remove, i + 1),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                repeat(draft.loading) {
                    Box(
                        Modifier
                            .size(THUMBNAIL)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
            }
        }
        val message = if (draft.failed) stringResource(R.string.image_failed) else warning
        if (message != null) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier =
                    Modifier
                        .padding(start = Spacing.l, end = Spacing.l, top = Spacing.m)
                        .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

@Composable
fun Thumbnail(image: ImageUi, description: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val tap =
        if (onClick == null) {
            Modifier
        } else {
            Modifier.clickable(
                onClickLabel = stringResource(R.string.image_open),
                role = Role.Image,
                onClick = onClick
            )
        }
    AsyncImage(
        model = File(image.file),
        contentDescription = description,
        contentScale = ContentScale.Crop,
        error = painterResource(R.drawable.ic_broken_image),
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainer).then(tap)
    )
}

/** Full-screen view with pinch to zoom. */
@Composable
fun ImageViewer(image: ImageUi, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        val limitX = size.width * (scale - 1) / 2
                        val limitY = size.height * (scale - 1) / 2
                        offset =
                            Offset(
                                (offset.x + pan.x).coerceIn(-limitX, limitX),
                                (offset.y + pan.y).coerceIn(-limitY, limitY)
                            )
                    }
                }
        ) {
            AsyncImage(
                model = File(image.file),
                contentDescription = stringResource(R.string.image_attached),
                error = painterResource(R.drawable.ic_broken_image),
                modifier =
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
            FilledIconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(Spacing.m)
            ) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
            }
        }
    }
}
