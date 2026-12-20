package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The test tag of the placeholder in the Search widget's field, which only the wider sizes draw. */
internal const val SEARCH_PLACEHOLDER_TAG = "home-widget-search-placeholder"

/** The test tag of the name a 1×1 Search or Scanner draws under its icon, which the whole widget's description stands in for. */
internal const val SHORTCUT_NAME_TAG = "home-widget-shortcut-name"

/**
 * Search: at 1×1 a search icon over its name, and from 2×1 a search field that opens the Search tab with its field focused.
 * It has no feed, so it is always ready.
 */
@Composable
internal fun SearchWidget(item: HomeItem, intents: HomeIntents, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val label = stringResource(R.string.search_field_label)
    WidgetFrame(WidgetKind.Search, item.size, WidgetState.Loaded(Unit), onRetry = {}, modifier = modifier) {
        val open = Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenSearch).semantics { contentDescription = label }
        if (item.size == WidgetSize.OneByOne) {
            Column(open.widgetPadding(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_tab_search), contentDescription = null, tint = palette.accent, modifier = Modifier.size(ShortcutIconSize))
                Text(stringResource(R.string.home_widget_search), style = uiTextStyle(13, FontWeight.SemiBold, palette.ink0), modifier = Modifier.clearAndSetSemantics { testTag = SHORTCUT_NAME_TAG })
            }
        } else {
            Box(open.widgetPadding(), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.fillMaxWidth().height(SearchFieldHeight).clip(CircleShape).background(palette.bg3).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_tab_search), contentDescription = null, tint = palette.ink2, modifier = Modifier.size(20.dp))
                    Text(
                        text = stringResource(R.string.home_search_placeholder),
                        style = uiTextStyle(14, FontWeight.Normal, palette.ink2),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics { testTag = SEARCH_PLACEHOLDER_TAG },
                    )
                }
            }
        }
    }
}

private val ShortcutIconSize = 30.dp
private val SearchFieldHeight = 44.dp

/**
 * Scanner: at 1×1 a scan icon over its name, and from 2×1 a header, a line saying what it does and a round scan button,
 * which opens the scanner. It has no feed, so it is always ready.
 */
@Composable
internal fun ScannerWidget(item: HomeItem, intents: HomeIntents, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val button = stringResource(R.string.home_scanner_button)
    WidgetFrame(WidgetKind.Scanner, item.size, WidgetState.Loaded(Unit), onRetry = {}, modifier = modifier) {
        if (item.size == WidgetSize.OneByOne) {
            Column(
                Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenScanner).semantics { contentDescription = button }.widgetPadding(),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(R.drawable.ic_add_books_scan), contentDescription = null, tint = palette.accent, modifier = Modifier.size(ShortcutIconSize))
                Text(stringResource(R.string.home_widget_scanner), style = uiTextStyle(13, FontWeight.SemiBold, palette.ink0), modifier = Modifier.clearAndSetSemantics { testTag = SHORTCUT_NAME_TAG })
            }
            return@WidgetFrame
        }
        Column(Modifier.fillMaxSize().widgetPadding(), verticalArrangement = Arrangement.SpaceBetween) {
            WidgetHeader(WidgetKind.Scanner, onClick = null)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = stringResource(R.string.home_scanner_line),
                    style = uiTextStyle(12.5.sp, FontWeight.Normal, palette.ink1),
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable(role = Role.Button, onClick = intents.onOpenScanner)
                        .semantics { contentDescription = button },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_add_books_scan), contentDescription = null, tint = palette.accentInk, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}
