package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.GenreShare
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/** The time split card for [summary] in a recap card grid, on the recap's surface, as the recap lays it out. */
@Composable
private fun SplitGrid(summary: StatsSummary?) {
    Shot {
        ProvideStatsSurface(recapCardSurface()) {
            StatsGrid(Modifier.background(OmnibusTheme.palette.bg1).padding(20.dp)) {
                val item = Modifier.statsGridItem(CARD_MIN_WIDTH)
                TimeSplitCard(summary, item)
            }
        }
    }
}

/** Six genres folded into five slices, with two books without a genre, on a card wide enough for the legend beside. */
@PreviewTest
@Preview(name = "Light", widthDp = 480)
@Preview(name = "Dark", widthDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeSplitFiveSlices() {
    SplitGrid(shotMonth())
}

/** Two genres, every book tagged, and mostly listening. */
@PreviewTest
@Preview(name = "Light", widthDp = 480)
@Preview(name = "Dark", widthDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeSplitTwoSlices() {
    SplitGrid(
        shotMonth().copy(
            genreShares = listOf(GenreShare("Fantasy", 4), GenreShare("Horror", 2)),
            genreTaggedBooks = 5,
            booksActive = 5,
            readingSeconds = 2_160L,
            listeningSeconds = 33_840L,
        ),
    )
}

@PreviewTest
@Preview(name = "Light", widthDp = 480)
@Preview(name = "Dark", widthDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeSplitNoGenres() {
    SplitGrid(shotMonth().copy(genreShares = emptyList(), genreTaggedBooks = 0, booksActive = 3))
}

/** A phone's card, too narrow for the legend beside the donut. */
@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeSplitNarrow() {
    SplitGrid(shotMonth())
}

@PreviewTest
@Preview(name = "Light", widthDp = 480)
@Preview(name = "Dark", widthDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeSplitLoading() {
    SplitGrid(null)
}
