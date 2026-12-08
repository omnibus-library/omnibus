package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.cover.CoverSize
import com.omnibus.omnibus.feature.stats.FinishedRating
import com.omnibus.omnibus.feature.stats.FinishedRow
import com.omnibus.omnibus.feature.stats.RECENTLY_FINISHED_SHOWN
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.components.CoverIdentity
import com.omnibus.omnibus.ui.components.StarRow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the Recently finished card. */
internal object RecentlyFinishedTestTags {
    const val CARD = "recently-finished-card"

    /** Followed by the book's uuid. */
    const val ROW = "recently-finished-row-"
    const val PLACEHOLDER_ROW = "recently-finished-placeholder-row"
}

private val CARD_PADDING = 16.dp
// With the first row's padding, the same 16 dp from the label to the first cover as the In progress card.
private val LIST_GAP = 6.dp
private val EMPTY_GAP = 16.dp
private val ROW_PADDING = 10.dp
private val COVER_GAP = 14.dp
private val COVER_WIDTH = 34.dp
private val COVER_HEIGHT = 51.dp
private val COVER_CORNER = 3.dp
private val STAR_SIZE = 10.dp

/**
 * The Recently finished card, after In progress in general stats: its label and up to four of the reader's finished
 * books, each with its rating. Tapping a row calls [onOpenBook] with its book's uuid. [rows] is null while the stats
 * load, which draws four placeholder rows.
 *
 * It takes the width it is given, and any taller height, with its rows at the top. Nothing in it subcomposes, and the
 * covers have a fixed size, because the grid matches row heights with intrinsic measurements.
 */
@Composable
internal fun RecentlyFinishedCard(
    rows: List<FinishedRow>?,
    onOpenBook: (uuid: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .testTag(RecentlyFinishedTestTags.CARD)
            .statsCard()
            .padding(CARD_PADDING),
    ) {
        Text(
            text = stringResource(R.string.stats_recently_finished_label).uppercase(),
            style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
            modifier = Modifier.semantics { heading() },
        )
        when {
            rows == null -> Rows(RECENTLY_FINISHED_SHOWN) { PlaceholderRow() }

            rows.isEmpty() -> Text(
                text = stringResource(R.string.stats_recently_finished_empty),
                style = uiTextStyle(13.5.sp, FontWeight.Normal, palette.ink2),
                modifier = Modifier.padding(top = EMPTY_GAP),
            )

            else -> Rows(rows.size) { index ->
                val row = rows[index]
                FinishedBookRow(row, onOpen = { onOpenBook(row.book.bookUuid) })
            }
        }
    }
}

/** [count] rows with a rule between each, below the label. */
@Composable
private fun Rows(count: Int, row: @Composable (index: Int) -> Unit) {
    Column(Modifier.padding(top = LIST_GAP)) {
        repeat(count) { index ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = OmnibusTheme.palette.line2)
            row(index)
        }
    }
}

/** One finished book, which a screen reader reads as one item with its rating and an action to open it. */
@Composable
private fun FinishedBookRow(row: FinishedRow, onOpen: () -> Unit) {
    val palette = OmnibusTheme.palette
    val book = row.book
    val openLabel = stringResource(R.string.stats_recently_finished_open)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = openLabel, onClick = onOpen)
            .clearAndSetSemantics {
                testTag = RecentlyFinishedTestTags.ROW + book.bookUuid
                contentDescription = row.description
                onClick(label = openLabel) {
                    onOpen()
                    true
                }
            }
            .padding(vertical = ROW_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COVER_GAP),
    ) {
        BookCover(
            identity = CoverIdentity(
                uuid = book.bookUuid,
                title = book.title,
                creator = book.author,
                hasCover = book.hasCover,
            ),
            // A fixed size, so the grid's intrinsic measurements never wait on the image.
            modifier = Modifier.size(COVER_WIDTH, COVER_HEIGHT),
            size = CoverSize.Sm,
            cornerRadius = COVER_CORNER,
            keepsAspect = false,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = book.title,
                style = displayTextStyle(18.sp, palette.ink0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (book.author != null) {
                Text(
                    text = book.author,
                    style = uiTextStyle(11.5.sp, FontWeight.Normal, palette.ink3),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when (val rating = row.rating) {
            is FinishedRating.Stars -> StarRow(rating = rating.stars, starSize = STAR_SIZE, tint = palette.accent)
            is FinishedRating.Text -> Text(text = rating.text, style = monoTextStyle(11.sp, palette.ink3), maxLines = 1)
        }
    }
}

/** A row's shape with placeholders for the cover, the title, the author and the stars. */
@Composable
private fun PlaceholderRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(RecentlyFinishedTestTags.PLACEHOLDER_ROW)
            .padding(vertical = ROW_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COVER_GAP),
    ) {
        StatsPlaceholder(Modifier.size(COVER_WIDTH, COVER_HEIGHT))
        Column(Modifier.weight(1f)) {
            StatsPlaceholder(Modifier.fillMaxWidth(0.7f).height(17.dp))
            StatsPlaceholder(Modifier.padding(top = 6.dp).width(88.dp).height(10.dp))
        }
        StatsPlaceholder(Modifier.width(STAR_SIZE * 5 + 8.dp).height(STAR_SIZE))
    }
}
