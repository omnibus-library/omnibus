package com.omnibus.omnibus.feature.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A results section's "See all" link, for every section that has one. Each row's own semantics are in its row test. */
class SearchSectionBlockTest {

    @get:Rule
    val rule = createComposeRule()

    private var kind by mutableStateOf(SearchSectionKind.Authors)

    private fun setBlock(total: Int, shown: Int) {
        rule.setContent {
            OmnibusTheme {
                key(kind) { SearchSectionBlock(kind = kind, total = total, shown = shown, onSeeAll = {}) {} }
            }
        }
    }

    // #354 TC-10, #353 TC-10, #355 TC-10, #352 TC-13
    @Test
    fun offersSeeAllWithTheTotalWhenMoreThanTheRowsShownExist() {
        setBlock(total = 9, shown = 5)

        listOf(
            SearchSectionKind.Authors to "See all 9 authors",
            SearchSectionKind.Genres to "See all 9 genres",
            SearchSectionKind.Series to "See all 9 series",
            SearchSectionKind.Tags to "See all 9 tags",
        ).forEach { (section, link) ->
            rule.runOnIdle { kind = section }

            rule.onNodeWithContentDescription(link).assertIsDisplayed()
        }
    }

    // #354 TC-10, #353 TC-10, #355 TC-10, #352 TC-13
    @Test
    fun hasNoSeeAllWhenEveryRowIsShown() {
        setBlock(total = 5, shown = 5)

        // The section's heading is drawn, so a missing link isn't a block that never drew.
        assertEquals("the section's heading", 1, rule.onAllNodes(isHeading()).fetchSemanticsNodes().size)
        rule.onAllNodesWithContentDescription("See all", substring = true).assertCountEquals(0)
    }
}
