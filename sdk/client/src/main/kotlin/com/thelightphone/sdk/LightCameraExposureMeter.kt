package com.thelightphone.sdk

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.ui.LightCameraExposure
import com.thelightphone.sdk.ui.LightExposureCamera

/**
 * Back-camera preview that reports the camera's auto-exposure settings via [onExposure],
 * for using the camera as a reflected-light meter. Wraps the UI library's
 * [LightExposureCamera] with the SDK server's camera permission check and request.
 * See [LightExposureCamera] for [meteringAreaSize], [shape] and [exposureLocked].
 *
 * The tool must list `android.permission.CAMERA` in its lighttool.toml permissions.
 */
@Composable
fun LightCameraExposureMeter(
    onExposure: (LightCameraExposure) -> Unit,
    modifier: Modifier = Modifier,
    meteringAreaSize: Float? = null,
    shape: Shape? = null,
    exposureLocked: Boolean = false,
) {
    val permissionLauncher = rememberPermissionRequestLauncher(Manifest.permission.CAMERA)
    LightExposureCamera(
        checkCameraPermission = {
            checkPermission(Manifest.permission.CAMERA).asKotlinResult
                .map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }
        },
        launchCameraPermissionRequest = { permissionLauncher?.launch() },
        onExposure = onExposure,
        modifier = modifier,
        meteringAreaSize = meteringAreaSize,
        shape = shape,
        exposureLocked = exposureLocked,
    )
}
