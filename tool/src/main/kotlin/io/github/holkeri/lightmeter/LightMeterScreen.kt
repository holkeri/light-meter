package io.github.holkeri.lightmeter

import android.hardware.camera2.CaptureResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightCameraExposureMeter
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.ui.LightCameraExposure
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

@InitialScreen
class LightMeterScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, LightMeterViewModel>(sealedActivity) {

    override val viewModelClass: Class<LightMeterViewModel>
        get() = LightMeterViewModel::class.java

    override fun createViewModel(): LightMeterViewModel {
        return LightMeterViewModel(lightContext.dataStore)
    }

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        val themeColors by LightThemeController.colors.collectAsState()
        val reading = state.reading

        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .padding(top = 0.25f.gridUnitsAsDp()),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    SideColumn {
                        VerticalStepper(
                            label = "ISO",
                            value = "${state.iso}",
                            onStep = { viewModel.stepIso(it) },
                            upDescription = "raise ISO",
                            downDescription = "lower ISO",
                            modifier = Modifier.align(Alignment.Center),
                        )
                        Column(
                            modifier = Modifier.align(Alignment.BottomCenter),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LightText(text = "EV", variant = LightTextVariant.Superfine)
                            LightText(
                                text = reading?.let { "${LightMeterMath.roundTenths(it.ev)}" } ?: "—",
                                variant = LightTextVariant.Fine,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        LightCameraExposureMeter(
                            onExposure = { viewModel.onCameraExposure(it) },
                            meteringAreaSize = state.meteringMode.areaSize,
                            exposureLocked = state.exposureLocked,
                            shape = RoundedCornerShape(1f.gridUnitsAsDp()),
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Diagnostics only: over the preview, so they don't move the layout.
                        if (state.showCameraValues && reading != null) {
                            CameraValues(
                                camera = reading.camera,
                                rawEv100 = reading.rawEv100,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 0.5f.gridUnitsAsDp()),
                            )
                        }
                    }
                    SideColumn {
                        IconButton(
                            icon = LightIcons.SETTINGS,
                            height = 3f,
                            modifier = Modifier.align(Alignment.TopCenter),
                        ) { navigateTo({ SettingsScreen(it) }) }
                        VerticalStepper(
                            label = state.fixedName,
                            value = state.fixedValueText,
                            onStep = { viewModel.stepFixedValue(it) },
                            upDescription = if (state.aperturePriority) "smaller aperture" else "slower shutter",
                            downDescription = if (state.aperturePriority) "larger aperture" else "faster shutter",
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }

                Readout(state.computedName, reading)
                BottomControls(state)
            }
        }
    }

    /** A narrow column beside the preview, for a stepper and its neighbours. */
    @Composable
    private fun SideColumn(content: @Composable BoxScope.() -> Unit) {
        Box(
            modifier = Modifier
                .width(5f.gridUnitsAsDp())
                .fillMaxHeight(),
            content = content,
        )
    }

    /**
     * Metering mode (center → spot → full), the exposure lock, which holds the reading
     * (and stops the camera) until tapped again, and the priority mode.
     */
    @Composable
    private fun BottomControls(state: LightMeterViewModel.UiState) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(4f.gridUnitsAsDp()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlCell(onClick = { viewModel.cycleMeteringMode() }) {
                LightText(text = "Metering", variant = LightTextVariant.Superfine)
                LightText(text = state.meteringMode.label, variant = LightTextVariant.Subheading)
            }
            ControlCell(
                onClick = { viewModel.toggleExposureLock() },
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = if (state.exposureLocked) "unlock exposure" else "lock exposure"
                },
            ) {
                Padlock(locked = state.exposureLocked, modifier = Modifier.size(2f.gridUnitsAsDp()))
            }
            ControlCell(onClick = { viewModel.togglePriority() }) {
                LightText(text = "Priority", variant = LightTextVariant.Superfine)
                LightText(text = state.fixedName, variant = LightTextVariant.Subheading)
            }
        }
    }

    @Composable
    private fun RowScope.ControlCell(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .lightClickable(onClick = onClick)
                .then(modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content,
        )
    }

    /** A padlock in the theme's content colour; the shackle lifts open when unlocked. */
    @Composable
    private fun Padlock(locked: Boolean, modifier: Modifier = Modifier) {
        val color = LightThemeTokens.colors.content
        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            val stroke = w * 0.12f
            val bodyTop = h * 0.45f
            drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.1f, bodyTop),
                size = Size(w * 0.8f, h - bodyTop),
                cornerRadius = CornerRadius(w * 0.08f),
            )
            val lift = if (locked) 0f else h * 0.15f
            val shackleLeft = w * 0.25f
            val shackleRight = w * 0.75f
            val radius = (shackleRight - shackleLeft) / 2f
            val archCentreY = radius + stroke / 2f
            val shackle = Path().apply {
                moveTo(shackleLeft, bodyTop - lift)
                lineTo(shackleLeft, archCentreY)
                arcTo(
                    rect = Rect(shackleLeft, archCentreY - radius, shackleRight, archCentreY + radius),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = 180f,
                    forceMoveTo = false,
                )
                // Locked: the right leg goes into the body. Open: it stops short.
                lineTo(shackleRight, if (locked) bodyTop else archCentreY + h * 0.08f)
            }
            translate(top = -lift) {
                drawPath(shackle, color = color, style = Stroke(width = stroke))
            }
        }
    }

    /** The tuner with the computed setting, and any notes about the reading. */
    @Composable
    private fun Readout(name: String, reading: LightMeterViewModel.Reading?) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 0.5f.gridUnitsAsDp()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 4.5f.gridUnitsAsDp()),
                contentAlignment = Alignment.Center,
            ) {
                if (reading == null) {
                    LightText(text = "waiting for the camera...", variant = LightTextVariant.Detail)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LightText(
                            text = name,
                            variant = LightTextVariant.Superfine,
                            modifier = Modifier.padding(bottom = 0.3f.gridUnitsAsDp()),
                        )
                        ExposureTuner(
                            scale = reading.exposure.scale,
                            selectedIndex = reading.exposure.scaleIndex,
                            position = reading.exposure.position,
                            description = "$name ${reading.exposure.valueText}",
                        )
                    }
                }
            }
            if (reading == null) return@Column
            val notes = listOfNotNull(
                "camera's own metering: no metering area support".takeIf {
                    reading.camera.meteringAreaSize == null
                },
                "at the camera's max ISO: may be darker".takeIf { reading.camera.atLowLightLimit },
            )
            notes.forEach {
                LightText(text = it, variant = LightTextVariant.Superfine, align = TextAlign.Center)
            }
        }
    }

    @Composable
    private fun CameraValues(camera: LightCameraExposure, rawEv100: Double, modifier: Modifier = Modifier) {
        val boost = if (camera.sensitivityBoost == 100) "" else "×${camera.sensitivityBoost}%"
        val aeState = when (camera.aeState) {
            CaptureResult.CONTROL_AE_STATE_INACTIVE -> "inactive"
            CaptureResult.CONTROL_AE_STATE_SEARCHING -> "searching"
            CaptureResult.CONTROL_AE_STATE_CONVERGED -> "converged"
            CaptureResult.CONTROL_AE_STATE_LOCKED -> "locked"
            CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED -> "flash required"
            CaptureResult.CONTROL_AE_STATE_PRECAPTURE -> "precapture"
            else -> "unknown"
        }
        val compensation = LightMeterMath.roundTenths(camera.aeCompensationStops)
        // What the camera chose, and the EV it implies before the correction.
        val lines = listOf(
            "${LightMeterMath.formatShutter(camera.exposureTimeSeconds)} · " +
                "${LightMeterMath.formatAperture(LightMeterMath.roundTenths(camera.aperture))} · ISO ${camera.sensitivity}$boost",
            "AE $aeState · raw EV ${LightMeterMath.roundTenths(rawEv100)}" +
                if (compensation != 0.0) " · comp $compensation" else "",
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = modifier
                .background(
                    LightThemeTokens.colors.background.copy(alpha = 0.75f),
                    RoundedCornerShape(0.5f.gridUnitsAsDp()),
                )
                .padding(horizontal = 0.5f.gridUnitsAsDp(), vertical = 0.25f.gridUnitsAsDp()),
        ) {
            lines.forEach { LightText(text = it, variant = LightTextVariant.Superfine, align = TextAlign.Center) }
        }
    }
}
