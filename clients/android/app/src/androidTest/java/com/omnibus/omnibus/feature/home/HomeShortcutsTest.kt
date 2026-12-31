package com.omnibus.omnibus.feature.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.widgets.SEARCH_PLACEHOLDER_TAG
import com.omnibus.omnibus.feature.home.widgets.SHORTCUT_NAME_TAG
import com.omnibus.omnibus.feature.home.widgets.ScannerWidget
import com.omnibus.omnibus.feature.home.widgets.SearchWidget
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The Search and Scanner shortcuts: what they say at each size, and where a tap goes. */
class HomeShortcutsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun string(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun setScanner(size: WidgetSize, onOpenScanner: () -> Unit = {}) = rule.setContent {
        OmnibusTheme { ScannerWidget(HomeItem(WidgetKind.Scanner, size), HomeIntents(onOpenScanner = onOpenScanner)) }
    }

    private fun setSearch(size: WidgetSize, onOpenSearch: () -> Unit = {}) = rule.setContent {
        OmnibusTheme { SearchWidget(HomeItem(WidgetKind.Search, size), HomeIntents(onOpenSearch = onOpenSearch)) }
    }

    // Scenario: home-widgets › Scanner tapped
    @Test
    fun tappingScannerOpensTheScanner() {
        var opened = 0
        setScanner(WidgetSize.TwoByOne) { opened++ }

        rule.onNodeWithContentDescription(string(R.string.home_scanner_button)).performClick()

        assertEquals(1, opened)
    }

    @Test
    fun scannerAtOneByOneIsItsIconAndNameWithoutItsLine() {
        setScanner(WidgetSize.OneByOne)

        rule.onAllNodesWithText(string(R.string.home_scanner_line)).assertCountEquals(0)
        rule.onNodeWithTag(SHORTCUT_NAME_TAG, useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription(string(R.string.home_scanner_button)).assertExists()
    }

    @Test
    fun tappingScannerAtOneByOneOpensTheScanner() {
        var opened = 0
        setScanner(WidgetSize.OneByOne) { opened++ }

        rule.onNodeWithContentDescription(string(R.string.home_scanner_button)).performClick()

        assertEquals(1, opened)
    }

    @Test
    fun scannerFromTwoByOneSaysWhatItDoes() {
        setScanner(WidgetSize.TwoByOne)

        rule.onAllNodesWithText(string(R.string.home_scanner_line)).assertCountEquals(1)
    }

    @Test
    fun tappingSearchOpensSearch() {
        var opened = 0
        setSearch(WidgetSize.TwoByOne) { opened++ }

        rule.onNodeWithContentDescription(string(R.string.search_field_label)).performClick()

        assertEquals(1, opened)
    }

    @Test
    fun searchAtOneByOneIsItsIconAndNameWithoutItsField() {
        setSearch(WidgetSize.OneByOne)

        rule.onAllNodesWithTag(SEARCH_PLACEHOLDER_TAG, useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithTag(SHORTCUT_NAME_TAG, useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription(string(R.string.search_field_label)).assertExists()
    }

    @Test
    fun searchFromTwoByOneShowsItsFieldWithItsPlaceholder() {
        setSearch(WidgetSize.TwoByOne)

        rule.onAllNodesWithTag(SEARCH_PLACEHOLDER_TAG, useUnmergedTree = true).assertCountEquals(1)
    }
}
