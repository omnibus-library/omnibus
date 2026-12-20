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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import kotlin.math.min

/**
 * Library: how many books and audiobooks the library holds and, from 2×1, covers in the widget's sort, which shows at
 * the top right. Tapping the header opens the Library in that same sort.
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
            Modifier.fillMaxSize().clickable(role = Role.Button, onClick = open).padding(Spacing.md),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(format.format(data.total), style = displayTextStyle(26, palette.ink0))
            Text(
                text = pluralStringResource(R.plurals.home_library_unit, data.total.toInt()),
                style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
            )
        }
        return
    }
    val audiobooks = data.audiobooks?.let { pluralStringResource(R.plurals.home_library_audiobooks, it.toInt(), format.format(it)) }
    Column(Modifier.fillMaxSize().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WidgetHeader(WidgetKind.Library, open, trailing = stringResource(sort.sort.labelRes()))
        Text(
            text = if (audiobooks == null) books else stringResource(R.string.home_library_counts, books, audiobooks),
            style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
            maxLines = 1,
        )
        CoverGrid(data.books, columns = if (size.columns == 2) 4 else 6, intents, Modifier.weight(1f))
    }
}

/** [books] in rows of [columns], each cover as tall as the space allows and no wider than its column. */
@Composable
private fun CoverGrid(books: List<Book>, columns: Int, intents: HomeIntents, modifier: Modifier = Modifier) {
    val rows = books.chunked(columns)
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds()) {
        val gap = 6.dp
        val rowHeight = (maxHeight - gap * (rows.size - 1).coerceAtLeast(0)) / rows.size.coerceAtLeast(1)
        val width = min((maxWidth - gap * (columns - 1)).value / columns, rowHeight.value * COVER_ASPECT).dp
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { book ->
                        BookCover(
                            identity = book.coverIdentity(),
                            modifier = Modifier
                                .width(width)
                                .coverShadow(2.dp)
                                .clickable { intents.onOpenBook(book.uuid) }
                                .semantics { contentDescription = book.displayTitle; role = Role.Button },
                        )
                    }
                }
            }
        }
    }
}

/** A cover's width over its height, which BookCover imposes. */
private const val COVER_ASPECT = 2f / 3f
