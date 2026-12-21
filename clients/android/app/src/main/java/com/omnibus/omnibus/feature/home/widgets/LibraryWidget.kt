package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
import com.omnibus.omnibus.data.home.libraryCoverCount
import com.omnibus.omnibus.data.home.librarySortOf
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.LibrarySortPreference
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.library.ui.labelRes
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.components.coverShadow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import java.text.NumberFormat

/**
 * Library: how many books the library holds and, from 2×1, covers in the widget's sort, which shows at the top right. From
 * 2×2 the audiobook count joins the book count. Tapping the header opens the Library in that same sort.
 */
@Composable
internal fun LibraryWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    val sort = librarySortOf(item)
    WidgetFrame(
        kind = WidgetKind.Library,
        size = item.size,
        state = state.map { it as WidgetData.Library },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_library_empty, intents.onOpenLibrary),
        isEmpty = { it.total == 0L && it.books.isEmpty() },
    ) { data -> LibraryContent(item.size, data, sort, intents) }
}

@Composable
private fun LibraryContent(size: WidgetSize, data: WidgetData.Library, sort: LibrarySortPreference, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val format = remember { NumberFormat.getIntegerInstance() }
    val books = pluralStringResource(R.plurals.home_library_books, data.total.toInt(), format.format(data.total))
    val open = { intents.onOpenLibrarySorted(sort) }
    if (size == WidgetSize.OneByOne) {
        Column(
            Modifier.fillMaxSize().clickable(role = Role.Button, onClick = open).widgetPadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            WidgetHeader(WidgetKind.Library, onClick = null)
            Column {
                // A big library's count is smaller, so a five-digit figure still fits a 1×1.
                Text(
                    text = format.format(data.total),
                    style = displayTextStyle(if (data.total >= BIG_LIBRARY) 24 else 30, palette.ink0, FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pluralStringResource(R.plurals.home_library_unit, data.total.toInt()),
                    style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
                    maxLines = 1,
                )
            }
        }
        return
    }
    val tall = size.rows > 1
    val audiobooks = data.audiobooks?.takeIf { tall }?.let { pluralStringResource(R.plurals.home_library_audiobooks, it.toInt(), format.format(it)) }
    BoxWithConstraints(Modifier.fillMaxSize().widgetPadding()) {
        val width = maxWidth
        val captionSize = if (tall) 12 else 11
        val captionHeight = with(LocalDensity.current) { captionSize.sp.toDp() } * 1.4f
        // A one-row card keeps the air between its lines small, so its covers get every dp it can give them.
        val air = if (tall) Spacing.sm else Spacing.xs
        // What the covers get once the header and the counts line are drawn.
        val room = maxHeight - HeaderHeight - captionHeight - air * 2
        Column(verticalArrangement = Arrangement.spacedBy(air)) {
            WidgetHeader(WidgetKind.Library, open, label = stringResource(sort.sort.labelRes()))
            Text(
                text = if (audiobooks == null) books else stringResource(R.string.home_library_counts, books, audiobooks),
                style = uiTextStyle(captionSize, FontWeight.Normal, palette.ink2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val columns = if (size.columns == 2) 4 else 6
            CoverGrid(data.books.take(libraryCoverCount(size)), columns, libraryCoverWidth(width, room, columns, size.rows), intents)
        }
    }
}

/** A count this big takes the smaller figure. */
private const val BIG_LIBRARY = 10_000L

private val HeaderHeight = 18.dp

/** The space between covers, across and down. */
private val CoverGap = 8.dp

/** How wide 2:3 covers, [columns] across and [rows] down in a [width] by [room] space, can each be so that they fill it. */
internal fun libraryCoverWidth(width: Dp, room: Dp, columns: Int, rows: Int): Dp {
    val byWidth = (width - CoverGap * (columns - 1)) / columns
    val byHeight = (room - CoverGap * (rows - 1)) / rows * 2 / 3
    return minOf(byWidth, byHeight).coerceAtLeast(0.dp)
}

/** [books] in rows of [columns] covers [coverWidth] wide. */
@Composable
private fun CoverGrid(books: List<Book>, columns: Int, coverWidth: Dp, intents: HomeIntents) {
    Column(verticalArrangement = Arrangement.spacedBy(CoverGap)) {
        books.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(CoverGap)) {
                row.forEach { book ->
                    BookCover(
                        identity = book.coverIdentity(),
                        modifier = Modifier
                            .width(coverWidth)
                            .coverShadow(2.dp)
                            .clickable(role = Role.Button) { intents.onOpenBook(book.uuid) }
                            .semantics { contentDescription = book.displayTitle },
                    )
                }
            }
        }
    }
}
