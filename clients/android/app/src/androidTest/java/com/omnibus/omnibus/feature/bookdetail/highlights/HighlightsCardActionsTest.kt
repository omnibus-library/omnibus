package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.HighlightDeleteResult
import com.omnibus.omnibus.data.highlights.HighlightError
import com.omnibus.omnibus.data.highlights.HighlightRecolorResult
import org.junit.Rule
import org.junit.Test

/** The card menu's recolour and delete, over a real ViewModel: what the reader sees once the repository answers. */
class HighlightsCardActionsTest {

    @get:Rule
    val rule = createComposeRule()

    private val book = listOf(
        tabHighlight(1, spine = 0, color = HighlightColor.Amber),
        tabHighlight(2, spine = 1, color = HighlightColor.Amber),
    )

    private fun setTab(highlights: FakeHighlights) = rule.setHighlightsTab(highlights) { row, viewModel ->
        HighlightRowActions(
            row,
            onOpenInBook = {},
            onQuoteCard = {},
            onCopy = {},
            onShare = {},
            onRecolor = { viewModel.recolor(row.id, it) },
            onDelete = { viewModel.askDelete(row.id) },
        )
    }

    private fun openMenuOfRow(index: Int) = rule.onAllNodesWithTag(HighlightsTestTags.ACTIONS)[index].performClick()

    @Test
    fun recolouring_changesTheRowsRibbonOnceTheRepositoryConfirms() {
        setTab(FakeHighlights(book))

        openMenuOfRow(0)
        rule.onNodeWithTag(HighlightsTestTags.swatch(HighlightColor.Rose)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.row(1)).assert(hasContentDescription("Rose highlight"))
        rule.onNodeWithTag(HighlightsTestTags.row(2)).assert(hasContentDescription("Amber highlight"))
    }

    @Test
    fun aFailedRecolour_keepsTheColour() {
        val highlights = FakeHighlights(book).apply { onRecolor = { _, _ -> HighlightRecolorResult.Failed(HighlightError.Unreachable) } }
        setTab(highlights)

        openMenuOfRow(0)
        rule.onNodeWithTag(HighlightsTestTags.swatch(HighlightColor.Rose)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.row(1)).assert(hasContentDescription("Amber highlight"))
    }

    @Test
    fun delete_asksFirst_andRemovesTheRowOnlyOnceConfirmed() {
        setTab(FakeHighlights(book))

        openMenuOfRow(0)
        rule.onNodeWithTag(HighlightsTestTags.MENU_DELETE).performClick()
        rule.onNodeWithTag(HighlightsTestTags.DELETE_CONFIRM).assertIsDisplayed()
        rule.onNodeWithTag(HighlightsTestTags.row(1)).assertIsDisplayed()

        rule.onNodeWithTag(HighlightsTestTags.DELETE_CONFIRM).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithTag(HighlightsTestTags.row(1)).assertCountEquals(0)
        rule.onAllNodesWithTag(HighlightsTestTags.DELETE_CONFIRM).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.row(2)).assertIsDisplayed()
    }

    @Test
    fun cancellingTheQuestion_keepsTheRow() {
        setTab(FakeHighlights(book))

        openMenuOfRow(0)
        rule.onNodeWithTag(HighlightsTestTags.MENU_DELETE).performClick()
        rule.onNodeWithTag(HighlightsTestTags.DELETE_CANCEL).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithTag(HighlightsTestTags.DELETE_CONFIRM).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.row(1)).assertIsDisplayed()
    }

    @Test
    fun aFailedDelete_keepsTheRow_andClosesTheQuestion() {
        val highlights = FakeHighlights(book).apply { onDelete = { HighlightDeleteResult.Failed(HighlightError.Http(500)) } }
        setTab(highlights)

        openMenuOfRow(0)
        rule.onNodeWithTag(HighlightsTestTags.MENU_DELETE).performClick()
        rule.onNodeWithTag(HighlightsTestTags.DELETE_CONFIRM).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.row(1)).assertIsDisplayed()
        rule.onAllNodesWithTag(HighlightsTestTags.DELETE_CONFIRM).assertCountEquals(0)
    }
}
