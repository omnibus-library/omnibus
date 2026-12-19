package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.omnibus.omnibus.data.home.HomeItem

/** Draws [item]'s widget, filling the cell the grid gives it. */
@Composable
internal fun HomeWidget(item: HomeItem, modifier: Modifier = Modifier) {
    WidgetFrame(item.kind, item.size, modifier)
}
