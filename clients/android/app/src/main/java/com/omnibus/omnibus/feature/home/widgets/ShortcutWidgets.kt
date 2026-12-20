package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The Search widget's visible label, which its tap target describes instead. */
internal const val SEARCH_LABEL_TAG = "home-widget-search-label"

/**
 * Search: a search field that opens the Search tab with the field focused. The 1×1 is only the icon. It has no feed, so
 * it is always ready.
 */
@Composable
internal fun SearchWidget(item: HomeItem, intents: HomeIntents, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val label = stringResource(R.string.search_field_label)
    WidgetFrame(WidgetKind.Search, item.size, WidgetState.Loaded(Unit), onRetry = {}, modifier = modifier) {
        Row(
            Modifier
                .fillMaxSize()
                .clickable(role = Role.Button, onClick = intents.onOpenSearch)
                .semantics { contentDescription = label }
                .padding(horizontal = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(10.dp, if (item.size == WidgetSize.OneByOne) Alignment.CenterHorizontally else Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_tab_search), contentDescription = null, tint = palette.ink2, modifier = Modifier.size(20.dp))
            if (item.size != WidgetSize.OneByOne) {
                Text(label, style = uiTextStyle(15, FontWeight.Normal, palette.ink2), modifier = Modifier.clearAndSetSemantics { testTag = SEARCH_LABEL_TAG })
            }
        }
    }
}

/**
 * Scanner: one line saying what it does and a round scan button, which opens the scanner. The 1×1 is only the button. It
 * has no feed, so it is always ready.
 */
@Composable
internal fun ScannerWidget(item: HomeItem, intents: HomeIntents, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val button = stringResource(R.string.home_scanner_button)
    WidgetFrame(WidgetKind.Scanner, item.size, WidgetState.Loaded(Unit), onRetry = {}, modifier = modifier) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md, if (item.size == WidgetSize.OneByOne) Alignment.CenterHorizontally else Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.size != WidgetSize.OneByOne) {
                Text(
                    text = stringResource(R.string.home_scanner_line),
                    style = uiTextStyle(13, FontWeight.Medium, palette.ink2),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
            }
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .clickable(role = Role.Button, onClick = intents.onOpenScanner)
                    .semantics { contentDescription = button },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_add_books_scan), contentDescription = null, tint = palette.accentInk, modifier = Modifier.size(22.dp))
            }
        }
    }
}
