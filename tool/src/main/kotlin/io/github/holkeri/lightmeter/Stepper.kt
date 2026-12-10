package io.github.holkeri.lightmeter

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIconConfiguration
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/** A value between back/forward arrows that call [onStep] with -1 or +1. */
@Composable
fun Stepper(value: String, onStep: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(4f.gridUnitsAsDp()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(LightIcons.BACK) { onStep(-1) }
        LightText(
            text = value,
            variant = LightTextVariant.Subheading,
            align = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(LightIcons.ARROW_RIGHT) { onStep(1) }
    }
}

/**
 * A labelled value between up/down arrows: up calls [onStep] with +1 (the next value in
 * the list), down with -1. [upDescription] and [downDescription] name what they do.
 */
@Composable
fun VerticalStepper(
    label: String,
    value: String,
    onStep: (Int) -> Unit,
    upDescription: String,
    downDescription: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(LightIcons.UP, height = 3f, description = upDescription) { onStep(1) }
        LabelledValue(label, value)
        IconButton(LightIcons.DOWN, height = 3f, description = downDescription) { onStep(-1) }
    }
}

/** A small [label] above its [value]. */
@Composable
fun LabelledValue(label: String, value: String) {
    LightText(text = label, variant = LightTextVariant.Superfine)
    LightText(text = value, variant = LightTextVariant.Subheading)
}

/** An icon with a touch target five grid units wide and [height] tall. */
@Composable
fun IconButton(
    icon: LightIconConfiguration,
    modifier: Modifier = Modifier,
    height: Float = 4f,
    description: String? = icon.name,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .width(5f.gridUnitsAsDp())
            .height(height.gridUnitsAsDp())
            .lightClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LightIcon(icon = icon, contentDescription = description)
    }
}
