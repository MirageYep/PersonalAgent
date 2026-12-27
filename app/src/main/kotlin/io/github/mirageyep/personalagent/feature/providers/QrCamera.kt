package io.github.mirageyep.personalagent.feature.providers

import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.View
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.TorchState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.asFlow
import io.github.mirageyep.personalagent.core.qr.QrCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The camera of the scan page (PLAN §9.4.24): its picture, its light and the QR codes it sees, which go to [onCode] on
 * another thread. Everything else here belongs to the main thread.
 */
@Stable
class QrCamera(private val onCode: (String) -> Unit) {
    private val attempts = MutableStateFlow(0)
    private var control: CameraControl? = null

    /** Where the picture is wanted. */
    var request by mutableStateOf<SurfaceRequest?>(null)
        private set

    /** Whether the light is on; null when there is none. */
    var light by mutableStateOf<Boolean?>(null)
        private set

    /** The camera cannot be used right now, for example because another app has it. CameraX may still recover. */
    var failed by mutableStateOf(false)
        private set

    fun switchLight() {
        control?.enableTorch(light == false)
    }

    /** Tries again when the camera failed. */
    fun retry() {
        if (failed) attempts.update { it + 1 }
    }

    /** Uses the camera while [owner] is started, until this is cancelled. [view] tells how the screen is turned. */
    suspend fun run(owner: LifecycleOwner, view: View) {
        attempts.collectLatest {
            failed = false
            try {
                use(ProcessCameraProvider.awaitInstance(view.context), owner, view)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Cameras fail in many ways, some only on certain phones. The page still reads pictures.
                Log.w("QrCamera", "The camera did not start", e)
                failed = true
            }
        }
    }

    private suspend fun use(provider: ProcessCameraProvider, owner: LifecycleOwner, view: View) {
        val selector =
            listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                .firstOrNull(provider::hasCamera)
                ?: provider.availableCameraInfos.first().cameraSelector // one that is plugged in
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider { request = it }
        val analysis = codeAnalysis()
        val session = SessionConfig(listOf(preview, analysis))

        // Turning a phone from one landscape to the other changes nothing but the display's rotation.
        val turn = { view.display?.let { preview.targetRotation = it.rotation } }
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = Unit

                override fun onDisplayRemoved(displayId: Int) = Unit

                override fun onDisplayChanged(displayId: Int) {
                    turn()
                }
            }
        turn()
        displays.registerDisplayListener(listener, null)
        try {
            val camera = provider.bindToLifecycle(owner, selector, session)
            control = camera.cameraControl
            coroutineScope {
                launch { camera.cameraInfo.cameraState.asFlow().collect { failed = it.error != null } }
                if (camera.cameraInfo.hasFlashUnit()) {
                    launch { camera.cameraInfo.torchState.asFlow().collect { light = it == TorchState.ON } }
                }
            }
        } finally {
            displays.unregisterDisplayListener(listener)
            analysis.clearAnalyzer()
            provider.unbind(session)
            control = null
            light = null
            request = null
        }
    }

    private fun codeAnalysis(): ImageAnalysis {
        val size = ResolutionStrategy(SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
        return ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(size).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply { setAnalyzer(Dispatchers.Default.limitedParallelism(1).asExecutor(), CodeAnalyzer(onCode)) }
    }

    private companion object {
        /** 4:3, so that a large code gets at least three pixels per module. */
        val SIZE = Size(1_920, 1_440)
    }
}

/** Looks for a QR code in the camera's pictures, a few times a second to spare the battery. */
private class CodeAnalyzer(private val onCode: (String) -> Unit) : ImageAnalysis.Analyzer {
    private var next = 0L
    private var turn = 0
    private var luma = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now < next) return image.close()
        next = now + INTERVAL_MS
        val width = image.width
        val height = image.height
        val rowStride: Int
        // The camera waits for its picture, so only the brightness is copied and the picture given back.
        image.use {
            val plane = it.planes[0]
            rowStride = plane.rowStride
            if (luma.size != rowStride * height) luma = ByteArray(rowStride * height)
            // The last row can end where the picture ends.
            plane.buffer.run { get(luma, 0, minOf(remaining(), luma.size)) }
        }
        // A code is found in any quarter turn, so it does not matter how the phone is held.
        QrCodes.read(luma, width, height, rowStride, turn++)?.let(onCode)
    }

    private companion object {
        const val INTERVAL_MS = 125L
    }
}

/** What [camera] sees. A tap focuses, two fingers zoom. */
@Composable
fun QrCameraPicture(camera: QrCamera, modifier: Modifier = Modifier) {
    camera.request?.let {
        CameraXViewfinder(it, modifier, isTapToFocusEnabled = true, isPinchToZoomEnabled = true)
    }
}
