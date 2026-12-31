package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.cover.CoverSize
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.components.CoverIdentity
import com.omnibus.omnibus.ui.components.coverShadow

/** The most covers a fan holds. */
internal const val FAN_COVERS = 3

/**
 * Up to three covers, each [coverHeight] tall, overlapping and tilted like a hand of cards. Callers name what the fan is
 * of, so it is decorative to accessibility services.
 */
@Composable
internal fun CoverFan(covers: List<CoverIdentity>, coverHeight: Dp, modifier: Modifier = Modifier) {
    val shown = covers.take(FAN_COVERS)
    val step = coverHeight * FAN_STEP
    Box(modifier.width(coverHeight * FAN_COVER_WIDTH + step * (shown.size - 1).coerceAtLeast(0)).height(coverHeight).clearAndSetSemantics {}) {
        shown.forEachIndexed { index, identity ->
            BookCover(
                identity = identity,
                modifier = Modifier
                    .height(coverHeight)
                    .offset(x = step * index)
                    .rotate((index - (shown.size - 1) / 2f) * FAN_TILT_DEGREES)
                    .coverShadow(3.dp),
                size = CoverSize.Sm,
            )
        }
    }
}

private const val FAN_STEP = 0.3f
private const val FAN_COVER_WIDTH = 2f / 3f
private const val FAN_TILT_DEGREES = 6f
