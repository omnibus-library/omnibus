package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** How many books the reader wants and how many of those the library now holds. */
internal data class WishlistSummary(val wanted: Int, val arrived: Int)

internal fun wishlistSummary(books: List<WantedBook>): WishlistSummary =
    WishlistSummary(wanted = books.size, arrived = books.count { it.arrived })

/**
 * Wishlist: how many books the reader wants. The 1×1 is a fan of wanted covers beside the count, and wider sizes a row of
 * wanted covers, each marked once the library holds it. Tapping the header opens the wishlist.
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
    val count = pluralStringResource(R.plurals.home_library_books, summary.wanted, summary.wanted.toString())
    Column(Modifier.fillMaxSize().padding(WidgetPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (size == WidgetSize.OneByOne) {
            WidgetHeader(WidgetKind.Wishlist, onClick = intents.onOpenWishlist)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = intents.onOpenWishlist),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverFan(books.map { it.book.coverIdentity() }, coverHeight = 43.dp)
                Column {
                    Text(summary.wanted.toString(), style = displayTextStyle(26, palette.ink0, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                    Text(
                        text = pluralStringResource(R.plurals.home_library_unit, summary.wanted),
                        style = uiTextStyle(10, FontWeight.Normal, palette.ink2),
                    )
                }
            }
            return@Column
        }
        val tall = size.rows > 1
        WidgetHeader(WidgetKind.Wishlist, onClick = intents.onOpenWishlist, count = count.takeIf { !tall })
        if (tall) Text(count, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1)
        val covers = if (tall) (if (size.columns == 2) 3 else 5) else (if (size.columns == 2) 4 else 6)
        CoverRow(books.take(covers), coverWidth = if (tall) 52.dp else 38.dp, intents)
    }
}

/** One row of wanted covers at a fixed width, each with a green dot overhanging its top right once the library holds it. */
@Composable
private fun CoverRow(books: List<WantedBook>, coverWidth: Dp, intents: HomeIntents) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        books.forEach { wanted ->
            val title = wanted.book.displayTitle
            val arrived = stringResource(R.string.home_wishlist_arrived)
            Box(
                Modifier
                    .width(coverWidth)
                    .clickable(role = Role.Button) { intents.onOpenBook(wanted.book.uuid) }
                    .semantics { contentDescription = if (wanted.arrived) "$title, $arrived" else title },
            ) {
                BookCover(identity = wanted.book.coverIdentity(), modifier = Modifier.width(coverWidth).coverShadow(2.dp))
                if (wanted.arrived) ArrivedMark(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp))
            }
        }
    }
}

/** The test tag of the mark on a cover the library now holds. */
internal const val ARRIVED_MARK_TAG = "home-wishlist-arrived-mark"

/** The mark on a cover the library now holds: a green dot. Its words ride on the cover's own node. */
@Composable
private fun ArrivedMark(modifier: Modifier = Modifier) {
    Box(modifier.size(14.dp).clip(CircleShape).background(OmnibusTheme.palette.ok).testTag(ARRIVED_MARK_TAG))
}
