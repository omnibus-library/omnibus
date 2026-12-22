package com.omnibus.omnibus.feature.home.widgets

import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoLabelStyle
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

/** What a widget is for, in a line, on the size sheet and Add a Widget. */
@StringRes
internal fun WidgetKind.description(): Int = when (this) {
    WidgetKind.CurrentRead -> R.string.home_widget_description_current_read
    WidgetKind.Clubs -> R.string.home_widget_description_clubs
    WidgetKind.Requests -> R.string.home_widget_description_requests
    WidgetKind.Wishlist -> R.string.home_widget_description_wishlist
    WidgetKind.Stats -> R.string.home_widget_description_stats
    WidgetKind.Library -> R.string.home_widget_description_library
    WidgetKind.Shelves -> R.string.home_widget_description_shelves
    WidgetKind.Series -> R.string.home_widget_description_series
    WidgetKind.Search -> R.string.home_widget_description_search
    WidgetKind.Scanner -> R.string.home_widget_description_scanner
}

/** What each size of a widget adds, in the order of its sizes, for the tiles of the size sheet. */
@ArrayRes
internal fun WidgetKind.captions(): Int = when (this) {
    WidgetKind.CurrentRead -> R.array.home_size_captions_current_read
    WidgetKind.Clubs -> R.array.home_size_captions_clubs
    WidgetKind.Requests -> R.array.home_size_captions_requests
    WidgetKind.Wishlist -> R.array.home_size_captions_wishlist
    WidgetKind.Stats -> R.array.home_size_captions_stats
    WidgetKind.Library -> R.array.home_size_captions_library
    WidgetKind.Shelves -> R.array.home_size_captions_shelves
    WidgetKind.Series -> R.array.home_size_captions_series
    WidgetKind.Search -> R.array.home_size_captions_search
    WidgetKind.Scanner -> R.array.home_size_captions_scanner
}

/** The icon a widget's header opens with, by kind. */
@DrawableRes
internal fun WidgetKind.icon(): Int = when (this) {
    WidgetKind.CurrentRead -> R.drawable.ic_category_ebooks
    WidgetKind.Clubs -> R.drawable.ic_widget_people
    WidgetKind.Requests -> R.drawable.ic_widget_download
    WidgetKind.Wishlist -> R.drawable.ic_widget_heart
    WidgetKind.Stats -> R.drawable.ic_widget_bars
    WidgetKind.Library -> R.drawable.ic_category_ebooks
    WidgetKind.Shelves -> R.drawable.ic_widget_shelf
    WidgetKind.Series -> R.drawable.ic_series_stack
    WidgetKind.Search -> R.drawable.ic_tab_search
    WidgetKind.Scanner -> R.drawable.ic_widget_scan
}

/** The corner radius of a widget's card. */
internal val WidgetCardRadius = 28.dp

/** The space between a widget card's edge and what it holds. */
internal val WidgetPadding = 14.dp

/** A card one row tall is compact when its cell is this short, as on a 360dp phone, and holds its content closer to its edge. */
private val CompactCardHeight = 110.dp

/** The padding the card a widget sits in gives it, which a short card narrows. */
internal val LocalWidgetPadding = compositionLocalOf { WidgetPadding }

/** This composable's padding is the one its card gives it. */
@Composable
internal fun Modifier.widgetPadding(): Modifier = padding(LocalWidgetPadding.current)

/** A header narrower than this draws its icon and name smaller, so a 1×1's name still fits beside its icon. */
private val CompactHeaderWidth = 84.dp

/**
 * The one line a widget shows when it has nothing to show, and where tapping it goes.
 *
 * @param eyebrow A mono eyebrow that stands in for the icon header, for a widget whose card has none.
 */
internal class WidgetNudge(@param:StringRes val text: Int, val onClick: () -> Unit, @param:StringRes val eyebrow: Int? = null)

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
    val card = if (drawsContent && ownCard) Modifier else Modifier.clip(RoundedCornerShape(WidgetCardRadius)).background(palette.bg2)
    BoxWithConstraints(modifier.fillMaxSize().then(card).testTag(widgetTag(kind))) {
        CompositionLocalProvider(LocalWidgetPadding provides if (maxHeight < CompactCardHeight) Spacing.md else WidgetPadding) {
            when {
                drawsContent -> content(loaded as T)

                loaded != null -> NudgeBody(kind, nudge)

                state is WidgetState.Failed -> RetryBody(kind, name, onRetry)

                else -> SkeletonBody(name, size)
            }
        }
    }
}

/**
 * A widget's header: its icon and name, then at the far end [label], a setting in mono capitals, or [count], a plain
 * figure. Tapping it opens the widget's area, unless [onClick] is null because the whole widget already does.
 */
@Composable
internal fun WidgetHeader(
    kind: WidgetKind,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    label: String? = null,
    count: String? = null,
) {
    val palette = OmnibusTheme.palette
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .testTag(headerTag(kind)),
    ) {
        val compact = maxWidth < CompactHeaderWidth
        Row(horizontalArrangement = Arrangement.spacedBy(if (compact) Spacing.xs else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(kind.icon()), contentDescription = null, tint = palette.accent, modifier = Modifier.size(if (compact) 16.dp else 18.dp))
            Text(
                text = stringResource(kind.title()),
                style = uiTextStyle(if (compact) 12 else 13, FontWeight.SemiBold, palette.ink0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (label != null) Text(text = label.uppercase(), style = monoLabelStyle(9.5.sp, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Text(text = count, style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A line of text a widget draws after its icon header or an eyebrow, for its empty and failed states. */
@Composable
private fun StateLine(text: AnnotatedString, modifier: Modifier = Modifier) {
    Text(text = text, style = uiTextStyle(13, FontWeight.Normal, OmnibusTheme.palette.ink1), modifier = modifier)
}

@Composable
private fun SkeletonBody(name: String, size: WidgetSize) {
    val loading = stringResource(R.string.home_widget_loading, name)
    Box(Modifier.fillMaxSize().widgetPadding().semantics { contentDescription = loading }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkeletonBlock(Modifier.width(80.dp).height(14.dp))
            SkeletonBlock(Modifier.fillMaxWidth().widthIn(max = 150.dp).height(18.dp))
            SkeletonBlock(Modifier.fillMaxWidth(0.66f).widthIn(max = 100.dp).height(12.dp))
        }
        if (size.columns > 1) SkeletonBlock(Modifier.align(Alignment.CenterEnd).size(width = 42.dp, height = 62.dp))
    }
}

@Composable
private fun SkeletonBlock(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(Radius.sm)).background(OmnibusTheme.palette.bg3))
}

@Composable
private fun RetryBody(kind: WidgetKind, name: String, onRetry: () -> Unit) {
    val palette = OmnibusTheme.palette
    val failed = stringResource(R.string.home_widget_retry_named, name)
    val message = buildAnnotatedString {
        append(stringResource(R.string.home_widget_couldnt_load))
        append(" ")
        withStyle(SpanStyle(color = palette.accentText, fontWeight = FontWeight.SemiBold)) { append(stringResource(R.string.home_widget_retry_action)) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .clickable(role = Role.Button, onClick = onRetry)
            .semantics { contentDescription = failed }
            .widgetPadding()
            .testTag(retryTag(kind)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WidgetHeader(kind, onClick = null)
        Box(Modifier.clearAndSetSemantics {}) { StateLine(message) }
    }
}

@Composable
private fun NudgeBody(kind: WidgetKind, nudge: WidgetNudge?) {
    val palette = OmnibusTheme.palette
    Column(
        Modifier
            .fillMaxSize()
            .then(if (nudge != null) Modifier.clickable(role = Role.Button, onClick = nudge.onClick) else Modifier)
            .widgetPadding()
            .testTag(nudgeTag(kind)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (nudge?.eyebrow != null) {
            Text(stringResource(nudge.eyebrow).uppercase(), style = monoLabelStyle(10.sp, palette.ink2))
        } else {
            WidgetHeader(kind, onClick = null)
        }
        if (nudge != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                StateLine(AnnotatedString(stringResource(nudge.text)), Modifier.weight(1f, fill = false))
                // The mark says tapping goes somewhere; it is not part of what the line reads.
                Text("›", style = uiTextStyle(13, FontWeight.Normal, palette.ink1), modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}
