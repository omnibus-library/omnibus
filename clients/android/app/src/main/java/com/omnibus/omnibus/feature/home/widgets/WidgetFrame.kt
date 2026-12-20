package com.omnibus.omnibus.feature.home.widgets

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The test tag of a widget's frame, by kind. */
internal fun widgetTag(kind: WidgetKind): String = "home-widget-${kind.key}"

/** The test tag of a widget's "Couldn't load · Retry" line, by kind. */
internal fun retryTag(kind: WidgetKind): String = "home-widget-retry-${kind.key}"

/** The test tag of a widget's empty nudge, by kind. */
internal fun nudgeTag(kind: WidgetKind): String = "home-widget-nudge-${kind.key}"

/** The test tag of a widget's header, by kind. */
internal fun headerTag(kind: WidgetKind): String = "home-widget-header-${kind.key}"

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

/** The one line a widget shows when it has nothing to show, and where tapping it goes. */
internal class WidgetNudge(@param:StringRes val text: Int, val onClick: () -> Unit)

/**
 * The card every widget sits in, and the one place a widget's states are drawn: a skeleton as tall as its size while
 * [state] loads, "Couldn't load · Retry" when it failed with nothing to show, [nudge] when the loaded data
 * [isEmpty], and [content] otherwise. One widget's state never reaches another, since each has its own frame.
 *
 * @param ownCard True when [content] draws its own card, so a widget with data gets no frame behind it.
 */
@Composable
internal fun <T> WidgetFrame(
    kind: WidgetKind,
    size: WidgetSize,
    state: WidgetState<T>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    nudge: WidgetNudge? = null,
    isEmpty: (T) -> Boolean = { false },
    ownCard: Boolean = false,
    content: @Composable (T) -> Unit,
) {
    val palette = OmnibusTheme.palette
    val name = stringResource(kind.title())
    val loaded = (state as? WidgetState.Loaded)?.value
    val drawsContent = loaded != null && !isEmpty(loaded)
    val shape = RoundedCornerShape(Radius.lg)
    val card = if (drawsContent && ownCard) {
        Modifier
    } else {
        Modifier.clip(shape).background(palette.bg2).border(0.5.dp, palette.line2, shape)
    }
    Box(modifier.fillMaxSize().then(card).testTag(widgetTag(kind))) {
        when {
            drawsContent -> content(loaded as T)

            loaded != null -> NudgeBody(kind, nudge)

            state is WidgetState.Failed -> RetryBody(kind, name, onRetry)

            else -> SkeletonBody(name, size)
        }
    }
}

/**
 * A widget's header: its name, and [trailing] at the far end when it has a setting to show. Tapping it opens the widget's
 * area, unless [onClick] is null because the whole widget already does.
 */
@Composable
internal fun WidgetHeader(kind: WidgetKind, onClick: (() -> Unit)?, modifier: Modifier = Modifier, trailing: String? = null) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .testTag(headerTag(kind)),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(kind.title()),
            style = uiTextStyle(13, FontWeight.Medium, palette.ink2),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) Text(text = trailing, style = uiTextStyle(12, FontWeight.Normal, palette.ink3), maxLines = 1)
    }
}

@Composable
private fun SkeletonBody(name: String, size: WidgetSize) {
    val palette = OmnibusTheme.palette
    val loading = stringResource(R.string.home_widget_loading, name)
    Column(
        modifier = Modifier.fillMaxSize().padding(Spacing.md).semantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (size != WidgetSize.OneByOne) Text(name, style = uiTextStyle(13, FontWeight.Medium, palette.ink2))
        SkeletonBar(widthFraction = 1f)
        if (size != WidgetSize.OneByOne) SkeletonBar(widthFraction = 0.6f)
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

@Composable
private fun RetryBody(kind: WidgetKind, name: String, onRetry: () -> Unit) {
    val failed = stringResource(R.string.home_widget_retry_named, name)
    Box(
        Modifier
            .fillMaxSize()
            .clickable(role = Role.Button, onClick = onRetry)
            .semantics { contentDescription = failed }
            .padding(Spacing.md)
            .testTag(retryTag(kind)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.home_widget_retry),
            style = uiTextStyle(13, FontWeight.Medium, OmnibusTheme.palette.ink2),
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun NudgeBody(kind: WidgetKind, nudge: WidgetNudge?) {
    Box(
        Modifier
            .fillMaxSize()
            .then(if (nudge != null) Modifier.clickable(role = Role.Button, onClick = nudge.onClick) else Modifier)
            .padding(Spacing.md)
            .testTag(nudgeTag(kind)),
        contentAlignment = Alignment.Center,
    ) {
        if (nudge != null) {
            Text(
                text = stringResource(nudge.text),
                style = uiTextStyle(13, FontWeight.Medium, OmnibusTheme.palette.ink2),
            )
        }
    }
}
