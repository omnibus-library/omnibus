package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** What the control on a series row says: Start for a next book with no position, Resume for one with a position. */
internal enum class SeriesControl { Start, Resume }

/**
 * One series, as its row shows it.
 *
 * @property segments One per book in reading order, true for a book the reader has finished.
 * @property nextBook The book the control opens, or null when the series doesn't hold it.
 */
internal data class SeriesRow(
    val id: Long,
    val name: String,
    val nextNumber: String,
    val nextTitle: String,
    val segments: List<Boolean>,
    val control: SeriesControl,
    val nextBook: Book?,
)

internal fun seriesRow(series: SeriesProgress): SeriesRow {
    val index = series.books.indexOfFirst { it.uuid == series.nextBookUuid }
    val next = series.books.getOrNull(index)
    return SeriesRow(
        id = series.id,
        name = series.name,
        nextNumber = next?.seriesIndex?.takeIf { it.isNotBlank() } ?: (index + 1).toString(),
        nextTitle = next?.displayTitle.orEmpty(),
        segments = series.books.map { it.uuid in series.read },
        control = if (series.nextBookUuid in series.started) SeriesControl.Resume else SeriesControl.Start,
        nextBook = next,
    )
}

/** Where the Start or Resume control sends the reader: the reader for an ebook, else the player for an audiobook, else the book's page. */
internal enum class SeriesOpen { Reader, Player, BookDetail }

internal fun seriesOpenFor(book: Book): SeriesOpen = when {
    book.hasEbook -> SeriesOpen.Reader
    book.hasAudiobook -> SeriesOpen.Player
    else -> SeriesOpen.BookDetail
}

/** How many series a widget of [size] lists: one up to 3×1, two with a second row. */
internal fun seriesRowCount(size: WidgetSize): Int = if (size.rows > 1) 2 else 1

/** Whether a widget of [size] has room for the Start or Resume control on each row. */
internal fun showsSeriesControl(size: WidgetSize): Boolean = size.columns == 3

/**
 * Series: the series the reader is partway through, each with its name, the next book, a segment per book and, from 3×1,
 * a control to start or resume that book. Tapping a row opens the series, and the header opens the series list.
 */
@Composable
internal fun SeriesWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    WidgetFrame(
        kind = WidgetKind.Series,
        size = item.size,
        state = state.map { (it as WidgetData.Series).series },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_series_empty, intents.onOpenSeriesList),
        isEmpty = { it.isEmpty() },
    ) { series -> SeriesContent(item.size, series.take(seriesRowCount(item.size)).map(::seriesRow), intents) }
}

@Composable
private fun SeriesContent(size: WidgetSize, rows: List<SeriesRow>, intents: HomeIntents) {
    Column(Modifier.fillMaxSize().clipToBounds().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (size != WidgetSize.OneByOne) WidgetHeader(WidgetKind.Series, intents.onOpenSeriesList)
        rows.forEach { SeriesRowView(it, size, intents) }
    }
}

@Composable
private fun SeriesRowView(row: SeriesRow, size: WidgetSize, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { intents.onOpenSeries(row.id, row.name) },
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = row.name,
                style = uiTextStyle(13, FontWeight.SemiBold, palette.ink0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (size != WidgetSize.OneByOne) {
                Text(
                    text = stringResource(R.string.home_series_up_next, row.nextNumber, row.nextTitle),
                    style = uiTextStyle(11.5.sp, FontWeight.Normal, palette.ink2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Segments(row.segments)
        }
        if (showsSeriesControl(size)) row.nextBook?.let { SeriesControlPill(row.control, it, intents) }
    }
}

@Composable
private fun Segments(read: List<Boolean>) {
    val palette = OmnibusTheme.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        read.forEach { done ->
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (done) palette.accent else palette.line))
        }
    }
}

@Composable
private fun SeriesControlPill(control: SeriesControl, next: Book, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val label = stringResource(if (control == SeriesControl.Resume) R.string.home_series_resume else R.string.home_series_start)
    val open = {
        when (seriesOpenFor(next)) {
            SeriesOpen.Reader -> intents.onOpenReader(next.uuid)
            SeriesOpen.Player -> intents.onOpenPlayer(next.uuid, null)
            SeriesOpen.BookDetail -> intents.onOpenBook(next.uuid)
        }
    }
    // The touch target is 48dp tall while the pill stays as drawn.
    Box(Modifier.minimumInteractiveComponentSize().clickable(role = Role.Button, onClick = open), contentAlignment = Alignment.Center) {
        Box(Modifier.clip(CircleShape).background(palette.accent).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(label, style = uiTextStyle(12, FontWeight.SemiBold, palette.accentInk), maxLines = 1, softWrap = false)
        }
    }
}
