package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
    Column(Modifier.fillMaxSize().padding(WidgetPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (size == WidgetSize.OneByOne) {
            WidgetHeader(WidgetKind.Library, open)
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)) {
                Text(format.format(data.total), style = displayTextStyle(30, palette.ink0, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                Text(
                    text = pluralStringResource(R.plurals.home_library_unit, data.total.toInt()),
                    style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
                )
            }
            return@Column
        }
        WidgetHeader(WidgetKind.Library, open, label = stringResource(sort.sort.labelRes()))
        val tall = size.rows > 1
        if (tall) {
            val audiobooks = data.audiobooks?.let { pluralStringResource(R.plurals.home_library_audiobooks, it.toInt(), format.format(it)) }
            Text(
                text = if (audiobooks == null) books else stringResource(R.string.home_library_counts, books, audiobooks),
                style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
                maxLines = 1,
            )
        }
        val columns = if (size.columns == 2) 4 else 6
        CoverGrid(data.books.take(libraryCoverCount(size)), columns, coverWidth = if (tall) 40.dp else 38.dp, gap = 12.dp, intents)
    }
}

/** [books] in rows of [columns] covers [coverWidth] wide and [gap] apart. */
@Composable
private fun CoverGrid(books: List<Book>, columns: Int, coverWidth: Dp, gap: Dp, intents: HomeIntents) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        books.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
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
