package io.github.mirageyep.personalagent.feature.providers

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.openAppSettings

/** Whether there is a camera to scan with. */
enum class ScanCamera {
    /** The device has none. */
    NONE,

    /** Android is asking the user. */
    ASKING,

    /** Refused; Android would ask again. */
    DENIED,

    /** Refused for good; only the app's settings can change that. */
    BLOCKED,
    ON,

    /** It cannot be used right now. */
    FAILED
}

/** [light]: whether it is on, or null without one. */
data class ScanUiState(
    val camera: ScanCamera,
    val light: Boolean? = null,
    val hint: ScanHint? = null,
    val reading: Boolean = false
)

/** Reads a QR code with the camera or from a picture; [onFound] gets the import link in it, once. */
@Composable
fun ScanRoute(onClose: () -> Unit, onFound: (String) -> Unit, viewModel: ScanViewModel = hiltViewModel()) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val haptics = LocalHapticFeedback.current
    val found by rememberUpdatedState(onFound)
    LaunchedEffect(viewModel) {
        viewModel.foundFlow.collect {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            found(it)
        }
    }

    val isAllowed = { context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    val wouldAskAgain = { activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var allowed by remember { mutableStateOf(isAllowed()) }
    var asksAgain by remember { mutableStateOf(wouldAskAgain()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var answered by rememberSaveable { mutableStateOf(false) }
    var inSettings by rememberSaveable { mutableStateOf(false) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            allowed = granted
            asksAgain = wouldAskAgain()
            answered = true
        }
    val picture =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) viewModel.onPicture(uri.toString())
        }

    val camera = remember(viewModel) { QrCamera(viewModel::onCode) }
    // The user may come back from the settings, or from the app that had the camera.
    LifecycleResumeEffect(camera) {
        allowed = isAllowed()
        // With "Ask every time" Android asks again, but it does not tell. If it does not ask, the answer comes at once.
        if (inSettings || wouldAskAgain()) asksAgain = true
        inSettings = false
        camera.retry()
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        if (hasCamera && !allowed && !asked) {
            asked = true
            permission.launch(Manifest.permission.CAMERA)
        }
    }
    if (hasCamera && allowed) {
        val owner = LocalLifecycleOwner.current
        val view = LocalView.current
        LaunchedEffect(camera, owner, view) { camera.run(owner, view) }
    }

    ScanScreen(
        state =
            ScanUiState(
                camera =
                    when {
                        !hasCamera -> ScanCamera.NONE
                        allowed -> if (camera.failed) ScanCamera.FAILED else ScanCamera.ON
                        !answered -> ScanCamera.ASKING
                        asksAgain -> ScanCamera.DENIED
                        else -> ScanCamera.BLOCKED
                    },
                light = camera.light,
                hint = progress.hint,
                reading = progress.reading
            ),
        onClose = onClose,
        onAllow = { permission.launch(Manifest.permission.CAMERA) },
        onOpenSettings = {
            inSettings = true
            context.openAppSettings()
        },
        onRetry = camera::retry,
        onLight = camera::switchLight,
        onPicture = { picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    ) { QrCameraPicture(camera, it) }
}

/** The camera's picture, or why there is none, and always the way to scan a picture instead. */
@Composable
fun ScanScreen(
    state: ScanUiState,
    onClose: () -> Unit,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    onLight: () -> Unit,
    onPicture: () -> Unit,
    modifier: Modifier = Modifier,
    camera: @Composable (Modifier) -> Unit
) {
    val viewfinder: @Composable (Modifier) -> Unit = {
        Viewfinder(state.camera, onAllow, onOpenSettings, onRetry, modifier = it, camera = camera)
    }
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.scan_title), onBack = onClose) }
    ) { padding ->
        BoxWithConstraints(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(start = Spacing.screenCompact, end = Spacing.screenCompact, bottom = Spacing.l),
            contentAlignment = Alignment.TopCenter
        ) {
            if (maxWidth > maxHeight) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    viewfinder(Modifier.weight(1f).fillMaxHeight())
                    Controls(state, onLight, onPicture, Modifier.width(280.dp).fillMaxHeight())
                }
            } else {
                Column(Modifier.widthIn(max = Spacing.contentMaxWidth)) {
                    viewfinder(Modifier.weight(1f).fillMaxWidth())
                    Controls(state, onLight, onPicture, Modifier.fillMaxWidth().padding(top = Spacing.l))
                }
            }
        }
    }
}

@Composable
private fun Viewfinder(
    state: ScanCamera,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    camera: @Composable (Modifier) -> Unit
) {
    val label = stringResource(R.string.scan_preview)
    Box(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            // Not on the camera's own view, which TalkBack would read after everything else.
            .then(if (state == ScanCamera.ON) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        // Also under the message of a failed camera, which may come back by itself and then needs its picture's place.
        if (state == ScanCamera.ON || state == ScanCamera.FAILED) {
            camera(Modifier.fillMaxSize())
        }
        when (state) {
            ScanCamera.NONE -> Message(R.string.scan_no_camera)

            ScanCamera.DENIED ->
                Message(R.string.scan_permission_body) {
                    Button(onClick = onAllow) { Text(stringResource(R.string.scan_allow)) }
                }

            ScanCamera.BLOCKED ->
                Message(R.string.scan_permission_body) {
                    Button(onClick = onOpenSettings) { Text(stringResource(R.string.termux_app_settings)) }
                }

            ScanCamera.FAILED ->
                Message(R.string.scan_failed) {
                    Button(onClick = onRetry) { Text(stringResource(R.string.chat_retry)) }
                }

            ScanCamera.ASKING, ScanCamera.ON -> Unit
        }
    }
}

@Composable
private fun Message(@StringRes text: Int, action: @Composable () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .verticalScroll(rememberScrollState())
            .padding(Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.CenterVertically)
    ) {
        Icon(
            painterResource(R.drawable.ic_qr_code_scanner),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Spacing.huge)
        )
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        action()
    }
}

/** What to do or what went wrong, then the light and the picture. */
@Composable
private fun Controls(state: ScanUiState, onLight: () -> Unit, onPicture: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.m, Alignment.CenterVertically)
    ) {
        val text = state.hint?.textRes() ?: R.string.scan_body.takeIf { state.camera == ScanCamera.ON }
        if (text != null) {
            Text(
                stringResource(text),
                style = MaterialTheme.typography.bodyMedium,
                color =
                    if (state.hint != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                textAlign = TextAlign.Center,
                minLines = 2, // so that a hint does not change the size of the camera's picture
                modifier = Modifier.semantics { if (state.hint != null) liveRegion = LiveRegionMode.Polite }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            if (state.camera == ScanCamera.ON && state.light != null) {
                FilledTonalIconButton(onClick = onLight) {
                    Icon(
                        painterResource(if (state.light) R.drawable.ic_flashlight_off else R.drawable.ic_flashlight_on),
                        contentDescription =
                            stringResource(if (state.light) R.string.scan_light_off else R.string.scan_light_on)
                    )
                }
            }
            OutlinedButton(onClick = onPicture, enabled = !state.reading) {
                Icon(painterResource(R.drawable.ic_image), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.scan_picture), Modifier.padding(start = Spacing.s))
            }
        }
    }
}

@StringRes
private fun ScanHint.textRes(): Int = when (this) {
    ScanHint.NOT_IMPORT -> R.string.scan_not_import
    ScanHint.NO_CODE -> R.string.scan_none
    ScanHint.SEVERAL -> R.string.scan_several
    ScanHint.UNREADABLE -> R.string.image_failed
}
