package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.feature.stats.InProgressState
import com.omnibus.omnibus.feature.stats.inProgress
import com.omnibus.omnibus.feature.stats.yearPace
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/** The year's pace of the page's fixtures: "89 books". */
private fun shotPace(): String? = shotOverall().let { yearPace(it.asOfDay, it.booksPerMonth) }

/** The In progress card in [state] in a general stats card grid, on the page's surface, as the page lays it out. */
@Composable
private fun InProgressGrid(state: InProgressState, pace: String? = shotPace()) {
    Shot {
        ProvideStatsSurface(pageCardSurface()) {
            StatsGrid(Modifier.background(OmnibusTheme.palette.bg0).padding(20.dp)) {
                val item = Modifier.statsGridItem(CARD_MIN_WIDTH)
                InProgressCard(state = state, pace = pace, onOpenBook = {}, modifier = item)
            }
        }
    }
}

/** Three books, a percent, a chapter and a part, with the note that there are more, and the pace. */
@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun InProgressThreeBooks() {
    InProgressGrid(InProgressState.Loaded(inProgress(shotOpenBooks())))
}

/** One book, early in the year, so no pace. */
@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun InProgressOneBook() {
    InProgressGrid(InProgressState.Loaded(inProgress(shotOpenBooks().take(1))), pace = null)
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun InProgressNone() {
    InProgressGrid(InProgressState.Loaded(inProgress(emptyList())))
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun InProgressLoading() {
    InProgressGrid(InProgressState.Loading, pace = null)
}
