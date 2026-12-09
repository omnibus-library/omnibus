package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.HOURS_PER_DAY
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.WEEKDAYS
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/** The reading clock for [summary] in a recap card grid, on the recap's surface, as the recap lays it out. */
@Composable
private fun ClockGrid(summary: StatsSummary?) {
    Shot {
        ProvideStatsSurface(recapCardSurface()) {
            StatsGrid(Modifier.background(OmnibusTheme.palette.bg1).padding(20.dp)) {
                val item = Modifier.statsGridItem(CARD_MIN_WIDTH)
                ReadingClockCard(summary, item)
            }
        }
    }
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReadingClockAbove() {
    ClockGrid(shotMonth())
}

@PreviewTest
@Preview(name = "Light", widthDp = 600)
@Preview(name = "Dark", widthDp = 600, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReadingClockBeside() {
    ClockGrid(shotMonth())
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReadingClockEmpty() {
    ClockGrid(
        shotMonth().copy(
            secondsByHour = List(HOURS_PER_DAY) { 0L },
            secondsByWeekday = List(WEEKDAYS) { 0L },
            unzonedSeconds = 0L,
        ),
    )
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReadingClockFootnote() {
    ClockGrid(shotOverall())
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReadingClockLoading() {
    ClockGrid(null)
}
