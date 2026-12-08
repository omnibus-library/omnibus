package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.BookRecord
import com.omnibus.omnibus.data.stats.RankedTime
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.standouts
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/** A common phone's width, where the recap's tiles sit two to a row, each about 180dp wide. */
private const val PHONE_WIDTH = 411

/** The standout tiles for [summary] on the recap's surface, as the recap lays them out. Null draws them loading. */
@Composable
private fun Tiles(summary: StatsSummary?) {
    Shot {
        ProvideStatsSurface(recapCardSurface()) {
            val standouts = summary?.let(::standouts)
            Column(
                Modifier.background(OmnibusTheme.palette.bg1).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(GRID_GAP),
            ) {
                StatsGrid { StandoutTiles(standouts) }
                FastestReadNote(standouts)
            }
        }
    }
}

/** All eight, Longest book leading, with the Fastest read note. */
@PreviewTest
@Preview(name = "Phone", widthDp = PHONE_WIDTH)
@Preview(name = "Phone dark", widthDp = PHONE_WIDTH, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StandoutsAllEight() {
    Tiles(shotMonth())
}

/** No book lengths, so Longest sitting leads, and no Fastest read, so no note. */
@PreviewTest
@Preview(name = "Phone", widthDp = PHONE_WIDTH)
@Preview(name = "Phone dark", widthDp = PHONE_WIDTH, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StandoutsOtherLead() {
    val month = shotMonth()
    Tiles(month.copy(records = month.records.copy(longestBook = null, shortestBook = null, fastestRead = null)))
}

/** Titles and names that wrap to a second line, and some too long for two that end in an ellipsis. */
@PreviewTest
@Preview(name = "Phone", widthDp = PHONE_WIDTH)
@Preview(name = "Phone dark", widthDp = PHONE_WIDTH, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StandoutsLongTitles() {
    val month = shotMonth()
    Tiles(
        month.copy(
            records = month.records.copy(
                longestBook = BookRecord("b-strange", "Jonathan Strange & Mr Norrell", 1_006L),
                shortestBook = BookRecord("b-hitchhiker", "The Hitchhiker's Guide to the Galaxy", 208L),
                fastestRead = BookRecord("b-hunger-games", "The Hunger Games", 1L),
                longestSitting = BookRecord(
                    "b-fable",
                    "The Extraordinarily Long and Winding Title of a Book Nobody Can Finish in One Sitting",
                    10_860L,
                ),
            ),
            topAuthors = listOf(RankedTime("Gabriel García Márquez", 34_800L)),
            topSubjects = listOf(RankedTime("Speculative and science fiction", 43_500L)),
        ),
    )
}

@PreviewTest
@Preview(name = "Phone", widthDp = PHONE_WIDTH)
@Preview(name = "Phone dark", widthDp = PHONE_WIDTH, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StandoutsLoading() {
    Tiles(null)
}
