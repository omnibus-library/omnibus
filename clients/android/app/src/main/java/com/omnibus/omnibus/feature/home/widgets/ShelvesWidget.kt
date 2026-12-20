package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.ui.components.CoverIdentity
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Oklch
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** How many shelves a Shelves widget of [size] has room for. A 1×1 shows only how many there are. */
private fun shelfRoom(size: WidgetSize): Int = when (size) {
    WidgetSize.OneByOne -> 0
    WidgetSize.TwoByOne -> 1
    WidgetSize.ThreeByOne -> 3
    WidgetSize.TwoByTwo -> 2
    WidgetSize.ThreeByTwo -> 4
}

/**
 * The shelves a widget of [size] shows: the favorites first, then the rest, each in the server's order, as many as fit.
 */
internal fun shelvesPick(previews: List<ShelfPreview>, size: WidgetSize): List<ShelfPreview> =
    // shortcut: "then the most recently updated" needs an updated_at the shelf list doesn't carry; upgrade when the server sends one.
    (previews.filter { it.shelf.favorite } + previews.filterNot { it.shelf.favorite }).take(shelfRoom(size))

/**
 * Shelves: the reader's favorite shelves first, each a fan of its covers over its name and count. The 1×1 is a stack of
 * spines and how many shelves there are, and the header says how many from 2×1. Tapping the header opens the shelves,
 * and a shelf opens that shelf.
 */
@Composable
internal fun ShelvesWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    WidgetFrame(
        kind = WidgetKind.Shelves,
        size = item.size,
        state = state.map { (it as WidgetData.Shelves).previews },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_shelves_empty, intents.onOpenShelves),
        isEmpty = { it.isEmpty() },
    ) { previews -> ShelvesContent(item.size, previews, intents) }
}

@Composable
private fun ShelvesContent(size: WidgetSize, previews: List<ShelfPreview>, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val count = "${previews.size} " + pluralStringResource(R.plurals.home_shelves_unit, previews.size)
    if (size == WidgetSize.OneByOne) {
        Column(
            Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenShelves).padding(WidgetPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WidgetHeader(WidgetKind.Shelves, onClick = null)
            Spines(previews)
            Text(count, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1)
        }
        return
    }
    val picks = shelvesPick(previews, size)
    val tall = size.rows > 1
    // A one-row card gives its tiles the room under its header to the card's edge, so a fan, a name and a count all fit.
    Column(
        Modifier.fillMaxSize().clipToBounds().padding(start = WidgetPadding, end = WidgetPadding, top = WidgetPadding, bottom = if (tall) WidgetPadding else 4.dp),
        verticalArrangement = Arrangement.spacedBy(if (tall) 8.dp else 4.dp),
    ) {
        WidgetHeader(WidgetKind.Shelves, intents.onOpenShelves, count = count)
        when {
            !tall -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                picks.forEach { ShelfTile(it, coverHeight = 40.dp, intents) }
            }

            size == WidgetSize.TwoByTwo -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                picks.forEach { ShelfTile(it, coverHeight = 70.dp, intents) }
            }

            else -> picks.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    pair.forEach { ShelfTile(it, coverHeight = 54.dp, intents) }
                }
            }
        }
    }
}

/** A stack of up to six spines, one for each shelf, each in the tone of its first cover. */
@Composable
private fun Spines(previews: List<ShelfPreview>) {
    val palette = OmnibusTheme.palette
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.clearAndSetSemantics {}) {
        previews.take(SPINES).forEachIndexed { index, preview ->
            val tone = preview.coverUuids.firstOrNull()?.let { CoverIdentity(uuid = it, title = "", hasCover = true).tone }
            val color = tone?.let { Oklch(0.7, it.c * 0.9, it.h).toColor() } ?: palette.ink3
            Box(Modifier.size(width = SPINE_WIDTHS[index % SPINE_WIDTHS.size], height = SPINE_HEIGHTS[index % SPINE_HEIGHTS.size]).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

private const val SPINES = 6
private val SPINE_WIDTHS = listOf(9.dp, 8.dp, 10.dp, 7.dp, 9.dp, 8.dp)
private val SPINE_HEIGHTS = listOf(40.dp, 36.dp, 42.dp, 38.dp, 41.dp, 37.dp)

/** One shelf: a fan of its covers over its name, centred, and under that how many books it holds. */
@Composable
private fun ShelfTile(preview: ShelfPreview, coverHeight: Dp, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val fan = preview.coverUuids.map { CoverIdentity(uuid = it, title = "", hasCover = true) }
    Column(
        Modifier.clickable(role = Role.Button) { intents.onOpenShelf(preview.shelf.id) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CoverFan(fan, coverHeight = coverHeight)
        Text(
            text = preview.shelf.name,
            style = uiTextStyle(10.5.sp, FontWeight.SemiBold, palette.ink0),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = ShelfNameWidth),
        )
        Text(
            text = pluralStringResource(R.plurals.library_shelves_book_count, preview.shelf.bookCount.toInt(), preview.shelf.bookCount.toInt()),
            style = uiTextStyle(10.sp, FontWeight.Normal, palette.ink2),
            maxLines = 1,
        )
    }
}

private val ShelfNameWidth = 100.dp
