package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.wishlist.WantedBook
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.components.coverShadow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** How many books the reader wants and how many of those the library now holds. */
internal data class WishlistSummary(val wanted: Int, val arrived: Int)

internal fun wishlistSummary(books: List<WantedBook>): WishlistSummary =
    WishlistSummary(wanted = books.size, arrived = books.count { it.arrived })

/**
 * Wishlist: how many books the reader wants. The 1×1 is a fan of three wanted covers beside the count, and wider sizes a
 * row of wanted covers, each marked once the library holds it. Tapping the header opens the wishlist.
 */
@Composable
internal fun WishlistWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    WidgetFrame(
        kind = WidgetKind.Wishlist,
        size = item.size,
        state = state.map { (it as WidgetData.Wishlist).books },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_wishlist_empty, intents.onOpenWishlist),
        isEmpty = { it.isEmpty() },
    ) { books -> WishlistContent(item.size, books, intents) }
}

@Composable
private fun WishlistContent(size: WidgetSize, books: List<WantedBook>, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val summary = remember(books) { wishlistSummary(books) }
    if (size == WidgetSize.OneByOne) {
        Column(
            Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenWishlist).padding(Spacing.md),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            CoverFan(books.map { it.book.coverIdentity() }, coverHeight = 42.dp)
            Column {
                Text(summary.wanted.toString(), style = displayTextStyle(22, palette.ink0))
                Text(stringResource(R.string.home_wishlist_wanted), style = uiTextStyle(11, FontWeight.Normal, palette.ink2))
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WidgetHeader(WidgetKind.Wishlist, intents.onOpenWishlist)
        Text(
            text = stringResource(R.string.home_wishlist_summary, summary.wanted, summary.arrived),
            style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
            maxLines = 1,
        )
        CoverRow(books.take(if (size.columns == 2) 4 else 6), intents, Modifier.weight(1f))
    }
}

/** One row of wanted covers, as tall as the space allows and no wider than a column, each marked when it has arrived. */
@Composable
private fun CoverRow(books: List<WantedBook>, intents: HomeIntents, modifier: Modifier = Modifier) {
    val columns = books.size.coerceAtLeast(1)
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds()) {
        val gap = 6.dp
        val width = minOf((maxWidth - gap * (columns - 1)) / columns, maxHeight * (2f / 3f))
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            books.forEach { wanted ->
                val title = wanted.book.displayTitle
                val arrived = stringResource(R.string.home_wishlist_arrived)
                Box(
                    Modifier
                        .width(width)
                        .clickable { intents.onOpenBook(wanted.book.uuid) }
                        .semantics {
                            contentDescription = if (wanted.arrived) "$title, $arrived" else title
                            role = Role.Button
                        },
                ) {
                    BookCover(identity = wanted.book.coverIdentity(), modifier = Modifier.width(width).coverShadow(2.dp))
                    if (wanted.arrived) ArrivedMark(Modifier.align(Alignment.TopEnd).padding(3.dp))
                }
            }
        }
    }
}

/** The mark on a cover the library now holds. Its words ride on the cover's own node, so it is silent. */
@Composable
private fun ArrivedMark(modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Box(
        modifier.size(14.dp).clip(CircleShape).background(palette.ok).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = palette.accentInk, modifier = Modifier.size(9.dp))
    }
}
