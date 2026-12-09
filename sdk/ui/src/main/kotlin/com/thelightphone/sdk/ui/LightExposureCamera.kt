package com.thelightphone.sdk.ui

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The exposure the back camera's auto-exposure settled on for one frame.
 *
 * [meteringAreaSize] is the centre area the auto-exposure is measuring (see
 * [LightExposureCamera]), or null when it uses the camera's own default metering (whole
 * frame), either by request or because the camera doesn't support metering areas.
 * [aeCompensationStops] is any exposure compensation the camera applied on top of its
 * metering (positive = brighter than metered).
 *
 * The rest are raw Camera2 values: [sensitivity] (SENSOR_SENSITIVITY), [sensitivityBoost]
 * (CONTROL_POST_RAW_SENSITIVITY_BOOST, 100 = none), [maxSensitivity] (upper end of
 * SENSOR_INFO_SENSITIVITY_RANGE), [maxSensitivityBoost] (upper end of
 * CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE) and [aeState] (CONTROL_AE_STATE).
 */
data class LightCameraExposure(
    val exposureTimeSeconds: Double,
    val aperture: Double,
    val meteringAreaSize: Float?,
    val aeCompensationStops: Double,
    val sensitivity: Int,
    val sensitivityBoost: Int,
    val maxSensitivity: Int?,
    val maxSensitivityBoost: Int?,
    val aeState: Int?,
) {
    /**
     * Effective sensitivity, including any post-RAW digital boost, in the camera's own ISO
     * units. Camera2 asks for ISO 12232 values, but not every camera is calibrated to it,
     * so a meter may need a per-device correction.
     */
    val iso: Double get() = sensitivity * sensitivityBoost / 100.0

    /**
     * True when the camera has run out of sensitivity: the sensor's analog maximum and, if
     * the camera reports its range, the maximum digital boost (past the analog maximum many
     * cameras keep brightening digitally). A darker scene could read the same, so treat the
     * value as an upper bound on the light rather than a measurement.
     */
    val atLowLightLimit: Boolean
        get() = maxSensitivity != null && sensitivity >= maxSensitivity &&
            (maxSensitivityBoost == null || sensitivityBoost >= maxSensitivityBoost)
}

/**
 * Live back-camera preview that reports the camera's auto-exposure settings, so a tool can
 * use the camera as a reflected-light meter. Readings arrive on the main thread, about
 * five times a second. The camera runs only while this is composed and the
 * lifecycle is resumed.
 *
 * The preview shows the whole 3:4 frame, centred in [modifier]'s bounds and clipped to
 * [shape]. Pass [meteringAreaSize] (0–1, a fraction of the frame's width and height) to
 * make auto-exposure measure only that much of the centre; null uses the camera's
 * default metering (whole frame). The metered area is outlined on the preview, and the
 * outline shows the auto-exposure state: corner marks while it is still adjusting, a
 * closed frame once it has settled (or is locked).
 *
 * [exposureLocked] freezes the preview and stops the camera, to save power, so no readings
 * arrive until it's released. If created while locked, it first runs until auto-exposure
 * settles, then freezes that frame.
 *
 * Host apps must declare [android.Manifest.permission.CAMERA]. The client library's
 * `LightCameraExposureMeter` wraps this with the SDK server's permission calls.
 */
@Composable
fun LightExposureCamera(
    checkCameraPermission: suspend () -> Result<Boolean>,
    launchCameraPermissionRequest: suspend () -> Unit,
    onExposure: (LightCameraExposure) -> Unit,
    modifier: Modifier = Modifier,
    meteringAreaSize: Float? = null,
    shape: Shape? = null,
    exposureLocked: Boolean = false,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var launchedPermissionRequest by remember { mutableStateOf(false) }
    var uiState by remember { mutableStateOf(ExposureCameraState.Loading) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val permissionCheck = checkCameraPermission()
            uiState = when {
                permissionCheck.isFailure -> ExposureCameraState.PermissionError
                permissionCheck.getOrNull() == true -> ExposureCameraState.Active
                !launchedPermissionRequest -> {
                    launchedPermissionRequest = true
                    launchCameraPermissionRequest()
                    ExposureCameraState.Loading
                }
                else -> ExposureCameraState.PermissionDenied
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (uiState) {
            ExposureCameraState.Active -> ExposurePreview(
                lifecycleOwner = lifecycleOwner,
                onExposure = onExposure,
                meteringAreaSize = meteringAreaSize,
                exposureLocked = exposureLocked,
                modifier = Modifier
                    .aspectRatio(FRAME_ASPECT)
                    .let { if (shape != null) it.clip(shape) else it },
            )
            ExposureCameraState.Loading -> Unit
            ExposureCameraState.PermissionDenied ->
                CameraMessage("camera permission is needed to meter with the camera")
            ExposureCameraState.PermissionError ->
                CameraMessage("couldn't check the camera permission")
        }
    }
}

@Composable
private fun CameraMessage(text: String) {
    LightText(
        text = text,
        variant = LightTextVariant.Detail,
        align = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 1f.gridUnitsAsDp()),
    )
}

/** Portrait view of the sensor's 4:3 frame. */
private const val FRAME_ASPECT = 3f / 4f

/** At most this often the camera's settings are reported. */
private const val REPORT_INTERVAL_MILLIS = 200L

/** Longest wait for the camera (preview streaming, auto-exposure settling) when locking. */
private const val CAMERA_WAIT_MILLIS = 3000L

/** Largest outline size, inset so whole-frame metering stays visible inside the clip. */
private const val WHOLE_FRAME_OUTLINE = 0.9f

/** Outline strokes: a wide halo in the background colour under a narrow line. */
private val OUTLINE_HALO = Stroke(width = 7f)
private val OUTLINE_LINE = Stroke(width = 3f)
private val OUTLINE_CORNER = CornerRadius(4f, 4f)

/** Auto-exposure has found its exposure for the scene (flash required: as far as it can). */
private fun isAeConverged(aeState: Int?): Boolean =
    aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
        aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED

private fun isAeSettled(aeState: Int?): Boolean =
    isAeConverged(aeState) || aeState == CaptureResult.CONTROL_AE_STATE_LOCKED

/** The four corner marks of [rect]'s outline, like a camera's focus brackets. */
private fun cornerMarks(rect: Rect): Path {
    val arm = rect.minDimension * 0.25f
    return Path().apply {
        with(rect) {
            moveTo(left, top + arm); lineTo(left, top); lineTo(left + arm, top)
            moveTo(right - arm, top); lineTo(right, top); lineTo(right, top + arm)
            moveTo(right, bottom - arm); lineTo(right, bottom); lineTo(right - arm, bottom)
            moveTo(left + arm, bottom); lineTo(left, bottom); lineTo(left, bottom - arm)
        }
    }
}

/**
 * Outline of the centre [area] (fraction of the size) showing auto-exposure state: a closed
 * frame when [settled], otherwise only its corners. Drawn in its own layer and cached, so
 * camera frames updating the preview underneath don't redraw it.
 */
private fun Modifier.meteringOutline(
    area: Float,
    settled: Boolean,
    color: Color,
    haloColor: Color,
): Modifier = graphicsLayer().drawWithCache {
    val areaSize = Size(size.width * area, size.height * area)
    val rect = Rect(
        Offset((size.width - areaSize.width) / 2f, (size.height - areaSize.height) / 2f),
        areaSize,
    )
    val corners = if (settled) null else cornerMarks(rect)
    onDrawBehind {
        for ((strokeColor, stroke) in arrayOf(haloColor to OUTLINE_HALO, color to OUTLINE_LINE)) {
            if (corners == null) {
                drawRoundRect(strokeColor, rect.topLeft, rect.size, OUTLINE_CORNER, stroke)
            } else {
                drawPath(corners, strokeColor, style = stroke)
            }
        }
    }
}

/** Written on the main thread, read on the camera thread. */
private class CameraLimits {
    @Volatile var maxSensitivity: Int? = null
    @Volatile var maxSensitivityBoost: Int? = null
    @Volatile var fixedAperture: Float? = null
    @Volatile var compensationStep: Double = 0.0
    @Volatile var meteringAreaSize: Float? = null
}

/**
 * Points auto-exposure at the centre [size] of the frame (null: the camera's default).
 * Returns the area now in effect, null if the camera can't meter an area.
 */
private fun applyMeteringArea(camera: Camera, size: Float?): Float? {
    if (size == null) {
        camera.cameraControl.cancelFocusAndMetering()
        return null
    }
    val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f, size)
    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE)
        .disableAutoCancel()
        .build()
    if (!camera.cameraInfo.isFocusMeteringSupported(action)) return null
    camera.cameraControl.startFocusAndMetering(action)
    return size
}

/** CameraX, ready to run [preview] on the back camera for [lifecycleOwner]. */
private class CameraSetup(
    private val provider: ProcessCameraProvider,
    private val preview: Preview,
    private val lifecycleOwner: LifecycleOwner,
) {
    /** Starts the camera and reads its [limits]; null if it can't be opened. */
    @OptIn(ExperimentalCamera2Interop::class)
    fun bind(limits: CameraLimits): Camera? = runCatching {
        val camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
        val info = Camera2CameraInfo.from(camera.cameraInfo)
        limits.maxSensitivity =
            info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.upper
        limits.maxSensitivityBoost =
            info.getCameraCharacteristic(CameraCharacteristics.CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE)
                ?.upper
        limits.fixedAperture =
            info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull()
        limits.compensationStep =
            info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toDouble()
                ?: 0.0
        camera
    }.getOrNull()

    /** Stops the camera. */
    fun unbind() = provider.unbind(preview)
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun ExposurePreview(
    lifecycleOwner: LifecycleOwner,
    onExposure: (LightCameraExposure) -> Unit,
    meteringAreaSize: Float?,
    exposureLocked: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val onExposureState = rememberUpdatedState(onExposure)
    val limits = remember { CameraLimits() }
    var setup by remember { mutableStateOf<CameraSetup?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var appliedArea by remember { mutableStateOf<Float?>(null) }
    var aeState by remember { mutableStateOf<Int?>(null) }
    var frozenFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        // Only the back camera is used: skip validating (and waiting on) the others. This
        // can only be set before CameraX first starts in the process, so it may already be
        // configured; that's fine.
        try {
            ProcessCameraProvider.configureInstance(
                CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
                    .setAvailableCamerasLimiter(CameraSelector.DEFAULT_BACK_CAMERA)
                    .build(),
            )
        } catch (_: IllegalStateException) {
            // Already configured.
        }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var disposed = false

        val captureCallback = object : CameraCaptureSession.CaptureCallback() {
            private var lastReport = 0L

            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult,
            ) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastReport < REPORT_INTERVAL_MILLIS) return
                val exposureNanos = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                val sensitivity = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
                val aperture = result.get(CaptureResult.LENS_APERTURE)
                    ?: limits.fixedAperture
                    ?: return
                if (exposureNanos <= 0 || sensitivity <= 0 || aperture <= 0f) return
                val boost = result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST) ?: 100
                lastReport = now
                val compensation = result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION) ?: 0
                val exposure = LightCameraExposure(
                    exposureTimeSeconds = exposureNanos / 1e9,
                    aperture = aperture.toDouble(),
                    meteringAreaSize = limits.meteringAreaSize,
                    aeCompensationStops = compensation * limits.compensationStep,
                    sensitivity = sensitivity,
                    sensitivityBoost = boost,
                    maxSensitivity = limits.maxSensitivity,
                    maxSensitivityBoost = limits.maxSensitivityBoost,
                    aeState = result.get(CaptureResult.CONTROL_AE_STATE),
                )
                mainExecutor.execute {
                    if (!disposed) {
                        aeState = exposure.aeState
                        onExposureState.value(exposure)
                    }
                }
            }
        }

        val previewBuilder = Preview.Builder().setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build(),
        )
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(captureCallback)
        val preview = previewBuilder.build()
        preview.setSurfaceProvider(previewView.surfaceProvider)

        providerFuture.addListener({
            if (disposed) return@addListener
            val provider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
            setup = CameraSetup(provider, preview, lifecycleOwner)
        }, mainExecutor)

        onDispose {
            disposed = true
            setup?.unbind()
            setup = null
            camera = null
        }
    }

    LaunchedEffect(camera, meteringAreaSize) {
        val bound = camera ?: return@LaunchedEffect
        val applied = runCatching { applyMeteringArea(bound, meteringAreaSize) }.getOrNull()
        limits.meteringAreaSize = applied
        appliedArea = applied
    }

    // Runs the camera while unlocked; locking keeps the frame on screen and stops the
    // camera. Keyed on the setup as composed, so a run started before CameraX was ready
    // doesn't act on it.
    val composedSetup = setup
    LaunchedEffect(composedSetup, exposureLocked) {
        val cameraSetup = composedSetup ?: return@LaunchedEffect
        if (!exposureLocked) {
            frozenFrame = null
            if (camera == null) camera = cameraSetup.bind(limits)
            return@LaunchedEffect
        }
        if (frozenFrame == null) {
            if (camera == null) {
                // Created while locked (e.g. back from another screen): run the camera until
                // auto-exposure settles on the scene, and keep that frame.
                camera = cameraSetup.bind(limits)
                withTimeoutOrNull(CAMERA_WAIT_MILLIS) { snapshotFlow { aeState }.first(::isAeConverged) }
            }
            withTimeoutOrNull(CAMERA_WAIT_MILLIS) {
                while (previewView.previewStreamState.value != PreviewView.StreamState.STREAMING) {
                    delay(50)
                }
            }
            // Already view-sized and transformed: drawn over the stopped preview as is.
            frozenFrame = previewView.bitmap?.asImageBitmap()
        }
        cameraSetup.unbind()
        camera = null
        aeState = null
    }

    val outlineColor = LightThemeTokens.colors.content
    val haloColor = LightThemeTokens.colors.background
    Box(modifier = modifier) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        frozenFrame?.let { frame ->
            Image(
                bitmap = frame,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .meteringOutline(
                    area = (appliedArea ?: 1f).coerceAtMost(WHOLE_FRAME_OUTLINE),
                    settled = exposureLocked || isAeSettled(aeState),
                    color = outlineColor,
                    haloColor = haloColor,
                ),
        )
    }
}

private enum class ExposureCameraState {
    Loading, PermissionError, PermissionDenied, Active
}
