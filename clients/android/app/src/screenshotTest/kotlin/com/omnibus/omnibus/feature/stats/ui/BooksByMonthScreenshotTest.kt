package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.feature.stats.BooksByMonth
import com.omnibus.omnibus.feature.stats.booksByMonth
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/** The books by month card for [month] in a general stats card grid, on the page's surface, as the page lays it out. */
@Composable
private fun BooksByMonthGrid(month: BooksByMonth?) {
    Shot {
        ProvideStatsSurface(pageCardSurface()) {
            StatsGrid(Modifier.background(OmnibusTheme.palette.bg0).padding(20.dp)) {
                val item = Modifier.statsGridItem(CARD_MIN_WIDTH)
                BooksByMonthCard(month = month, modifier = item)
            }
        }
    }
}

/** April 2025 to March 2026, busiest in January, with March, the current month, in the accent. */
@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BooksByMonthFilledYear() {
    val overall = shotOverall()
    BooksByMonthGrid(booksByMonth(overall.asOfDay, overall.booksPerMonth))
}

/** 18 books in November 2025 and none in any other month: one full bar over stubs. */
@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BooksByMonthOneBusyMonth() {
    BooksByMonthGrid(booksByMonth(SHOT_LAST_DAY, listOf(MonthBooks(2025, 11, 18))))
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BooksByMonthNone() {
    BooksByMonthGrid(booksByMonth(SHOT_LAST_DAY, emptyList()))
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BooksByMonthLoading() {
    BooksByMonthGrid(null)
}
