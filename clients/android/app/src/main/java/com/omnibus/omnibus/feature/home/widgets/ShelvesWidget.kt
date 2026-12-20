package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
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
 * Shelves: the reader's favorite shelves first, each with its name, its count and a fan of its covers. The 1×1 shows how
 * many shelves there are. Tapping the header opens the shelves, and a shelf opens that shelf.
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
    if (size == WidgetSize.OneByOne) {
        Column(
            Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenShelves).padding(Spacing.md),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(previews.size.toString(), style = displayTextStyle(26, palette.ink0))
            Text(
                text = pluralStringResource(R.plurals.home_shelves_unit, previews.size),
                style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
            )
        }
        return
    }
    val picks = shelvesPick(previews, size)
    Column(Modifier.fillMaxSize().clipToBounds().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WidgetHeader(WidgetKind.Shelves, intents.onOpenShelves)
        when {
            size.rows == 1 && size.columns == 3 -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                picks.forEach { ShelfCell(it, stacked = true, intents, Modifier.weight(1f)) }
            }

            size == WidgetSize.ThreeByTwo -> picks.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    pair.forEach { ShelfCell(it, stacked = true, intents, Modifier.weight(1f)) }
                }
            }

            else -> picks.forEach { ShelfCell(it, stacked = false, intents, Modifier.fillMaxWidth()) }
        }
    }
}

/** One shelf: a fan of its covers beside, or above, its name and count. */
@Composable
private fun ShelfCell(preview: ShelfPreview, stacked: Boolean, intents: HomeIntents, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val fan = preview.coverUuids.map { CoverIdentity(uuid = it, title = "", hasCover = true) }
    val text: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = preview.shelf.name,
                style = uiTextStyle(13, FontWeight.SemiBold, palette.ink0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pluralStringResource(R.plurals.library_shelves_book_count, preview.shelf.bookCount.toInt(), preview.shelf.bookCount.toInt()),
                style = uiTextStyle(11, FontWeight.Normal, palette.ink3),
                maxLines = 1,
            )
        }
    }
    val click = modifier.clickable(role = Role.Button) { intents.onOpenShelf(preview.shelf.id) }
    if (stacked) {
        Column(click, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CoverFan(fan, coverHeight = 36.dp)
            text()
        }
    } else {
        Row(click, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            CoverFan(fan, coverHeight = 40.dp)
            text()
        }
    }
}
