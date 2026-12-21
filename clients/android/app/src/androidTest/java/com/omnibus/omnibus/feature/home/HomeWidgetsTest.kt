package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.Book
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
import com.omnibus.omnibus.feature.home.widgets.ARRIVED_MARK_TAG
import com.omnibus.omnibus.feature.home.widgets.HomeWidget
import com.omnibus.omnibus.feature.home.widgets.headerTag
import com.omnibus.omnibus.feature.home.widgets.nudgeTag
import com.omnibus.omnibus.feature.home.widgets.retryTag
import com.omnibus.omnibus.feature.home.widgets.widgetTag
import com.omnibus.omnibus.feature.library.ui.ContinueTestTags
import com.omnibus.omnibus.feature.requests.requestWording
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import java.text.NumberFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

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

    /** One widget in a cell of its size, each cell no wider than a 360dp phone gives. */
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

    // Scenario: home-widgets › Two books in progress
    @Test
    fun twoBooksInProgressShowTheLatestWithTwoDotsAndASwipeShowsTheOther() {
        show(
            HomeItem(WidgetKind.CurrentRead, WidgetSize.TwoByOne),
            WidgetData.CurrentRead(listOf(resumePoint(Dune), resumePoint(book("emma", "Emma")))),
        )

        rule.onNodeWithText("Dune").assertIsDisplayed()
        rule.onAllNodesWithText("Emma").assertCountEquals(0)
        rule.onNodeWithTag(ContinueTestTags.dot(0)).assertExists()
        rule.onNodeWithTag(ContinueTestTags.dot(1)).assertExists()
        rule.onAllNodesWithTag(ContinueTestTags.dot(2)).assertCountEquals(0)

        rule.onNodeWithTag(widgetTag(WidgetKind.CurrentRead)).performTouchInput { swipeLeft() }
        rule.waitForIdle()

        rule.onNodeWithText("Emma").assertIsDisplayed()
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

        rule.onNodeWithText(string(R.string.requests_list_add)).assertIsDisplayed()
    }

    // Scenario: home-widgets › Book arrived
    @Test
    fun aWishedBookTheLibraryNowHoldsCarriesTheArrivedMark() {
        show(
            HomeItem(WidgetKind.Wishlist, WidgetSize.ThreeByOne),
            WidgetData.Wishlist(listOf(WantedBook(Dune, arrived = true), WantedBook(book("emma", "Emma"), arrived = false))),
        )

        val dune = "Dune, ${string(R.string.home_wishlist_arrived)}"
        rule.onNodeWithContentDescription(dune).assertExists()
        rule.onNodeWithContentDescription("Emma").assertExists()
        // The mark is on Dune's cover and on no other.
        rule.onNode(hasTestTag(ARRIVED_MARK_TAG) and hasAnyAncestor(hasContentDescription(dune)), useUnmergedTree = true).assertExists()
        rule.onAllNodesWithTag(ARRIVED_MARK_TAG, useUnmergedTree = true).assertCountEquals(1)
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

        // The header names the widget; the pie says the total and, since the key has no words, each group.
        rule.onNodeWithText(string(R.string.home_widget_requests)).assertExists()
        rule.onNodeWithContentDescription("3", substring = true).assertExists()
    }

    @Test
    fun aWiderRequestsWidgetNamesEveryGroupInItsLegendAndTheTotalOnItsPie() {
        val wording = requestWording(InstrumentationRegistry.getInstrumentation().targetContext.resources)
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.TwoByOne),
            WidgetData.Requests(RequestSummary(looking = 3, choose = 1, chosen = 0, onItsWay = 2, ready = 7, stuck = 4, cancelled = 0), emptyList()),
            viewer = RequestViewer(id = 1, canStart = true, canChoose = true),
        )

        rule.onNodeWithContentDescription("17").assertExists()
        listOf(wording.groupNeedsYou to 1, wording.groupOnItsWay to 2, wording.groupLooking to 3, wording.groupStuck to 4, wording.groupReady to 7).forEach { (group, count) ->
            rule.onNodeWithText("$count ${group.lowercase()}").assertExists()
        }
    }

    @Test
    fun aThreeByOneRequestsWidgetShowsTheNewestRequestBesideItsPie() {
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.ThreeByOne),
            WidgetData.Requests(Counts, listOf(request(Dune))),
            viewer = RequestViewer(id = 1, canStart = true, canChoose = false),
        )

        rule.onNodeWithText("Dune").assertIsDisplayed()
    }

    @Test
    fun aThreeByOneRequestsWidgetOnA360dpPhoneCutsNoTextItDraws() {
        val onItsWay = request(Dune).let { it.copy(request = it.request.copy(state = RequestState.OnItsWay, progress = 0.68)) }
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.ThreeByOne),
            WidgetData.Requests(RequestSummary(looking = 1, choose = 1, chosen = 0, onItsWay = 2, ready = 2, stuck = 1, cancelled = 0), listOf(onItsWay)),
            viewer = RequestViewer(id = 1, canStart = true, canChoose = true),
        )

        val card = rule.onNodeWithTag(widgetTag(WidgetKind.Requests), useUnmergedTree = true).fetchSemanticsNode()
        val cut = card.descendants().filter { node -> node.textLayout()?.let { layout -> (0 until layout.lineCount).any(layout::isLineEllipsized) } == true }

        assertTrue("These are cut with an ellipsis: " + cut.joinToString { "${it.config}" }, cut.isEmpty())
    }

    @Test
    fun aLibraryWithNoBooksNudgesToOpenTheLibrary() {
        var opened = 0
        show(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne), WidgetData.Library(0, null, emptyList()), intents = HomeIntents(onOpenLibrary = { opened++ }))

        rule.onNodeWithTag(nudgeTag(WidgetKind.Library)).performClick()

        assertEquals(1, opened)
    }

    @Test
    fun aReaderWhoCanStartRequestsWithNoneIsInvitedToStartOne() {
        var started = 0
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.TwoByOne),
            WidgetData.Requests(RequestSummary(0, 0, 0, 0, 0, 0, 0), emptyList()),
            viewer = RequestViewer(id = 1, canStart = true, canChoose = false),
            intents = HomeIntents(onAddRequest = { started++ }),
        )

        rule.onNodeWithText(string(R.string.home_requests_empty)).assertIsDisplayed()
        rule.onNodeWithTag(nudgeTag(WidgetKind.Requests)).performClick()

        assertEquals(1, started)
    }

    @Test
    fun aReaderWhoCantStartRequestsWithNoneIsNotInvitedToStartOne() {
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.TwoByOne),
            WidgetData.Requests(RequestSummary(0, 0, 0, 0, 0, 0, 0), emptyList()),
            viewer = RequestViewer(id = 1, canStart = false, canChoose = false),
        )

        rule.onNodeWithText(string(R.string.home_requests_empty_neutral)).assertIsDisplayed()
        rule.onAllNodesWithText(string(R.string.home_requests_empty)).assertCountEquals(0)
    }

    @Test
    fun aListedRequestIsAtLeast32dpTallSoItCanBeTapped() {
        show(
            HomeItem(WidgetKind.Requests, WidgetSize.TwoByTwo),
            WidgetData.Requests(Counts, listOf(request(Dune))),
            viewer = RequestViewer(id = 1, canStart = true, canChoose = false),
        )

        rule.onNodeWithText("Dune", useUnmergedTree = true).onParent().assertHeightIsAtLeast(32.dp)
    }

    @Test
    fun aLibraryAtTwoByOneNamesItsBookCountAboveItsCovers() {
        show(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne), WidgetData.Library(1284, null, listOf(Dune)))

        val books = InstrumentationRegistry.getInstrumentation().targetContext.resources
            .getQuantityString(R.plurals.home_library_books, 1284, NumberFormat.getIntegerInstance().format(1284))
        rule.onNodeWithText(books).assertIsDisplayed()
    }

    @Test
    fun aOneByOneCurrentReadNamesItsBook() {
        show(HomeItem(WidgetKind.CurrentRead, WidgetSize.OneByOne), WidgetData.CurrentRead(listOf(resumePoint(Dune))))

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

    private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

    private fun SemanticsNode.textLayout(): TextLayoutResult? {
        val results = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.firstOrNull()
    }

    private companion object {
        /** The cell a 360dp phone gives, so a widget is drawn at the size it has on a real screen. */
        val CELL = cellSize(360.dp)
        val GUTTER = HomeGutter
    }
}
