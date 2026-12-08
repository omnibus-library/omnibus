package com.omnibus.omnibus.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.rememberReducedMotion

private const val PULSE_MILLIS = 900
private const val PULSE_LOW_ALPHA = 0.45f

/**
 * A rounded block that stands in for a figure, chart or list while it loads, sized by [modifier] to about the size of
 * what it replaces. It slowly pulses, unless the system asks for no animation. A screen reader skips it.
 *
 * @param color The block's color. The default suits content on `bg0` or `bg1`; pass a stronger one on `bg2`.
 */
@Composable
fun Placeholder(
    modifier: Modifier = Modifier,
    color: Color = OmnibusTheme.palette.bg2,
    shape: Shape = RoundedCornerShape(Radius.sm),
) {
    val pulse = if (rememberReducedMotion()) {
        null
    } else {
        rememberInfiniteTransition(label = "placeholder").animateFloat(
            initialValue = 1f,
            targetValue = PULSE_LOW_ALPHA,
            animationSpec = infiniteRepeatable(tween(PULSE_MILLIS), RepeatMode.Reverse),
            label = "placeholder-alpha",
        )
    }
    Box(
        modifier
            .clearAndSetSemantics {}
            // Read in the layer, so the pulse redraws without recomposing.
            .graphicsLayer { alpha = pulse?.value ?: 1f }
            .background(color, shape),
    )
}

@PreviewLightDark
@Composable
private fun PlaceholderPreview() {
    OmnibusTheme {
        Column(Modifier.background(OmnibusTheme.palette.bg1).padding(16.dp)) {
            Placeholder(Modifier.size(120.dp, 28.dp))
        }
    }
}
