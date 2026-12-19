package com.omnibus.omnibus.feature.home.widgets

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The test tag of a widget's frame, by kind. */
internal fun widgetTag(kind: WidgetKind): String = "home-widget-${kind.key}"

/** The widget's name, as its header and its accessibility label read it. */
@StringRes
internal fun WidgetKind.title(): Int = when (this) {
    WidgetKind.CurrentRead -> R.string.home_widget_current_read
    WidgetKind.Clubs -> R.string.home_widget_clubs
    WidgetKind.Requests -> R.string.home_widget_requests
    WidgetKind.Wishlist -> R.string.home_widget_wishlist
    WidgetKind.Stats -> R.string.home_widget_stats
    WidgetKind.Library -> R.string.home_widget_library
    WidgetKind.Shelves -> R.string.home_widget_shelves
    WidgetKind.Series -> R.string.home_widget_series
    WidgetKind.Search -> R.string.home_widget_search
    WidgetKind.Scanner -> R.string.home_widget_scanner
}

/**
 * The card every widget sits in. For now it draws only the loading state: the widget's name over a skeleton as tall as
 * its own size. The cell it fills is sized by the grid.
 */
@Composable
internal fun WidgetFrame(kind: WidgetKind, size: WidgetSize, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val name = stringResource(kind.title())
    val loading = stringResource(R.string.home_widget_loading, name)
    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(Radius.lg))
            .background(palette.bg2)
            .border(0.5.dp, palette.line2, RoundedCornerShape(Radius.lg))
            .padding(Spacing.md)
            .semantics { contentDescription = loading }
            .testTag(widgetTag(kind)),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (size != WidgetSize.OneByOne) {
            Text(name, style = uiTextStyle(13, FontWeight.Medium, palette.ink2))
        }
        SkeletonBar(widthFraction = 1f)
        if (size.rows > 1 || size.columns > 1) SkeletonBar(widthFraction = 0.6f)
    }
}

@Composable
private fun SkeletonBar(widthFraction: Float) {
    Box(
        Modifier
            .fillMaxWidth(widthFraction)
            .height(10.dp)
            .clip(RoundedCornerShape(Radius.sm))
            .background(OmnibusTheme.palette.line),
    )
}
