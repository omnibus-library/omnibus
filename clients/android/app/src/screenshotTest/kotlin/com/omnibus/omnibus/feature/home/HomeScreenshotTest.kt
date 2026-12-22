package com.omnibus.omnibus.feature.home

import android.content.res.Configuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.requests.NobodyViewer
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.feature.home.ui.HomeAddSheetContent
import com.omnibus.omnibus.feature.home.ui.HomeSizeSheetContent
import com.omnibus.omnibus.feature.stats.ui.shotOverall
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

// Fixed books, not random: the screenshots must be stable.
private fun book(id: Long, title: String, author: String) = Book(
    id = id,
    uniqueIdentifier = "book-$id",
    filename = "$title.epub",
    title = title,
    creators = listOf(Creator(name = author, role = null, fileAs = null, id = null)),
    coverUrl = null,
    accent = null,
    formats = listOf("epub"),
    series = null,
    seriesIndex = null,
    hasPhysical = false,
    addedAt = null,
    lastInteractedAt = null,
    bookFiles = emptyList(),
)

private fun point(book: Book, percent: Double) = ResumePoint(
    record = ProgressRecord(
        bookUuid = book.uuid,
        format = ProgressFormat.Reading,
        epubCfi = null,
        audioPositionSeconds = null,
        progressPercent = percent,
        updatedAt = 0,
        clientUpdatedAt = null,
        bookFileId = null,
        totalDurationSeconds = null,
        resolved = null,
    ),
    book = book,
    audioPart = null,
    audioPartCount = null,
    playbackRate = null,
)

private val wayOfKings = book(1, "The Way of Kings", "Brandon Sanderson")
private val dune = book(2, "Dune", "Frank Herbert")

private val oathbringer = book(3, "Oathbringer", "Brandon Sanderson")
private val mistborn = book(4, "Mistborn", "Brandon Sanderson")
private val wellOfAscension = book(5, "The Well of Ascension", "Brandon Sanderson")

private val currentRead = WidgetState.Loaded(
    WidgetData.CurrentRead(listOf(point(wayOfKings, 42.0), point(dune, 8.0))),
)

private val series = WidgetState.Loaded(
    WidgetData.Series(
        listOf(
            SeriesProgress(1, "Stormlight Archive", listOf(wayOfKings, oathbringer), setOf(wayOfKings.uuid), setOf(wayOfKings.uuid), oathbringer.uuid),
            SeriesProgress(2, "Mistborn", listOf(mistborn, wellOfAscension), emptySet(), setOf(mistborn.uuid), mistborn.uuid),
        ),
    ),
)

private val startingSet = listOf(
    HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
    HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Requests, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Wishlist, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne),
)

@Composable
private fun HomeShot(state: HomeUiState) {
    Shot { HomeScreenContent(state, remember { SnackbarHostState() }, HomeIntents()) }
}

/** A sheet's content on [ground], which differs between the size sheet and Add a Widget. */
@Composable
private fun SheetShot(ground: @Composable () -> Color, content: @Composable () -> Unit) {
    Shot { Column(Modifier.fillMaxWidth().background(ground())) { content() } }
}

@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 892)
@Preview(name = "Dark", widthDp = 412, heightDp = 892, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeStartingSetPhone() {
    HomeShot(HomeUiState(placements = pack(startingSet), states = mapOf(WidgetKind.CurrentRead to currentRead), wash = wayOfKings))
}

@PreviewTest
@Preview(name = "Light", widthDp = 851, heightDp = 780)
@Preview(name = "Dark", widthDp = 851, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeStartingSetFold() {
    HomeShot(HomeUiState(placements = pack(startingSet), states = mapOf(WidgetKind.CurrentRead to currentRead), wash = wayOfKings))
}

@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 892)
@Composable
fun HomeCompactCurrentRead() {
    HomeShot(
        HomeUiState(
            placements = pack(
                listOf(
                    HomeItem(WidgetKind.CurrentRead, WidgetSize.TwoByTwo),
                    HomeItem(WidgetKind.Library, WidgetSize.OneByOne),
                ),
            ),
            states = mapOf(WidgetKind.CurrentRead to currentRead, WidgetKind.Library to WidgetState.Failed),
            wash = wayOfKings,
        ),
    )
}

@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 892)
@Preview(name = "Dark", widthDp = 412, heightDp = 892, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeEditMode() {
    HomeShot(
        HomeUiState(
            placements = pack(startingSet),
            states = mapOf(WidgetKind.CurrentRead to currentRead),
            wash = wayOfKings,
            editing = true,
            hasNewKinds = false,
        ),
    )
}

/** The Gaps comps' layout: cells left empty beside Stats and between Library and Requests, a whole empty row, then Current Read. */
private val gapsLayout = listOf(
    Placement(HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne), column = 0, row = 0),
    Placement(HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne), column = 0, row = 1),
    Placement(HomeItem(WidgetKind.Library, WidgetSize.OneByOne), column = 0, row = 2),
    Placement(HomeItem(WidgetKind.Requests, WidgetSize.OneByOne), column = 2, row = 2),
    Placement(HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo), column = 0, row = 4),
)

/** Edit mode on the Gaps layout: each run of empty cells is a dashed slot, and two empty rows sit under Current Read. */
@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 1100)
@Preview(name = "Dark", widthDp = 412, heightDp = 1100, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeGapsEditing() {
    HomeShot(HomeUiState(placements = gapsLayout, states = mapOf(WidgetKind.CurrentRead to currentRead), editing = true))
}

/** The same layout outside edit mode, where a gap is plain background. */
@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 892)
@Preview(name = "Dark", widthDp = 412, heightDp = 892, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeGaps() {
    HomeShot(HomeUiState(placements = gapsLayout, states = mapOf(WidgetKind.CurrentRead to currentRead)))
}

/** The pencil with its dot, which says widgets are waiting. */
@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 120)
@Composable
fun HomeNewWidgetsPencil() {
    HomeShot(HomeUiState(placements = pack(startingSet), states = mapOf(WidgetKind.CurrentRead to currentRead), wash = wayOfKings, hasNewKinds = true))
}

/** Minutes today at 1×1 on a 360dp phone, with three digits: the number and its unit must stay on one line. */
@PreviewTest
@Preview(name = "Light", widthDp = 360, heightDp = 200)
@Composable
fun HomeStatsMinutesTodayOneByOne() {
    val summary = shotOverall().copy(minutesToday = 125, minutesGoal = 180)
    HomeShot(
        HomeUiState(
            placements = pack(listOf(HomeItem(WidgetKind.Stats, WidgetSize.OneByOne, mapOf("figure" to StatsFigure.MinutesToday.key)))),
            states = mapOf(WidgetKind.Stats to WidgetState.Loaded(WidgetData.Stats(summary, summary.activity))),
        ),
    )
}

@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 420)
@Preview(name = "Dark", widthDp = 412, heightDp = 420, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeSizeSheetContentShot() {
    SheetShot(ground = { OmnibusTheme.palette.bg2 }) {
        HomeSizeSheetContent(
            item = HomeItem(WidgetKind.Library, WidgetSize.TwoByOne),
            onResize = {},
            onOption = { _, _ -> },
        )
    }
}

@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 760)
@Preview(name = "Dark", widthDp = 412, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeAddSheetSizePage() {
    SheetShot(ground = { OmnibusTheme.palette.bg1 }) {
        HomeAddSheetContent(
            addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)),
            picked = WidgetKind.Series,
            size = WidgetSize.TwoByOne,
            preview = series,
            viewer = NobodyViewer,
            onPick = {},
            onSize = {},
            onBack = {},
            onAdd = { _, _ -> },
        )
    }
}

/** Add a Widget's list, with the Starting Set's leftovers: each with its preview tile, description and plus. */
@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 560)
@Preview(name = "Dark", widthDp = 412, heightDp = 560, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeAddSheetList() {
    SheetShot(ground = { OmnibusTheme.palette.bg1 }) {
        HomeAddSheetContent(
            addable = listOf(WidgetKind.Library, WidgetKind.Series, WidgetKind.Search, WidgetKind.Scanner).map { AddableWidget(it, WidgetSize.OneByOne) },
            picked = null,
            size = null,
            preview = WidgetState.Loading,
            viewer = NobodyViewer,
            onPick = {},
            onSize = {},
            onBack = {},
            onAdd = { _, _ -> },
        )
    }
}

/** The same widget, loading and failing, at 2×1 (the Empty & Error frames). */
@PreviewTest
@Preview(name = "Light", widthDp = 412, heightDp = 680)
@Preview(name = "Dark", widthDp = 412, heightDp = 680, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeLoadingErrorAndEmpty() {
    HomeShot(
        HomeUiState(
            placements = pack(
                listOf(
                    HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne),
                    HomeItem(WidgetKind.Library, WidgetSize.OneByOne),
                    HomeItem(WidgetKind.Series, WidgetSize.OneByOne),
                    HomeItem(WidgetKind.Wishlist, WidgetSize.ThreeByOne),
                    HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne),
                ),
            ),
            states = mapOf(
                WidgetKind.Library to WidgetState.Failed,
                WidgetKind.Series to WidgetState.Loaded(WidgetData.Series(emptyList())),
                WidgetKind.Wishlist to WidgetState.Loaded(WidgetData.Wishlist(emptyList())),
                WidgetKind.Shelves to WidgetState.Failed,
            ),
        ),
    )
}
