package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.feature.stats.FinishedRow
import com.omnibus.omnibus.feature.stats.recentlyFinished
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/** The Recently finished card with [rows] in a general stats card grid, on the page's surface, as the page lays it out. */
@Composable
private fun RecentlyFinishedGrid(rows: List<FinishedRow>?) {
    Shot {
        ProvideStatsSurface(pageCardSurface()) {
            StatsGrid(Modifier.background(OmnibusTheme.palette.bg0).padding(20.dp)) {
                val item = Modifier.statsGridItem(CARD_MIN_WIDTH)
                RecentlyFinishedCard(rows = rows, onOpenBook = {}, modifier = item)
            }
        }
    }
}

/** Four of five books, with full, half and no stars, and a title too long for the row. */
@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RecentlyFinishedFourBooks() {
    RecentlyFinishedGrid(recentlyFinished(shotFinishedBooks()))
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RecentlyFinishedNone() {
    RecentlyFinishedGrid(recentlyFinished(emptyList()))
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RecentlyFinishedLoading() {
    RecentlyFinishedGrid(null)
}
