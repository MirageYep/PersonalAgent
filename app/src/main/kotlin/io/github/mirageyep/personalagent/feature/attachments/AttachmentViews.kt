package io.github.mirageyep.personalagent.feature.attachments

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.Picture
import io.github.mirageyep.personalagent.core.designsystem.component.PillInset
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.onPaperContainer
import io.github.mirageyep.personalagent.core.ui.sidewaysScroll
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.media.TextFiles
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

/** Opens the system file picker for text files (code, notes, data), which needs no storage permission. */
@Composable
fun rememberFilePicker(onPicked: (List<String>) -> Unit): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) onPicked(uris.map { it.toString() })
        }
    // Many text files have no text/ type (JSON, YAML, source code), so anything can be picked and is checked after.
    return { launcher.launch(arrayOf("*/*")) }
}

/**
 * Thumbnails and files above the composer. [warning] explains why the message cannot be sent as it is.
 */
@Composable
fun AttachmentStrip(
    draft: DraftImages,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
    warning: String? = null,
    files: DraftFiles = DraftFiles(),
    onRemoveFile: (Int) -> Unit = {}
) {
    if (draft.isEmpty && !draft.failed && warning == null && files.isEmpty && files.problem == null) return
    Column(modifier.fillMaxWidth()) {
        if (!draft.isEmpty || !files.isEmpty) {
            Row(
                Modifier.sidewaysScroll().padding(start = PillInset, end = PillInset, top = PillInset),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                draft.images.forEachIndexed { i, image ->
                    Box(Modifier.size(THUMBNAIL)) {
                        Thumbnail(
                            image,
                            stringResource(R.string.image_number, i + 1),
                            Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium)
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
                files.files.forEachIndexed { i, file -> FileChip(file.name, file.text.length) { onRemoveFile(i) } }
                repeat(draft.loading + files.loading) {
                    Box(
                        Modifier
                            .size(THUMBNAIL)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.onPaperContainer),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
            }
        }
        val message =
            when {
                draft.failed -> stringResource(R.string.image_failed)
                files.problem != null -> files.problem.text()
                else -> warning
            }
        if (message != null) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier =
                    Modifier
                        .padding(start = Spacing.xl, end = Spacing.l, top = Spacing.m)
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
    Picture(
        File(image.file),
        description,
        modifier.background(MaterialTheme.colorScheme.surfaceContainer).then(tap)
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
            Picture(
                File(image.file),
                stringResource(R.string.image_attached),
                contentScale = ContentScale.Fit,
                sign = Color.White,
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

@Composable
private fun FileProblem.text(): String = when (this) {
    is FileProblem.TooLarge -> stringResource(R.string.file_too_large, name, TextFiles.MAX_BYTES / 1024)
    is FileProblem.NotText -> stringResource(R.string.file_not_text, name)
    FileProblem.Unreadable -> stringResource(R.string.file_unreadable)
}

/** A picked file: its name and size, with a button to take it out again. */
@Composable
private fun FileChip(name: String, chars: Int, onRemove: () -> Unit) {
    Row(
        Modifier
            .height(THUMBNAIL)
            .widthIn(max = 220.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.onPaperContainer)
            .padding(start = Spacing.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(R.drawable.ic_description),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Column(Modifier.weight(1f, fill = false).padding(start = Spacing.s)) {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.file_chars, chars, chars),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.file_remove, name),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Files sent with a message, under it. A tap shows what is in one. */
@Composable
fun SentFiles(files: List<TextFile>, onOpen: (TextFile) -> Unit, modifier: Modifier = Modifier) {
    if (files.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs), horizontalAlignment = Alignment.End) {
        files.forEach { file ->
            Row(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(role = Role.Button) { onOpen(file) }
                    .padding(horizontal = Spacing.m, vertical = Spacing.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painterResource(R.drawable.ic_description),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    file.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = Spacing.s).widthIn(max = 240.dp)
                )
            }
        }
    }
}

@Composable
fun FileSheet(file: TextFile, onDismiss: () -> Unit) = CupcakeSheet(onDismiss) { FileContent(file) }

/** A sent file, exactly as the model gets it. */
@Composable
fun FileContent(file: TextFile) {
    // Line by line, because one text of 200 KB would hold up the screen; so would a line that long.
    val lines = remember(file) { file.text.lines().flatMap { it.chunked(MAX_LINE).ifEmpty { listOf("") } } }
    Column {
        SheetTitle(
            file.name,
            supporting = pluralStringResource(R.plurals.file_chars, file.text.length, file.text.length)
        )
        SelectionContainer {
            LazyColumn(contentPadding = PaddingValues(start = Spacing.l, end = Spacing.l, bottom = Spacing.xl)) {
                items(lines) { Text(it, style = CodeTextStyle) }
            }
        }
    }
}

private const val MAX_LINE = 2_000
