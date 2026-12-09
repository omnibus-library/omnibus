package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.cover.CoverSize
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.stats.IN_PROGRESS_SHOWN
import com.omnibus.omnibus.feature.stats.InProgressState
import com.omnibus.omnibus.feature.stats.OpenBook
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the In progress card. */
internal object InProgressTestTags {
    const val CARD = "in-progress-card"

    /** Followed by the book's uuid. */
    const val ROW = "in-progress-row-"
    const val PLACEHOLDER_ROW = "in-progress-placeholder-row"
    const val MORE = "in-progress-more"
    const val PACE = "in-progress-pace"
}

private val CARD_PADDING = 16.dp
private val LABEL_GAP = 16.dp
private val ROW_GAP = 16.dp
private val COVER_GAP = 14.dp
private val COVER_WIDTH = 44.dp
private val COVER_HEIGHT = 66.dp
private val COVER_CORNER = 4.dp
private val TRACK_HEIGHT = 3.dp
private val NOTE_GAP = 14.dp
private val PACE_GAP = 18.dp
private val PACE_RULE_GAP = 16.dp

/**
 * The In progress card, after reading activity in general stats: its label, up to three of the reader's open books, a
 * note when there are more, and [pace], the books the reader finishes the year on, when it is known. Tapping a row
 * calls [onOpenBook] with its book's uuid. [state] is [InProgressState.Loading] while the books load, which draws three
 * placeholder rows. The caller leaves the card out when [state] is [InProgressState.Hidden].
 *
 * It takes the width it is given, and any taller height, with the pace at the bottom. Nothing in it subcomposes, and
 * the covers have a fixed size, because the grid matches row heights with intrinsic measurements.
 */
@Composable
internal fun InProgressCard(
    state: InProgressState,
    pace: String?,
    onOpenBook: (uuid: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .testTag(InProgressTestTags.CARD)
            .statsCard()
            .padding(CARD_PADDING),
    ) {
        Text(
            text = stringResource(R.string.stats_in_progress_label).uppercase(),
            style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
            modifier = Modifier.semantics { heading() },
        )
        when (state) {
            InProgressState.Loading -> Column(
                Modifier.padding(top = LABEL_GAP),
                verticalArrangement = Arrangement.spacedBy(ROW_GAP),
            ) {
                repeat(IN_PROGRESS_SHOWN) { PlaceholderRow() }
            }

            is InProgressState.Loaded -> {
                val books = state.inProgress.books
                if (books.isEmpty()) {
                    Text(
                        text = stringResource(R.string.stats_in_progress_empty),
                        style = uiTextStyle(13.5.sp, FontWeight.Normal, palette.ink2),
                        modifier = Modifier.padding(top = LABEL_GAP),
                    )
                } else {
                    Column(
                        Modifier.padding(top = LABEL_GAP),
                        verticalArrangement = Arrangement.spacedBy(ROW_GAP),
                    ) {
                        books.forEach { book -> OpenBookRow(book, onOpen = { onOpenBook(book.book.uuid) }) }
                    }
                }
                if (state.inProgress.more) {
                    Text(
                        text = stringResource(R.string.stats_in_progress_more),
                        style = uiTextStyle(12.sp, FontWeight.Normal, palette.ink3),
                        modifier = Modifier.padding(top = NOTE_GAP).testTag(InProgressTestTags.MORE),
                    )
                }
            }

            InProgressState.Hidden -> Unit
        }
        if (pace != null) {
            // In a row stretched by a taller card, the pace sits at the bottom.
            Spacer(Modifier.weight(1f))
            Pace(pace, Modifier.padding(top = PACE_GAP))
        }
    }
}

/** One open book, which a screen reader reads as one item with an action to open it. */
@Composable
private fun OpenBookRow(book: OpenBook, onOpen: () -> Unit) {
    val palette = OmnibusTheme.palette
    val description = listOfNotNull(book.book.displayTitle, book.author, book.readout).joinToString(", ")
    val openLabel = stringResource(R.string.stats_in_progress_open)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = openLabel, onClick = onOpen)
            .clearAndSetSemantics {
                testTag = InProgressTestTags.ROW + book.book.uuid
                contentDescription = description
                onClick(label = openLabel) {
                    onOpen()
                    true
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COVER_GAP),
    ) {
        BookCover(
            identity = book.book.coverIdentity(),
            // A fixed size, so the grid's intrinsic measurements never wait on the image.
            modifier = Modifier.size(COVER_WIDTH, COVER_HEIGHT),
            size = CoverSize.Sm,
            cornerRadius = COVER_CORNER,
            keepsAspect = false,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = book.book.displayTitle,
                style = displayTextStyle(19.sp, palette.ink0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (book.author != null) {
                Text(
                    text = book.author,
                    style = uiTextStyle(12.sp, FontWeight.Normal, palette.ink3),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ProgressTrack(book.percent, Modifier.padding(top = 8.dp))
        }
        if (book.readout != null) {
            Text(text = book.readout, style = monoTextStyle(11.sp, palette.ink2), maxLines = 1)
        }
    }
}

/** A thin bar filled from the start to [percent], or empty when it is null. */
@Composable
private fun ProgressTrack(percent: Int?, modifier: Modifier = Modifier) {
    val track = LocalStatsSurface.current.placeholder
    val fill = OmnibusTheme.palette.accent
    Box(
        modifier
            .fillMaxWidth()
            .height(TRACK_HEIGHT)
            .clip(CircleShape)
            .drawBehind {
                drawRect(track)
                val width = size.width * (percent ?: 0) / 100f
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRect(fill, topLeft = Offset(left, 0f), size = Size(width, size.height))
            },
    )
}

/** A row's shape with placeholders for the cover, the title, the author and the bar. */
@Composable
private fun PlaceholderRow() {
    Row(
        modifier = Modifier.fillMaxWidth().testTag(InProgressTestTags.PLACEHOLDER_ROW),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COVER_GAP),
    ) {
        StatsPlaceholder(Modifier.size(COVER_WIDTH, COVER_HEIGHT))
        Column(Modifier.weight(1f)) {
            StatsPlaceholder(Modifier.fillMaxWidth(0.7f).height(18.dp))
            StatsPlaceholder(Modifier.padding(top = 6.dp).width(96.dp).height(11.dp))
            StatsPlaceholder(Modifier.padding(top = 10.dp).fillMaxWidth().height(TRACK_HEIGHT))
        }
    }
}

/** "At this pace you finish the year on" and [pace] in the accent, over a rule. */
@Composable
private fun Pace(pace: String, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier.testTag(InProgressTestTags.PACE)) {
        HorizontalDivider(thickness = 1.dp, color = palette.line2)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = PACE_RULE_GAP),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.stats_in_progress_pace),
                // Balanced, so a narrow card doesn't leave "on" alone on the second line.
                style = uiTextStyle(13.sp, FontWeight.Normal, palette.ink2).copy(lineBreak = LineBreak.Heading),
                modifier = Modifier.weight(1f).alignByBaseline(),
            )
            Text(
                text = pace,
                style = displayTextStyle(24.sp, palette.accentText),
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}
