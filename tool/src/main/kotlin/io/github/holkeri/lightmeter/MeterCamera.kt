package io.github.holkeri.lightmeter

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import com.thelightphone.sdk.LightCamera
import com.thelightphone.sdk.ui.LightCameraController
import com.thelightphone.sdk.ui.LightCameraExposure
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp

/** The camera frame, portrait. */
private const val FRAME_ASPECT = 3f / 4f

/** Size of the frozen frame if it has to be a photo: enough for the screen. */
private const val FROZEN_FRAME_SIZE = 1200

/** Largest outline, inset so a whole-frame outline stays inside the rounded clip. */
private const val WHOLE_FRAME_OUTLINE = 0.9f

private val OUTLINE_HALO = Stroke(width = 7f)
private val OUTLINE_LINE = Stroke(width = 3f)
private val OUTLINE_CORNER = CornerRadius(4f, 4f)

/**
 * The camera preview with the metering area outlined. When [locked], it shows the preview's
 * current frame ([frozenFrame]) instead, and the camera stops.
 */
@Composable
fun MeterCamera(
    meteringAreaSize: Float,
    settled: Boolean,
    locked: Boolean,
    frozenFrame: ImageBitmap?,
    onExposure: (LightCameraExposure) -> Unit,
    onFrozenFrame: (ImageBitmap) -> Unit,
    modifier: Modifier = Modifier,
) {
    val controller = remember { LightCameraController() }
    LaunchedEffect(locked) {
        if (locked && frozenFrame == null) {
            val frame = controller.previewFrame()
                ?: controller.takePhoto(maxSize = FROZEN_FRAME_SIZE)?.image
            frame?.let(onFrozenFrame)
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(FRAME_ASPECT)
            .clip(RoundedCornerShape(1f.gridUnitsAsDp())),
    ) {
        if (frozenFrame == null) {
            LightCamera(
                controller = controller,
                onExposure = onExposure,
                meteringAreaSize = meteringAreaSize,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                bitmap = frozenFrame,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .meteringOutline(
                    area = meteringAreaSize.coerceAtMost(WHOLE_FRAME_OUTLINE),
                    settled = locked || settled,
                    color = LightThemeTokens.colors.content,
                    haloColor = LightThemeTokens.colors.background,
                ),
        )
    }
}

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
 * Outline of the centre [area] (fraction of the size): a closed frame once auto-exposure has
 * [settled], otherwise only its corners. In its own layer, so preview frames don't redraw it.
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
