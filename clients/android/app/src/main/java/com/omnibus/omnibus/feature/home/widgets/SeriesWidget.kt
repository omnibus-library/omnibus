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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.library.ui.continueCardColors
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.library.ui.isLightGround
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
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
    val books: List<Book> = emptyList(),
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
        books = series.books,
    )
}

/** Where the Start or Resume control sends the reader: the reader for an EPUB, else the player for an audiobook, else the book's page. */
internal enum class SeriesOpen { Reader, Player, BookDetail }

internal fun seriesOpenFor(book: Book): SeriesOpen = when {
    book.hasEpub -> SeriesOpen.Reader
    book.hasAudiobook -> SeriesOpen.Player
    else -> SeriesOpen.BookDetail
}

/** How many series a widget of [size] lists: one up to 3×1, two with a second row. */
internal fun seriesRowCount(size: WidgetSize): Int = if (size.rows > 1) 2 else 1

/** Whether a widget of [size] has room for the Start or Resume control on each row. */
internal fun showsSeriesControl(size: WidgetSize): Boolean = size.columns == 3

/**
 * Series: the series the reader is partway through, each with a fan of its covers, its name, the next book, a segment per
 * book in the series' tone and how many are read and, from 3×1, a control to start or resume that book. The 1×1 is one
 * series' fan and its place in it. Tapping a row opens the series, and the header opens the series list.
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
    val palette = OmnibusTheme.palette
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().widgetPadding()) {
        val room = maxHeight - HeaderHeight - Spacing.sm
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            WidgetHeader(WidgetKind.Series, intents.onOpenSeriesList)
            if (size == WidgetSize.OneByOne) {
                rows.firstOrNull()?.let { OneByOneSeries(it, room, intents) }
                return@Column
            }
            // Each series takes an equal share of what is left, less the rules between them.
            val share = (room - (RULE + Spacing.sm * 2) * (rows.size - 1)) / rows.size.coerceAtLeast(1)
            rows.forEachIndexed { index, row ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(RULE).background(palette.line))
                SeriesRowView(row, size, share, intents)
            }
        }
    }
}

private val HeaderHeight = 18.dp
private val RULE = 1.dp

@Composable
private fun OneByOneSeries(row: SeriesRow, room: Dp, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val line = with(LocalDensity.current) { 10.5.sp.toDp() } * 1.4f
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { intents.onOpenSeries(row.id, row.name) },
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        CoverFan(row.books.map { it.coverIdentity() }, coverHeight = minOf(44.dp, room - line - Spacing.xs).coerceAtLeast(24.dp))
        Text(
            text = stringResource(R.string.home_series_place, row.name, row.segments.count { it }, row.segments.size),
            style = uiTextStyle(10.5.sp, FontWeight.Normal, palette.ink1),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What a series row needs, as lines: its name, the next book, the segments and how many are read, with the gaps between. */
private val FullRowHeight = 61.dp

@Composable
private fun SeriesRowView(row: SeriesRow, size: WidgetSize, share: Dp, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val tone = row.nextBook?.coverIdentity()?.tone
    val fill = remember(tone, palette.bg0) { tone?.let { continueCardColors(it, isLightGround(palette.bg0)).rule } ?: palette.accent }
    // "N of M read" is the first line a short card lets go of.
    val showsRead = share >= FullRowHeight
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { intents.onOpenSeries(row.id, row.name) },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverFan(row.books.map { it.coverIdentity() }, coverHeight = minOf(52.dp, share).coerceAtLeast(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = row.name,
                style = displayTextStyle(20, palette.ink0, FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.home_series_up_next, row.nextNumber, row.nextTitle),
                style = uiTextStyle(11, FontWeight.Normal, palette.ink2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Segments(row.segments, fill)
            if (showsRead) {
                Text(
                    text = stringResource(R.string.home_series_read, row.segments.count { it }, row.segments.size),
                    style = uiTextStyle(10, FontWeight.Normal, palette.ink2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showsSeriesControl(size)) row.nextBook?.let { SeriesControlButton(row.control, it, fill, intents) }
    }
}

@Composable
private fun Segments(read: List<Boolean>, fill: Color) {
    val palette = OmnibusTheme.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        read.forEach { done ->
            Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(if (done) fill else palette.bg3))
        }
    }
}

/** The 84×32 button that starts or resumes the next book, filled with the series' tone. */
@Composable
private fun SeriesControlButton(control: SeriesControl, next: Book, fill: Color, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val label = stringResource(if (control == SeriesControl.Resume) R.string.home_series_resume else R.string.home_series_start)
    val open = {
        when (seriesOpenFor(next)) {
            SeriesOpen.Reader -> intents.onOpenReader(next.uuid)
            SeriesOpen.Player -> intents.onOpenPlayer(next.uuid, null)
            SeriesOpen.BookDetail -> intents.onOpenBook(next.uuid)
        }
    }
    Box(
        Modifier.size(width = 84.dp, height = 32.dp).clip(CircleShape).background(fill).clickable(role = Role.Button, onClick = open),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = uiTextStyle(13, FontWeight.SemiBold, palette.accentInk), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
