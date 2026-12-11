package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.omnibus.omnibus.di.TimeSource
import com.omnibus.omnibus.feature.bookdetail.BookDetailSection
import com.omnibus.omnibus.feature.bookdetail.BookDetailTab
import com.omnibus.omnibus.feature.bookdetail.BookDetailUIState
import com.omnibus.omnibus.feature.bookdetail.bounds
import com.omnibus.omnibus.feature.bookdetail.scrollTo
import com.omnibus.omnibus.feature.bookdetail.setDetailScreen
import com.omnibus.omnibus.feature.bookdetail.slots.BookDetailSlots
import com.omnibus.omnibus.feature.bookdetail.tabs.BookDetailTabsTestTags
import com.omnibus.omnibus.feature.bookdetail.testDetailBook
import com.omnibus.omnibus.feature.bookdetail.ui.BookDetailTestTags
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Where a jump lands on the real book page: under the pinned tab strip, not at the scroll area's bottom edge behind the
 * action bar and the bottom bars.
 */
class HighlightsJumpScrollTest {

    @get:Rule
    val rule = createComposeRule()

    private val page = ScrollState(0)

    /** The Highlights tab's section: the tab over a real ViewModel, scrolling through the page's tab controller. */
    private fun section(highlights: FakeHighlights, progress: FakeProgress) = BookDetailSection { context, modifier ->
        val viewModel = remember {
            HighlightsViewModel(TAB_BOOK_UUID, hasEpub = true, hasPdf = false, highlights, progress, TimeSource { TAB_NOW_MILLIS })
        }
        LaunchedEffect(viewModel) { viewModel.reload(1) }
        val state by viewModel.uiState.collectAsState()
        val handlers = remember(viewModel, context.tabs) { viewModel.handlers(scrollTo = context.tabs::scrollToElement) }
        HighlightsContent(state, handlers, modifier)
    }

    private fun openHighlightsTab(highlights: FakeHighlights, progress: FakeProgress) {
        rule.setDetailScreen(
            BookDetailUIState(book = testDetailBook(), isLoading = false),
            slots = BookDetailSlots(highlightsSections = listOf(section(highlights, progress))),
            scrollState = page,
        )
        rule.onNodeWithTag(BookDetailTabsTestTags.tab(BookDetailTab.Highlights)).performClick()
        rule.waitForIdle()
    }

    /**
     * Scrolls the page until [tag]'s node sits just under where the strip pins. The bars draw over the page, so a node
     * scrolled only to the viewport's edge can sit behind the action bar, which takes the tap.
     */
    private fun scrollUnderTheStrip(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        val pinnedBottom = rule.onNodeWithTag(BookDetailTestTags.TOP_BAR).bounds().bottom +
            rule.onNodeWithTag(BookDetailTabsTestTags.STRIP).bounds().height
        rule.scrollTo(page, page.value + (rule.onNodeWithTag(tag).bounds().top - pinnedBottom).roundToInt())
        assertVisibleBetweenStripAndActionBar(tag)
    }

    private fun jumpTo(column: Int) {
        scrollUnderTheStrip(HighlightsTestTags.JUMP)
        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()
        // The menu scrolls when it holds more chapters than the window fits.
        rule.onNodeWithTag(HighlightsTestTags.jumpItem(column)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    /** Fails unless [tag]'s node sits wholly between the pinned strip and the action bar. */
    private fun assertVisibleBetweenStripAndActionBar(tag: String) {
        val node = rule.onNodeWithTag(tag).bounds()
        val strip = rule.onNodeWithTag(BookDetailTabsTestTags.STRIP).bounds()
        val action = rule.onNodeWithTag(BookDetailTestTags.ACTION_AREA).bounds()
        assertTrue("$tag starts at ${node.top}, above the strip's bottom ${strip.bottom}", node.top >= strip.bottom - 1f)
        assertTrue("$tag ends at ${node.bottom}, below the action bar's top ${action.top}", node.bottom <= action.top + 1f)
    }

    @Test
    fun aJumpToAChapterFarBelow_landsItsHeaderUnderThePinnedStrip() {
        val book = List(25) { tabHighlight(it + 1L, spine = it) }
        openHighlightsTab(FakeHighlights(book), FakeProgress(chaptersOf(25)))

        jumpTo(12)

        assertVisibleBetweenStripAndActionBar(HighlightsTestTags.rowHeader(RowKey.Chapter(12)))
    }

    @Test
    fun aJumpToAFoldedChapter_landsItsHeaderInView() {
        // Forty highlights: the open rule leaves one chapter open and folds the rest.
        val book = List(40) { tabHighlight(it + 1L, spine = it / 2) }
        openHighlightsTab(FakeHighlights(book), FakeProgress(chaptersOf(20)))

        jumpTo(15)

        assertVisibleBetweenStripAndActionBar(HighlightsTestTags.rowHeader(RowKey.Chapter(15)))
    }

    @Test
    fun aJumpInTheAllView_landsTheColumnsFirstCardInView() {
        val book = List(60) { tabHighlight(it + 1L, spine = if (it < 50) 0 else 2) }
        openHighlightsTab(FakeHighlights(book), FakeProgress())
        scrollUnderTheStrip(HighlightsTestTags.VIEW_ALL)
        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()
        rule.waitForIdle()

        jumpTo(2)

        assertVisibleBetweenStripAndActionBar(HighlightsTestTags.row(51))
    }
}
