package com.thelightphone.sdk.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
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
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ExperimentalCameraProviderConfiguration
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * The exposure the back camera's auto-exposure chose for a preview frame or a photo.
 * [iso] includes any digital boost applied after the sensor. [settled] is true once
 * auto-exposure has stopped adjusting to the scene.
 */
data class LightCameraExposure(
    val exposureTimeSeconds: Double,
    val aperture: Double,
    val iso: Int,
    val settled: Boolean,
)

/** An upright photo, with its exposure if the camera reported it. */
class LightCameraPhoto(
    val image: ImageBitmap,
    val exposure: LightCameraExposure?,
)

/** Takes photos and preview frames from the [LightCameraPreview] it's passed to, while it's showing. */
class LightCameraController {
    internal var photoTaker: (suspend (Int?) -> LightCameraPhoto?)? = null
    internal var frameGrabber: (() -> ImageBitmap?)? = null

    /**
     * What the preview shows right now, at its size on screen. Much quicker than [takePhoto].
     * Returns null if the preview isn't showing the camera yet.
     */
    fun previewFrame(): ImageBitmap? = frameGrabber?.invoke()

    /**
     * Takes a photo at the camera's full resolution, or scaled down so that neither side is
     * longer than [maxSize] pixels. Returns null if the camera isn't running or the photo
     * fails.
     */
    suspend fun takePhoto(maxSize: Int? = null): LightCameraPhoto? = photoTaker?.invoke(maxSize)
}

/**
 * Live preview of the back camera. The camera runs while this is composed and the
 * lifecycle is resumed. The whole frame (3:4 in portrait) is scaled to fit [modifier]'s
 * bounds.
 *
 * Pass a [controller] to take photos, and [onExposure] to get the exposure of preview
 * frames about five times a second. [meteringAreaSize] (0–1, a fraction of the frame's
 * width and height) makes auto-exposure measure only that much of the centre of the frame;
 * null uses the camera's default.
 *
 * Host apps must declare [android.Manifest.permission.CAMERA]. The client library's
 * `LightCamera` wraps this with the SDK server's permission calls.
 */
@Composable
fun LightCameraPreview(
    checkCameraPermission: suspend () -> Result<Boolean>,
    launchCameraPermissionRequest: suspend () -> Unit,
    modifier: Modifier = Modifier,
    controller: LightCameraController? = null,
    onExposure: ((LightCameraExposure) -> Unit)? = null,
    meteringAreaSize: Float? = null,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var launchedPermissionRequest by remember { mutableStateOf(false) }
    var uiState by remember { mutableStateOf(CameraUiState.Loading) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val permissionCheck = checkCameraPermission()
            uiState = when {
                permissionCheck.isFailure -> CameraUiState.PermissionError
                permissionCheck.getOrNull() == true -> CameraUiState.Active
                !launchedPermissionRequest -> {
                    launchedPermissionRequest = true
                    launchCameraPermissionRequest()
                    CameraUiState.Loading
                }
                else -> CameraUiState.PermissionDenied
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (uiState) {
            CameraUiState.Active -> CameraView(
                lifecycleOwner = lifecycleOwner,
                controller = controller,
                onExposure = onExposure,
                meteringAreaSize = meteringAreaSize,
                modifier = Modifier.fillMaxSize(),
            )
            CameraUiState.Loading -> Unit
            CameraUiState.PermissionDenied -> CameraMessage("camera permission is needed")
            CameraUiState.PermissionError -> CameraMessage("couldn't check the camera permission")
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

private enum class CameraUiState {
    Loading, PermissionError, PermissionDenied, Active
}

@Composable
private fun CameraView(
    lifecycleOwner: LifecycleOwner,
    controller: LightCameraController?,
    onExposure: ((LightCameraExposure) -> Unit)?,
    meteringAreaSize: Float?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val onExposureState = rememberUpdatedState(onExposure)
    var camera by remember { mutableStateOf<Camera?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            // A TextureView, so the preview can be clipped like other composables.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val session = CameraSession(
            context = context,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            takesPhotos = controller != null,
            onExposure = { onExposureState.value?.invoke(it) },
            onBound = { camera = it },
        )
        val photoTaker: suspend (Int?) -> LightCameraPhoto? = session::takePhoto
        val frameGrabber: () -> ImageBitmap? = {
            if (previewView.previewStreamState.value == PreviewView.StreamState.STREAMING) {
                previewView.bitmap?.asImageBitmap()
            } else {
                null
            }
        }
        controller?.photoTaker = photoTaker
        controller?.frameGrabber = frameGrabber
        onDispose {
            if (controller?.photoTaker === photoTaker) controller.photoTaker = null
            if (controller?.frameGrabber === frameGrabber) controller.frameGrabber = null
            session.close()
            camera = null
        }
    }

    LaunchedEffect(camera, meteringAreaSize) {
        val bound = camera ?: return@LaunchedEffect
        runCatching { applyMeteringArea(bound, meteringAreaSize) }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/** Points auto-exposure at the centre [size] of the frame, or back to the camera's default. */
private fun applyMeteringArea(camera: Camera, size: Float?) {
    if (size == null) {
        camera.cameraControl.cancelFocusAndMetering()
        return
    }
    val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f, size)
    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE)
        .disableAutoCancel()
        .build()
    if (camera.cameraInfo.isFocusMeteringSupported(action)) {
        camera.cameraControl.startFocusAndMetering(action)
    }
}

private const val EXPOSURE_INTERVAL_MILLIS = 200L
private const val PHOTO_EXPOSURE_WAIT_MILLIS = 500L
private const val RECENT_EXPOSURES = 60

/** CameraX use cases for one [CameraView], bound to [lifecycleOwner] until [close]. */
@OptIn(ExperimentalCamera2Interop::class, ExperimentalCameraProviderConfiguration::class)
private class CameraSession(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    takesPhotos: Boolean,
    private val onExposure: (LightCameraExposure) -> Unit,
    private val onBound: (Camera) -> Unit,
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val useCases: List<UseCase>
    private val imageCapture: ImageCapture?
    private var provider: ProcessCameraProvider? = null

    @Volatile private var closed = false

    /** Used when capture results leave out the aperture, as fixed-aperture cameras may. */
    @Volatile private var fixedAperture: Float? = null

    /** Exposures of recent captures by sensor timestamp, to match photos with. */
    private val recentExposures = object : LinkedHashMap<Long, LightCameraExposure>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, LightCameraExposure>) =
            size > RECENT_EXPOSURES
    }

    init {
        // Only the back camera is used, so CameraX needn't check the others. This can only be
        // set before CameraX first starts in the process, so it may already be configured.
        try {
            ProcessCameraProvider.configureInstance(
                CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
                    .setAvailableCamerasLimiter(CameraSelector.DEFAULT_BACK_CAMERA)
                    .build(),
            )
        } catch (_: IllegalStateException) {
            // Already configured.
        }
        val frame = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        val previewBuilder = Preview.Builder().setResolutionSelector(frame)
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(previewCallback())
        val preview = previewBuilder.build()
        preview.setSurfaceProvider(previewView.surfaceProvider)

        imageCapture = if (takesPhotos) {
            val builder = ImageCapture.Builder().setResolutionSelector(frame)
            Camera2Interop.Extender(builder).setSessionCaptureCallback(photoCallback())
            builder.build()
        } else {
            null
        }
        useCases = listOfNotNull(preview, imageCapture)

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            if (closed) return@addListener
            val cameraProvider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
            provider = cameraProvider
            bind(cameraProvider)?.let(onBound)
        }, mainExecutor)
    }

    private fun bind(cameraProvider: ProcessCameraProvider): Camera? = runCatching {
        val camera = cameraProvider.bindToLifecycle(
            lifecycleOwner,
            CameraSelector.DEFAULT_BACK_CAMERA,
            *useCases.toTypedArray(),
        )
        fixedAperture = Camera2CameraInfo.from(camera.cameraInfo)
            .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            ?.firstOrNull()
        camera
    }.getOrNull()

    fun close() {
        closed = true
        provider?.unbind(*useCases.toTypedArray())
    }

    private fun exposureOf(result: CaptureResult): LightCameraExposure? {
        val exposureNanos = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return null
        val sensitivity = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return null
        val aperture = result.get(CaptureResult.LENS_APERTURE) ?: fixedAperture ?: return null
        if (exposureNanos <= 0 || sensitivity <= 0 || aperture <= 0f) return null
        val boost = result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST) ?: 100
        val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
        return LightCameraExposure(
            exposureTimeSeconds = exposureNanos / 1e9,
            aperture = aperture.toDouble(),
            iso = sensitivity * boost / 100,
            settled = aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                aeState == CaptureResult.CONTROL_AE_STATE_LOCKED,
        )
    }

    private fun previewCallback() = object : CameraCaptureSession.CaptureCallback() {
        private var lastReport = 0L

        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastReport < EXPOSURE_INTERVAL_MILLIS) return
            val exposure = exposureOf(result) ?: return
            lastReport = now
            mainExecutor.execute { if (!closed) onExposure(exposure) }
        }
    }

    private fun photoCallback() = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            val timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            val exposure = exposureOf(result) ?: return
            synchronized(recentExposures) { recentExposures[timestamp] = exposure }
        }
    }

    suspend fun takePhoto(maxSize: Int?): LightCameraPhoto? {
        val capture = imageCapture ?: return null
        if (closed) return null
        val image = suspendCancellableCoroutine<ImageProxy?> { continuation ->
            capture.takePicture(
                mainExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        continuation.resume(image) { _, proxy, _ -> proxy.close() }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        continuation.resume(null)
                    }
                },
            )
        } ?: return null
        val timestamp = image.imageInfo.timestamp
        val bitmap = withContext(Dispatchers.Default) { image.use { decodePhoto(it, maxSize) } } ?: return null
        return LightCameraPhoto(bitmap.asImageBitmap(), photoExposure(timestamp))
    }

    /** The photo's capture result can arrive after the image itself. */
    private suspend fun photoExposure(timestamp: Long): LightCameraExposure? {
        val deadline = SystemClock.elapsedRealtime() + PHOTO_EXPOSURE_WAIT_MILLIS
        while (true) {
            synchronized(recentExposures) { recentExposures[timestamp] }?.let { return it }
            if (SystemClock.elapsedRealtime() >= deadline) return null
            delay(50)
        }
    }
}

/** Decodes a JPEG [image] upright, scaled down to fit [maxSize] if given. */
private fun decodePhoto(image: ImageProxy, maxSize: Int?): Bitmap? {
    val buffer = image.planes.firstOrNull()?.buffer ?: return null
    val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val longest = max(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return null
    var sampleSize = 1
    if (maxSize != null) {
        while (longest / (sampleSize * 2) >= maxSize) sampleSize *= 2
    }
    val decoded = BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sampleSize },
    ) ?: return null
    val scale = if (maxSize == null) 1f else minOf(1f, maxSize.toFloat() / max(decoded.width, decoded.height))
    val rotation = image.imageInfo.rotationDegrees
    if (scale == 1f && rotation == 0) return decoded
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postRotate(rotation.toFloat())
    }
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        .also { if (it !== decoded) decoded.recycle() }
}
