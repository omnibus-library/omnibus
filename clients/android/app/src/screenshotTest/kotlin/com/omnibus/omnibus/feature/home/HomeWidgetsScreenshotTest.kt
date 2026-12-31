package com.omnibus.omnibus.feature.home

import android.content.res.Configuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.clubs.ClubMember
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.ResolvedPosition
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.library.Shelf
import com.omnibus.omnibus.data.library.ShelfKind
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.data.library.ShelfVisibility
import com.omnibus.omnibus.data.requests.BookRequest
import com.omnibus.omnibus.data.requests.RequestKind
import com.omnibus.omnibus.data.requests.RequestListing
import com.omnibus.omnibus.data.requests.RequestState
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.wishlist.WantedBook
import com.omnibus.omnibus.feature.stats.ui.shotOverall
import com.omnibus.omnibus.screenshot.Shot
import java.util.UUID

// Fixed fixtures, not random: the screenshots must be stable. These are the comps' own books and numbers.
private fun title(id: Long, name: String, author: String, formats: List<String> = listOf("epub"), series: String? = null, index: String? = null) = Book(
    id = id,
    // A real uuid, so the Shelves spines spread over hues as they do on real data.
    uniqueIdentifier = UUID.nameUUIDFromBytes("book-$id".toByteArray()).toString(),
    filename = "$name.epub",
    title = name,
    creators = listOf(Creator(name = author, role = null, fileAs = null, id = null)),
    coverUrl = null,
    accent = null,
    formats = formats,
    series = series,
    seriesIndex = index,
    hasPhysical = false,
    addedAt = null,
    lastInteractedAt = null,
    bookFiles = emptyList(),
)

private val Kings = title(1, "The Way of Kings", "Brandon Sanderson", series = "Stormlight Archive", index = "1")
private val Wool = title(2, "Wool", "Hugh Howey", series = "Silo", index = "1")
private val Dune = title(3, "Dune", "Frank Herbert")
private val Oathbringer = title(4, "Oathbringer", "Brandon Sanderson", series = "Stormlight Archive", index = "3")
private val Morning = title(5, "Morning Star", "Pierce Brown")
private val Thorns = title(6, "A Court of Thorns and Roses", "Sarah J. Maas")
private val Poppy = title(7, "Poppy War", "R. F. Kuang")
private val Piranesi = title(8, "Piranesi", "Susanna Clarke")
private val Emma = title(9, "Emma", "Jane Austen")
private val Hobbit = title(10, "The Hobbit", "J. R. R. Tolkien")
private val Mistborn = title(11, "Mistborn", "Brandon Sanderson", series = "Mistborn", index = "1")
private val Hail = title(12, "Project Hail Mary", "Andy Weir", formats = listOf("m4b"))

private val Everyone = listOf(Kings, Wool, Dune, Oathbringer, Morning, Thorns, Poppy, Piranesi, Emma, Hobbit, Mistborn, Hail)

private fun resume(book: Book, percent: Double, chapter: Int?, format: ProgressFormat = ProgressFormat.Reading) = ResumePoint(
    record = ProgressRecord(
        bookUuid = book.uuid,
        format = format,
        epubCfi = null,
        audioPositionSeconds = null,
        progressPercent = percent,
        updatedAt = 0,
        clientUpdatedAt = null,
        bookFileId = null,
        totalDurationSeconds = null,
        resolved = chapter?.let { ResolvedPosition(it, 45, null, percent, PositionConfidence.High) },
    ),
    book = book,
    audioPart = null,
    audioPartCount = null,
    playbackRate = null,
)

private fun listing(book: Book, state: RequestState, progress: Double? = null) = RequestListing(
    request = BookRequest(
        id = book.id, bookUuid = book.uuid, userId = 1, kind = RequestKind.Ebook, state = state,
        stuckReason = null, stuckDetail = null, chosenResultId = null, createdAt = 0, updatedAt = 0, progress = progress,
        expectedDoneAt = null, cancelAt = null, cancelledBy = null, note = null, coverOffer = null, versions = emptyList(),
    ),
    book = book,
    requesterName = "Rowan",
    requesterHasAvatar = false,
    cancelledByName = null,
)

private fun shelf(id: Long, name: String, books: Long, favorite: Boolean = false, covers: List<Book>) =
    ShelfPreview(Shelf(id, 1, "rowan", ShelfKind.Manual, name, ShelfVisibility.Private, null, books, favorite = favorite), covers.map { it.uuid })

private val Viewer = RequestViewer(id = 1, canStart = true, canChoose = true)

/** A week of reading ending on the summary's day, a different amount each day, so the bars read as a week. */
private val WeekActivity = shotOverall().let { overall ->
    val minutes = listOf(25L, 40L, 12L, 55L, 30L, 48L, 34L)
    ReadingActivity(overall.asOfDay, 55L * 60, minutes.mapIndexed { index, m -> overall.asOfDay - 6 + index to m * 60 }.toMap())
}

private val StatsSummary = shotOverall(WeekActivity).copy(minutesToday = 34, minutesGoal = 45, currentRunDays = 12, booksThisYear = 31)

internal val Data: Map<WidgetKind, WidgetState<WidgetData>> = mapOf(
    WidgetKind.CurrentRead to WidgetState.Loaded(WidgetData.CurrentRead(listOf(resume(Kings, 62.0, 31), resume(Dune, 8.0, null)))),
    WidgetKind.Clubs to WidgetState.Loaded(
        WidgetData.Clubs(listOf(Club(1, "Hollow Oak Readers", 4, Wool, listOf(ClubMember(1, 62), ClubMember(2, 48), ClubMember(3, 31), ClubMember(4, 12))))),
    ),
    WidgetKind.Requests to WidgetState.Loaded(
        WidgetData.Requests(
            RequestSummary(looking = 1, choose = 1, chosen = 0, onItsWay = 2, ready = 2, stuck = 1, cancelled = 0),
            listOf(listing(Oathbringer, RequestState.OnItsWay, 0.68), listing(Morning, RequestState.Choose), listing(Poppy, RequestState.Looking)),
        ),
    ),
    WidgetKind.Wishlist to WidgetState.Loaded(
        WidgetData.Wishlist(Everyone.take(8).mapIndexed { index, book -> WantedBook(book, arrived = index == 1 || index == 4) }),
    ),
    WidgetKind.Stats to WidgetState.Loaded(WidgetData.Stats(StatsSummary, StatsSummary.activity, StatsSummary.copy(readingSeconds = 151_200L, listeningSeconds = 0L))),
    WidgetKind.Library to WidgetState.Loaded(WidgetData.Library(1284, 312, Everyone)),
    WidgetKind.Shelves to WidgetState.Loaded(
        WidgetData.Shelves(
            listOf(
                shelf(1, "Favorites", 48, favorite = true, covers = listOf(Kings, Emma, Hail)),
                shelf(2, "Comfort Reads", 22, covers = listOf(Thorns, Morning, Poppy)),
                shelf(3, "Hollow Oak", 14, covers = listOf(Wool, Dune, Piranesi)),
                shelf(4, "To Reread", 9, covers = listOf(Hobbit, Mistborn, Oathbringer)),
            ) + (5L..12L).map { shelf(it, "Shelf $it", it, covers = listOf(Dune)) },
        ),
    ),
    WidgetKind.Series to WidgetState.Loaded(
        WidgetData.Series(
            listOf(
                SeriesProgress(1, "Mistborn", listOf(Mistborn, Kings, Wool, Dune, Emma, Hobbit, Piranesi), setOf(Mistborn.uuid), setOf(Mistborn.uuid), Kings.uuid),
                SeriesProgress(2, "Stormlight Archive", listOf(Kings, Oathbringer, Poppy, Thorns), setOf(Kings.uuid), setOf(Kings.uuid, Oathbringer.uuid), Oathbringer.uuid),
            ),
        ),
    ),
)

/** One widget at every size it comes in, on the phone's grid, with the comps' own sample data. */
@Composable
private fun SizesShot(kind: WidgetKind, options: Map<String, String> = emptyMap()) {
    Shot {
        HomeScreenContent(
            uiState = HomeUiState(
                placements = pack(kind.sizes.map { HomeItem(kind, it, options) }),
                states = Data,
                viewer = Viewer,
            ),
            snackbarHostState = remember { SnackbarHostState() },
            intents = HomeIntents(),
        )
    }
}

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeCurrentReadSizes() = SizesShot(WidgetKind.CurrentRead)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeClubsSizes() = SizesShot(WidgetKind.Clubs)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeRequestsSizes() = SizesShot(WidgetKind.Requests)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeWishlistSizes() = SizesShot(WidgetKind.Wishlist)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeStatsSizes() = SizesShot(WidgetKind.Stats)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeLibrarySizes() = SizesShot(WidgetKind.Library)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeShelvesSizes() = SizesShot(WidgetKind.Shelves)

@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 940, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 820)
@Preview(name = "Dark360", widthDp = 360, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeSeriesSizes() = SizesShot(WidgetKind.Series)

/** Search and Scanner stop at 3×1, so one preview holds both. */
@PreviewTest
@Preview(name = "Dark412", widthDp = 412, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light360", widthDp = 360, heightDp = 560)
@Preview(name = "Dark360", widthDp = 360, heightDp = 560, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeShortcutsSizes() {
    Shot {
        HomeScreenContent(
            uiState = HomeUiState(
                placements = pack(WidgetSize.Strip.map { HomeItem(WidgetKind.Search, it) } + WidgetSize.Strip.map { HomeItem(WidgetKind.Scanner, it) }),
            ),
            snackbarHostState = remember { SnackbarHostState() },
            intents = HomeIntents(),
        )
    }
}

private val StartingSet = listOf(
    HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
    HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Requests, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Wishlist, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne),
)

@Composable
private fun StartingSetShot() {
    Shot {
        HomeScreenContent(
            uiState = HomeUiState(placements = pack(StartingSet), states = Data, viewer = Viewer, wash = Kings),
            snackbarHostState = remember { SnackbarHostState() },
            intents = HomeIntents(),
        )
    }
}

/** The Starting Set on a 360dp phone, every widget loaded: the narrowest cells the grid gives its widgets. */
@PreviewTest
@Preview(name = "Light360", widthDp = 360, heightDp = 720)
@Preview(name = "Dark360", widthDp = 360, heightDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeStartingSetLoaded360() = StartingSetShot()

/** The same at 1.3× the font size, which is what a reader who has turned the system font up sees. */
@PreviewTest
@Preview(name = "Dark360LargeFont", widthDp = 360, heightDp = 860, fontScale = 1.3f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeStartingSetLargeFont() = StartingSetShot()
