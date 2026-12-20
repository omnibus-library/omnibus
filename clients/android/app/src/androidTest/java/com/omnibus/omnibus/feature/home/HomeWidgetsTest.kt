package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.library.Shelf
import com.omnibus.omnibus.data.library.ShelfKind
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.data.library.ShelfVisibility
import com.omnibus.omnibus.data.requests.BookRequest
import com.omnibus.omnibus.data.requests.NobodyViewer
import com.omnibus.omnibus.data.requests.RequestKind
import com.omnibus.omnibus.data.requests.RequestListing
import com.omnibus.omnibus.data.requests.RequestState
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.data.wishlist.WantedBook
import com.omnibus.omnibus.feature.home.widgets.HomeWidget
import com.omnibus.omnibus.feature.home.widgets.headerTag
import com.omnibus.omnibus.feature.home.widgets.nudgeTag
import com.omnibus.omnibus.feature.home.widgets.retryTag
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private fun book(uuid: String, title: String) = Book(
    id = 1,
    uniqueIdentifier = uuid,
    filename = "$title.epub",
    title = title,
    creators = listOf(Creator(name = "Author", role = null, fileAs = null, id = null)),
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

private val Dune = book("dune", "Dune")

private fun request(book: Book) = RequestListing(
    request = BookRequest(
        id = 1, bookUuid = book.uuid, userId = 1, kind = RequestKind.Ebook, state = RequestState.Looking,
        stuckReason = null, stuckDetail = null, chosenResultId = null, createdAt = 0, updatedAt = 0, progress = null,
        expectedDoneAt = null, cancelAt = null, cancelledBy = null, note = null, coverOffer = null, versions = emptyList(),
    ),
    book = book,
    requesterName = "Jordan",
    requesterHasAvatar = false,
    cancelledByName = null,
)

private val Counts = RequestSummary(looking = 2, choose = 0, chosen = 0, onItsWay = 1, ready = 0, stuck = 0, cancelled = 0)

/** The widgets Home draws from loaded data: what a tap on each part does, and what each says to a screen reader. */
class HomeWidgetsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun string(id: Int, vararg args: Any): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    /** One widget in a cell of its size, each cell narrower than any window a test runs in. */
    private fun show(
        item: HomeItem,
        data: WidgetData?,
        viewer: RequestViewer = NobodyViewer,
        intents: HomeIntents = HomeIntents(),
        state: WidgetState<WidgetData> = data?.let { WidgetState.Loaded(it) } ?: WidgetState.Failed,
    ) = rule.setContent {
        OmnibusTheme {
            Box(Modifier.width(CELL * item.size.columns + GUTTER * (item.size.columns - 1)).height(CELL * item.size.rows + GUTTER * (item.size.rows - 1))) {
                HomeWidget(item, state, viewer, intents)
            }
        }
    }

    // Scenario: home-screen › Header
    @Test
    fun tappingAHeaderOpensItsArea() {
        var opened = 0
        show(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne), WidgetData.Clubs(listOf(Club(1, "Tuesday", 5, Dune, emptyList()))), intents = HomeIntents(onOpenClubs = { opened++ }))

        rule.onNodeWithTag(headerTag(WidgetKind.Clubs)).performClick()

        assertEquals(1, opened)
    }

    // Scenario: home-screen › Item
    @Test
    fun tappingAShelfOpensThatShelf() {
        val opened = mutableListOf<Long>()
        val shelves = (1L..3L).map { ShelfPreview(Shelf(it, 1, "me", ShelfKind.Manual, "Shelf $it", ShelfVisibility.Private, null, 4), emptyList()) }
        show(HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne), WidgetData.Shelves(shelves), intents = HomeIntents(onOpenShelf = { opened += it }))

        rule.onNodeWithText("Shelf 2").performClick()

        assertEquals(listOf(2L), opened)
    }

    // Scenario: home-screen › Empty widget
    @Test
    fun aReaderInNoClubGetsANudgeThatOpensClubs() {
        var opened = 0
        show(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne), WidgetData.Clubs(emptyList()), intents = HomeIntents(onOpenClubs = { opened++ }))

        rule.onNodeWithText(string(R.string.home_clubs_empty)).assertIsDisplayed()
        rule.onNodeWithTag(nudgeTag(WidgetKind.Clubs)).performClick()

        assertEquals(1, opened)
    }

    // Scenario: home-widgets › Nothing in progress
    @Test
    fun nothingInProgressShowsANudgeThatOpensTheLibrary() {
        var opened = 0
        show(HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo), WidgetData.CurrentRead(emptyList()), intents = HomeIntents(onOpenLibrary = { opened++ }))

        rule.onNodeWithTag(nudgeTag(WidgetKind.CurrentRead)).performClick()

        assertEquals(1, opened)
    }

    // Scenario: home-widgets › Reader who can't request
    @Test
    fun aReaderWhoCantStartRequestsSeesTheCountsAndTheListButNoRequestButton() {
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.TwoByTwo),
            WidgetData.Requests(Counts, listOf(request(Dune))),
            viewer = RequestViewer(id = 1, canStart = false, canChoose = false),
        )

        rule.onNodeWithContentDescription("3", substring = true).assertExists()
        rule.onNodeWithText("Dune").assertExists()
        rule.onAllNodesWithText(string(R.string.requests_list_add)).assertCountEquals(0)
    }

    @Test
    fun aReaderWhoCanStartRequestsSeesTheRequestButton() {
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.TwoByTwo),
            WidgetData.Requests(Counts, listOf(request(Dune))),
            viewer = RequestViewer(id = 1, canStart = true, canChoose = false),
        )

        rule.onNodeWithText(string(R.string.requests_list_add)).assertExists()
    }

    // Scenario: home-widgets › Book arrived
    @Test
    fun aWishedBookTheLibraryNowHoldsCarriesTheArrivedMark() {
        show(
            HomeItem(WidgetKind.Wishlist, WidgetSize.ThreeByOne),
            WidgetData.Wishlist(listOf(WantedBook(Dune, arrived = true), WantedBook(book("emma", "Emma"), arrived = false))),
        )

        rule.onNodeWithContentDescription(string(R.string.home_wishlist_arrived), substring = true).assertExists()
        rule.onNodeWithContentDescription("Emma").assertExists()
    }

    @Test
    fun aLibraryCoverIsNamedByItsBookAndOpensIt() {
        val opened = mutableListOf<String>()
        show(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne), WidgetData.Library(10, 2, listOf(Dune)), intents = HomeIntents(onOpenBook = { opened += it }))

        rule.onNodeWithContentDescription("Dune").performClick()

        assertEquals(listOf("dune"), opened)
    }

    @Test
    fun aClubsCoverIsNamedByItsBookAndOpensIt() {
        val opened = mutableListOf<String>()
        show(
            HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
            WidgetData.Clubs(listOf(Club(1, "Tuesday", 5, Dune, emptyList()))),
            intents = HomeIntents(onOpenBook = { opened += it }),
        )

        rule.onNodeWithContentDescription("Dune").performClick()

        assertEquals(listOf("dune"), opened)
    }

    @Test
    fun aOneByOneRequestsWidgetNamesItselfAndItsTotal() {
        show(HomeItem(WidgetKind.Requests, WidgetSize.OneByOne), WidgetData.Requests(Counts, emptyList()))

        rule.onNodeWithContentDescription(string(R.string.home_widget_requests), substring = true).assertExists()
        rule.onNodeWithContentDescription("3", substring = true).assertExists()
    }

    @Test
    fun aOneByOneCurrentReadNamesItsBook() {
        val record = ProgressRecord(Dune.uuid, ProgressFormat.Reading, null, null, 10.0, 0, null, null, null, null)
        show(HomeItem(WidgetKind.CurrentRead, WidgetSize.OneByOne), WidgetData.CurrentRead(listOf(ResumePoint(record, Dune, null, null, null))))

        rule.onNodeWithContentDescription("Dune").assertExists()
    }

    @Test
    fun aFailedWidgetsRetryNamesTheWidget() {
        var retried = 0
        show(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne), data = null, intents = HomeIntents(onRetry = { retried++ }))

        rule.onNodeWithContentDescription(string(R.string.home_widget_library), substring = true).performClick()
        rule.onNodeWithTag(retryTag(WidgetKind.Library)).assertExists()

        assertEquals(1, retried)
    }

    private companion object {
        val CELL = 96.dp
        val GUTTER = 12.dp
    }
}
