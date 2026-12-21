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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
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
import com.omnibus.omnibus.ui.theme.Spacing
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
    val count = pluralStringResource(R.plurals.home_shelves_count, previews.size, previews.size)
    if (size == WidgetSize.OneByOne) {
        BoxWithConstraints(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenShelves).widgetPadding()) {
            val line = with(LocalDensity.current) { 12.sp.toDp() } * 1.4f
            // The spines are as tall as what the header and the count leave, up to their full height.
            val spines = (maxHeight - HeaderHeight - line - Spacing.sm * 2).coerceIn(0.dp, SPINES_HEIGHT)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                WidgetHeader(WidgetKind.Shelves, onClick = null)
                Spines(previews, spines)
                Text(count, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    val picks = shelvesPick(previews, size)
    val tall = size.rows > 1
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().widgetPadding()) {
        val room = maxHeight - HeaderHeight - Spacing.sm
        val width = maxWidth
        // Two lines of text under a fan in a tall card, one line with the count beside the name in a one-row card.
        val textHeight = with(LocalDensity.current) { 10.5.sp.toDp() } * (if (tall) 2.8f else 1.4f) + Spacing.xs
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            WidgetHeader(WidgetKind.Shelves, intents.onOpenShelves, count = count)
            when {
                !tall -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val fan = minOf(40.dp, room - textHeight, fanFor(width / picks.size.coerceAtLeast(1)))
                    picks.forEach { ShelfTile(it, coverHeight = fan, stacked = false, intents, Modifier.weight(1f)) }
                }

                size == WidgetSize.TwoByTwo -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val fan = minOf(70.dp, room - textHeight, fanFor(width / picks.size.coerceAtLeast(1)))
                    picks.forEach { ShelfTile(it, coverHeight = fan, stacked = true, intents, Modifier.weight(1f)) }
                }

                else -> {
                    val tile = (room - Spacing.sm) / 2
                    val fan = minOf(60.dp, tile - textHeight, fanFor(width / 2))
                    picks.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            pair.forEach { ShelfTile(it, coverHeight = fan, stacked = true, intents, Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

private val HeaderHeight = 18.dp
private val SPINES_HEIGHT = 42.dp

/** The tallest cover whose fan, tilted covers included, stays inside a tile [width] wide. */
private fun fanFor(width: Dp): Dp = width / 1.6f

/** A stack of up to six spines, one for each shelf, each in the tone of its first cover and no taller than [height]. */
@Composable
private fun Spines(previews: List<ShelfPreview>, height: Dp) {
    val palette = OmnibusTheme.palette
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.clearAndSetSemantics {}) {
        previews.take(SPINES).forEachIndexed { index, preview ->
            Box(
                Modifier
                    .size(width = SPINE_WIDTHS[index % SPINE_WIDTHS.size], height = height * (SPINE_HEIGHTS[index % SPINE_HEIGHTS.size] / SPINES_HEIGHT))
                    .clip(RoundedCornerShape(2.dp))
                    .background(spineColor(preview, palette.ink3)),
            )
        }
    }
}

/** The colour of [preview]'s spine, or [fallback] when the shelf has no covers. */
internal fun spineColor(preview: ShelfPreview, fallback: Color): Color {
    // A preview holds only uuids, so a book's hue is seeded from its uuid where a cover's is from its title.
    val tone = preview.coverUuids.firstOrNull()?.let { CoverIdentity(uuid = it, title = it, hasCover = true).tone }
    return tone?.let { Oklch(0.7, it.c * 0.9, it.h).toColor() } ?: fallback
}

private const val SPINES = 6
private val SPINE_WIDTHS = listOf(9.dp, 8.dp, 10.dp, 7.dp, 9.dp, 8.dp)
private val SPINE_HEIGHTS = listOf(40.dp, 36.dp, 42.dp, 38.dp, 41.dp, 37.dp)

/**
 * One shelf: a fan of its covers over its name, centred, and its book count, under the name when [stacked] and beside it when
 * the card has only the one row.
 */
@Composable
private fun ShelfTile(preview: ShelfPreview, coverHeight: Dp, stacked: Boolean, intents: HomeIntents, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val fan = preview.coverUuids.map { CoverIdentity(uuid = it, title = "", hasCover = true) }
    val books = preview.shelf.bookCount.toInt()
    Column(
        modifier.clickable(role = Role.Button) { intents.onOpenShelf(preview.shelf.id) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CoverFan(fan, coverHeight = coverHeight.coerceAtLeast(MinFanHeight))
        if (stacked) {
            ShelfName(preview.shelf.name)
            Text(
                text = pluralStringResource(R.plurals.library_shelves_book_count, books, books),
                style = uiTextStyle(10.sp, FontWeight.Normal, palette.ink2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Row(horizontalArrangement = Arrangement.Center) {
                ShelfName(preview.shelf.name, Modifier.weight(1f, fill = false))
                Text(" · $books", style = uiTextStyle(10.sp, FontWeight.Normal, palette.ink2), maxLines = 1)
            }
        }
    }
}

private val MinFanHeight = 24.dp

@Composable
private fun ShelfName(name: String, modifier: Modifier = Modifier) {
    Text(
        text = name,
        style = uiTextStyle(10.5.sp, FontWeight.SemiBold, OmnibusTheme.palette.ink0),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
