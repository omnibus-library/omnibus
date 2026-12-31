package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.clubs.ClubMember
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ResolvedPosition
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
import com.omnibus.omnibus.data.wishlist.WantedBook
import com.omnibus.omnibus.feature.home.widgets.HomeWidget
import com.omnibus.omnibus.feature.home.widgets.WidgetPadding
import com.omnibus.omnibus.feature.home.widgets.widgetTag
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private val Viewer = RequestViewer(id = 1, canStart = true, canChoose = true)

private val RequestCounts = RequestSummary(looking = 1, choose = 1, chosen = 0, onItsWay = 2, ready = 2, stuck = 1, cancelled = 0)

private fun SemanticsNode.textLayout(): TextLayoutResult? {
    val results = mutableListOf<TextLayoutResult>()
    config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
    return results.firstOrNull()
}

private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

/** Where the node was laid out, which a clipping parent doesn't cut down the way it does its bounds in the root. */
private fun SemanticsNode.laidOut(): Rect = Rect(positionInRoot, size.toSize())

/** [other] lies in this rectangle, give or take a pixel of rounding. */
private fun Rect.contains(other: Rect): Boolean =
    other.left >= left - 1f && other.top >= top - 1f && other.right <= right + 1f && other.bottom <= bottom + 1f

/** Whether a line of the node's text is cut with an ellipsis, which still lays out inside its card. */
private fun SemanticsNode.isEllipsized(): Boolean = textLayout()?.let { layout -> (0 until layout.lineCount).any(layout::isLineEllipsized) } == true

/**
 * Every widget at every size it comes in, on the narrowest cells a phone gives (360dp wide), with data that fills it: nothing
 * a widget draws may lie outside its card, since a card clips what overflows and the reader would lose it.
 */
@RunWith(Parameterized::class)
class HomeWidgetsFitTest(private val kind: WidgetKind, private val size: WidgetSize) {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun everythingTheWidgetDrawsIsInsideItsCard() {
        rule.setContent {
            OmnibusTheme {
                val cell = cellSize(360.dp)
                Box(Modifier.width(cell * size.columns + HomeGutter * (size.columns - 1)).height(cell * size.rows + HomeGutter * (size.rows - 1))) {
                    HomeWidget(HomeItem(kind, size), WidgetState.Loaded(data(kind)), Viewer, HomeIntents())
                }
            }
        }

        val card = rule.onNodeWithTag(widgetTag(kind), useUnmergedTree = true).fetchSemanticsNode()
        val drawn = card.descendants()
        val outside = drawn.filter { !card.laidOut().contains(it.laidOut()) }
        assertTrue("$kind at $size has nothing in its card", drawn.isNotEmpty())
        assertTrue(
            "$kind at $size lays out beyond its card ${card.laidOut()}: " + outside.joinToString { "${it.config} ${it.laidOut()}" },
            outside.isEmpty(),
        )
        // A parent that is too short squeezes its text rather than letting it out, so a line cut off at the bottom shows here.
        val squeezed = drawn.filter { it.textLayout()?.let { layout -> layout.size.height + 2 < layout.multiParagraph.height } == true }
        assertTrue("$kind at $size cuts off text: " + squeezed.joinToString { "${it.config}" }, squeezed.isEmpty())
        // The other widgets cut a long title with an ellipsis on purpose; Requests' key and newest request must stay whole.
        val ellipsized = drawn.filter { kind == WidgetKind.Requests && it.isEllipsized() }
        assertTrue("$kind at $size cuts text with an ellipsis: " + ellipsized.joinToString { "${it.config}" }, ellipsized.isEmpty())
    }

    companion object {
        /** Every widget but the hero, which is the Library's Continue card and draws itself. */
        @JvmStatic
        @Parameterized.Parameters(name = "{0} at {1}")
        fun cases(): List<Array<Any>> = WidgetKind.entries.flatMap { kind ->
            kind.sizes.filterNot { kind == WidgetKind.CurrentRead && it == WidgetSize.ThreeByTwo }.map { arrayOf<Any>(kind, it) }
        }

        private val Books = List(12) { book("book-$it", "Book number $it") }

        private fun listing(book: com.omnibus.omnibus.data.library.Book, state: RequestState, progress: Double? = null) = RequestListing(
            request = BookRequest(
                id = 1, bookUuid = book.uuid, userId = 1, kind = RequestKind.Ebook, state = state, stuckReason = null, stuckDetail = null,
                chosenResultId = null, createdAt = 0, updatedAt = 0, progress = progress, expectedDoneAt = null, cancelAt = null,
                cancelledBy = null, note = null, coverOffer = null, versions = emptyList(),
            ),
            book = book,
            requesterName = "Rowan",
            requesterHasAvatar = false,
            cancelledByName = null,
        )

        private fun data(kind: WidgetKind): WidgetData = when (kind) {
            WidgetKind.CurrentRead -> WidgetData.CurrentRead(
                Books.take(2).map { point ->
                    resumePoint(point).let { it.copy(record = it.record.copy(resolved = ResolvedPosition(31, 45, null, null, PositionConfidence.High))) }
                },
            )

            WidgetKind.Clubs -> WidgetData.Clubs(
                listOf(Club(1, "Hollow Oak Readers", 4, Books[1], listOf(ClubMember(1, 62), ClubMember(2, 48), ClubMember(3, 31), ClubMember(4, 12)))),
            )

            WidgetKind.Requests -> WidgetData.Requests(
                RequestCounts,
                listOf(listing(Books[2], RequestState.OnItsWay, 0.68), listing(Books[3], RequestState.Choose), listing(Books[4], RequestState.Looking)),
            )

            WidgetKind.Wishlist -> WidgetData.Wishlist(Books.take(8).mapIndexed { index, book -> WantedBook(book, arrived = index % 3 == 1) })
            WidgetKind.Stats -> sampleStats()
            WidgetKind.Library -> WidgetData.Library(12_284, 312, Books)

            WidgetKind.Shelves -> WidgetData.Shelves(
                (1L..6L).map { ShelfPreview(Shelf(it, 1, "rowan", ShelfKind.Manual, "Shelf number $it", ShelfVisibility.Private, null, 40 + it), Books.take(3).map { it.uuid }) },
            )

            WidgetKind.Series -> WidgetData.Series(
                listOf(
                    SeriesProgress(1, "Stormlight Archive", Books.take(7), setOf(Books[0].uuid), setOf(Books[0].uuid), Books[1].uuid),
                    SeriesProgress(2, "Mistborn", Books.drop(5).take(4), emptySet(), emptySet(), Books[5].uuid),
                ),
            )

            WidgetKind.Search, WidgetKind.Scanner -> WidgetData.Wishlist(emptyList())
        }
    }
}

/** Requests at 3×1 with no newest request beside it has the card's whole width for its key, so the key stays whole at a large font. */
class HomeRequestsKeyFitTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theKeyIsWholeAtALargeFontWithNoNewestRequestBesideIt() {
        rule.setContent {
            OmnibusTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                    val cell = cellSize(360.dp)
                    Box(Modifier.width(cell * 3 + HomeGutter * 2).height(cell)) {
                        val data = WidgetData.Requests(RequestCounts, emptyList())
                        HomeWidget(HomeItem(WidgetKind.Requests, WidgetSize.ThreeByOne), WidgetState.Loaded(data), Viewer, HomeIntents())
                    }
                }
            }
        }

        val card = rule.onNodeWithTag(widgetTag(WidgetKind.Requests), useUnmergedTree = true).fetchSemanticsNode()
        val ellipsized = card.descendants().filter { it.isEllipsized() }

        assertTrue("These are cut with an ellipsis: " + ellipsized.joinToString { "${it.config}" }, ellipsized.isEmpty())
    }
}

/** Library's 2×2 and 3×2 fill their card with covers, so at a large font on a 412dp phone none may be pushed past the card's padding. */
class HomeLibraryLargeFontFitTest {

    @get:Rule
    val rule = createComposeRule()

    private fun assertCoversStayInTheCard(size: WidgetSize) {
        rule.setContent {
            OmnibusTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                    val cell = cellSize(412.dp)
                    Box(Modifier.width(cell * size.columns + HomeGutter * (size.columns - 1)).height(cell * size.rows + HomeGutter * (size.rows - 1))) {
                        val data = WidgetData.Library(12_284, 312, List(12) { book("book-$it", "Book number $it") })
                        HomeWidget(HomeItem(WidgetKind.Library, size), WidgetState.Loaded(data), Viewer, HomeIntents())
                    }
                }
            }
        }

        val card = rule.onNodeWithTag(widgetTag(WidgetKind.Library), useUnmergedTree = true).fetchSemanticsNode()
        val content = card.laidOut().deflate(with(rule.density) { WidgetPadding.toPx() })
        val drawn = card.descendants()
        val outside = drawn.filter { !content.contains(it.laidOut()) }

        assertTrue("Library at $size has nothing in its card", drawn.isNotEmpty())
        assertTrue("Library at $size lays out beyond its padded card $content: " + outside.joinToString { "${it.config} ${it.laidOut()}" }, outside.isEmpty())
    }

    @Test
    fun theCoversOfATwoByTwoStayInsideItsPadding() = assertCoversStayInTheCard(WidgetSize.TwoByTwo)

    @Test
    fun theCoversOfAThreeByTwoStayInsideItsPadding() = assertCoversStayInTheCard(WidgetSize.ThreeByTwo)
}
