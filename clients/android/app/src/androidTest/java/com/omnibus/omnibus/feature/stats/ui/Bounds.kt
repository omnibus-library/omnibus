package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect

/** Where the node tagged [tag] is, in the root's coordinates: its own place, not clipped to what a scroller shows. */
internal fun ComposeContentTestRule.boundsOf(tag: String): DpRect = with(onNodeWithTag(tag).fetchSemanticsNode()) {
    with(density) {
        DpRect(
            left = positionInRoot.x.toDp(),
            top = positionInRoot.y.toDp(),
            right = (positionInRoot.x + size.width).toDp(),
            bottom = (positionInRoot.y + size.height).toDp(),
        )
    }
}
