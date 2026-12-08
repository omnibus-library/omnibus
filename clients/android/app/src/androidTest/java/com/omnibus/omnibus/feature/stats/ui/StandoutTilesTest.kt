package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.omnibus.omnibus.feature.stats.Standout
import com.omnibus.omnibus.feature.stats.StandoutTile
import com.omnibus.omnibus.feature.stats.Standouts
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Too long for two lines at any width a tile can have. */
private val VERY_LONG_TITLE = List(60) { "Winding" }.joinToString(" ")

private fun tile(standout: Standout, headline: String, detail: String = "897 pages", lead: Boolean = false) =
    StandoutTile(standout = standout, headline = headline, detail = detail, lead = lead)

private val dune = tile(Standout.LongestBook, "Dune", lead = true)

private val anyTile = SemanticsMatcher("is a standout tile") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(StandoutsTestTags.TILE) == true
}

/** The standout tiles' lines, semantics and note. How they look is covered by StandoutsScreenshotTest. */
class StandoutTilesTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setTiles(standouts: Standouts?) {
        rule.setContent {
            OmnibusTheme {
                ProvideStatsSurface(recapCardSurface()) {
                    Column(Modifier.fillMaxWidth()) {
                        StatsGrid { StandoutTiles(standouts) }
                        FastestReadNote(standouts)
                    }
                }
            }
        }
    }

    /** Each of [tiles] the full width of the window, one under the other, so all of them are as wide. */
    private fun setStacked(vararg tiles: StandoutTile) {
        rule.setContent {
            OmnibusTheme {
                ProvideStatsSurface(recapCardSurface()) {
                    Column(Modifier.fillMaxWidth()) {
                        tiles.forEach { StandoutTileView(it, Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }

    private fun heightOf(standout: Standout): Float =
        rule.boundsOf(StandoutsTestTags.TILE + standout.name).let { it.bottom.value - it.top.value }

    @Test
    fun wrapsALongHeadlineOntoASecondLine() {
        setStacked(
            tile(Standout.LongestBook, "Dune"),
            tile(Standout.ShortestBook, VERY_LONG_TITLE),
        )

        val oneLine = heightOf(Standout.LongestBook)
        val long = heightOf(Standout.ShortestBook)
        assertTrue("The long headline's tile, $long tall, is no taller than a one-line one, $oneLine", long > oneLine)
    }

    @Test
    fun stopsAHeadlineAtTwoLines() {
        setStacked(
            tile(Standout.LongestBook, "Dune\nDune"),
            tile(Standout.ShortestBook, VERY_LONG_TITLE),
        )

        assertEquals(heightOf(Standout.LongestBook), heightOf(Standout.ShortestBook), 1f)
    }

    @Test
    fun showsNoTilesWithoutStandouts() {
        setTiles(Standouts(tiles = emptyList(), fastestReadNote = false))

        rule.onAllNodes(anyTile).assertCountEquals(0)
    }

    @Test
    fun readsATileAsItsLabelHeadlineAndDetail() {
        setTiles(Standouts(tiles = listOf(dune), fastestReadNote = false))

        rule.onNodeWithTag(StandoutsTestTags.TILE + "LongestBook")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Longest book, Dune, 897 pages")))
    }

    @Test
    fun readsNoPartOfATileOnItsOwn() {
        setTiles(Standouts(tiles = listOf(dune), fastestReadNote = false))

        rule.onAllNodesWithText("Dune").assertCountEquals(0)
        rule.onAllNodesWithText("LONGEST BOOK").assertCountEquals(0)
    }

    @Test
    fun givesATileNoClickAction() {
        setTiles(Standouts(tiles = listOf(dune), fastestReadNote = false))

        rule.onNodeWithTag(StandoutsTestTags.TILE + "LongestBook")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }

    @Test
    fun showsTheNoteWithFastestRead() {
        setTiles(Standouts(tiles = listOf(tile(Standout.FastestRead, "The Hunger Games", "in a day", true)), true))

        rule.onNodeWithText(
            "Fastest read counts days from your first tracked session, over books with at least 30 m of recorded " +
                "time — reading done before tracking, or on a device that reports nothing, can only make a book " +
                "look faster than it was.",
        ).assertIsDisplayed()
    }

    @Test
    fun showsNoNoteWithoutFastestRead() {
        setTiles(Standouts(tiles = listOf(dune), fastestReadNote = false))

        rule.onAllNodesWithTag(StandoutsTestTags.NOTE).assertCountEquals(0)
    }

    @Test
    fun labelsAllEightTilesWhileLoading() {
        setTiles(null)

        listOf(
            "LONGEST BOOK", "SHORTEST BOOK", "FASTEST READ", "LONGEST SITTING",
            "BIGGEST DAY", "BUSIEST WEEK", "MOST-READ AUTHOR", "MOST-READ SUBJECT",
        ).forEach { rule.onNodeWithText(it).assertExists() }
    }
}
