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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    if (size == WidgetSize.OneByOne) {
        BoxWithConstraints(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenWishlist).widgetPadding()) {
            // The fan takes the width the count leaves it, and the count drops its word where there is no room for it.
            val roomy = maxWidth >= RoomyWidth
            val countWidth = if (roomy) 28.dp else 22.dp
            val fan = minOf(FAN_HEIGHT, maxHeight - HeaderHeight - Spacing.sm, (maxWidth - countWidth - Spacing.xs) / FAN_ASPECT)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                WidgetHeader(WidgetKind.Wishlist, onClick = null)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverFan(books.map { it.book.coverIdentity() }, coverHeight = fan)
                    Column {
                        Text(summary.wanted.toString(), style = displayTextStyle(if (roomy) 26 else 22, palette.ink0, FontWeight.SemiBold), maxLines = 1)
                        if (roomy) {
                            Text(
                                text = pluralStringResource(R.plurals.home_library_unit, summary.wanted),
                                style = uiTextStyle(10, FontWeight.Normal, palette.ink2),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        return
    }
    val tall = size.rows > 1
    BoxWithConstraints(Modifier.fillMaxSize().widgetPadding()) {
        val width = maxWidth
        val line = if (tall) with(LocalDensity.current) { 12.sp.toDp() } * 1.4f + Spacing.sm else 0.dp
        val room = maxHeight - HeaderHeight - Spacing.sm - line
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            WidgetHeader(WidgetKind.Wishlist, onClick = intents.onOpenWishlist, count = count.takeIf { !tall })
            if (tall) Text(count, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val covers = if (tall) (if (size.columns == 2) 3 else 5) else (if (size.columns == 2) 4 else 6)
            // Covers are as wide as their height and the row's width allow, so none is cut off on a narrow phone.
            val coverWidth = minOf(if (tall) 52.dp else 38.dp, room * 2 / 3, (width - CoverGap * (covers - 1)) / covers)
            CoverRow(books.take(covers), coverWidth, intents)
        }
    }
}

private val HeaderHeight = 18.dp
private val RoomyWidth = 80.dp
private val CoverGap = 10.dp
private val FAN_HEIGHT = 43.dp

/** The width of a fan over its cover's height: a cover, and the two steps that fan the others out from it. */
private const val FAN_ASPECT = 1.267f

/** One row of wanted covers at a fixed width, each with a green dot overhanging its top right once the library holds it. */
@Composable
private fun CoverRow(books: List<WantedBook>, coverWidth: Dp, intents: HomeIntents) {
    Row(horizontalArrangement = Arrangement.spacedBy(CoverGap)) {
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
                if (wanted.arrived) ArrivedMark(Modifier.align(Alignment.TopEnd).offset(x = Spacing.xs, y = -Spacing.xs))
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
