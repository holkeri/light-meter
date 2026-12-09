package io.github.holkeri.lightmeter

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlin.math.abs

/** How many stops of the scale fit across the tuner's width. */
private const val VISIBLE_STOPS = 5f

private const val SLIDE_MILLIS = 450

/** Smaller moves jump instead of sliding, so meter noise doesn't keep the tuner animating. */
private const val MIN_SLIDE_STOPS = 0.05f

/**
 * A meter needle over a sliding scale, like a radio tuner: the needle stays in the
 * centre at the metered [position], and the [scale] of standard values slides under it
 * (animated). The standard value nearest the needle, [selectedIndex], is drawn large:
 * it's the one to set on the camera.
 */
@Composable
fun ExposureTuner(
    scale: LightMeterMath.TunerScale,
    selectedIndex: Int,
    position: Double,
    description: String,
    modifier: Modifier = Modifier,
) {
    // A new scale (priority switched) starts where it is instead of sliding across.
    val animated = remember(scale) { Animatable(position.toFloat()) }
    LaunchedEffect(scale, position) {
        val target = position.toFloat()
        if (abs(target - animated.value) < MIN_SLIDE_STOPS) {
            animated.snapTo(target)
        } else {
            animated.animateTo(target, tween(SLIDE_MILLIS, easing = FastOutSlowInEasing))
        }
    }

    val color = LightThemeTokens.colors.content
    val background = LightThemeTokens.colors.background
    val tickBand = 1.5f.gridUnitsAsDp()
    val visible = remember(scale, selectedIndex) { scale.visibleLabels(selectedIndex).sorted() }

    Layout(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .clearAndSetSemantics { contentDescription = description }
            .drawWithCache {
                val stop = size.width / VISIBLE_STOPS
                val centre = size.width / 2f
                val band = tickBand.toPx()
                val line = 1.dp.toPx()
                val baseline = band * 0.45f
                val head = band * 0.25f
                val needleHead = Path().apply {
                    moveTo(centre - head, 0f)
                    lineTo(centre + head, 0f)
                    lineTo(centre, head * 1.4f)
                    close()
                }
                onDrawBehind {
                    drawLine(color, Offset(0f, baseline), Offset(size.width, baseline), strokeWidth = line)
                    scale.ticks.forEach { (p, major) ->
                        val x = centre + (p.toFloat() - animated.value) * stop
                        if (x < -stop || x > size.width + stop) return@forEach
                        val half = band * if (major) 0.3f else 0.18f
                        drawLine(color, Offset(x, baseline - half), Offset(x, baseline + half), strokeWidth = line * 2)
                    }
                    // The needle: a pointer from the top through the scale, edged in the
                    // background colour so it stands out from the ticks.
                    val needle = line * 3
                    drawLine(background, Offset(centre, 0f), Offset(centre, band), strokeWidth = needle + line * 4)
                    drawLine(color, Offset(centre, band * 0.2f), Offset(centre, band), strokeWidth = needle)
                    drawPath(needleHead, color)
                }
            },
        content = {
            visible.forEach { i ->
                LightText(
                    text = scale.labels[i],
                    variant = if (i == selectedIndex) LightTextVariant.Heading else LightTextVariant.Superfine,
                )
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val band = tickBand.roundToPx()
        val labelHeight = placeables.maxOfOrNull { it.height } ?: 0
        val width = constraints.maxWidth
        layout(width, band + labelHeight) {
            val stop = width / VISIBLE_STOPS
            placeables.forEachIndexed { n, placeable ->
                // Read in placement, so the slide only re-places the labels.
                val x = width / 2f + (scale.positions[visible[n]].toFloat() - animated.value) * stop
                placeable.place(
                    x = (x - placeable.width / 2f).toInt(),
                    y = band + (labelHeight - placeable.height) / 2,
                )
            }
        }
    }
}
