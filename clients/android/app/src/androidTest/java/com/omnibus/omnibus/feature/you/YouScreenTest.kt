package com.omnibus.omnibus.feature.you

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.omnibus.omnibus.feature.requests.RequestWording
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The You root's section list and its Start on Library row. */
class YouScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setYou(
        state: YouUIState,
        onOpenSection: (YouSection) -> Unit = {},
        onStartOnLibraryChange: (Boolean) -> Unit = {},
    ) = rule.setContent {
        OmnibusTheme {
            YouScreenContent(state, RequestWording(), onOpenSection = onOpenSection, onStartOnLibraryChange = onStartOnLibraryChange)
        }
    }

    // Scenario: home-screen › Requests off
    @Test
    fun withClubsAndRequestsOffTheirRowsAreGone() {
        setYou(YouUIState(showsRequests = false, clubsDisabled = true))

        rule.onAllNodesWithTag(YouScreenTestTags.row(YouSection.Clubs)).assertCountEquals(0)
        rule.onAllNodesWithTag(YouScreenTestTags.row(YouSection.Requests)).assertCountEquals(0)
        listOf(YouSection.Library, YouSection.Shelves, YouSection.Series, YouSection.Stats, YouSection.Wishlist).forEach {
            rule.onNodeWithTag(YouScreenTestTags.row(it)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun withEverythingOnEachSectionHasARowThatOpensIt() {
        val opened = mutableListOf<YouSection>()
        setYou(YouUIState(showsRequests = true), onOpenSection = { opened += it })

        YouSection.entries.forEach { rule.onNodeWithTag(YouScreenTestTags.row(it)).performScrollTo().performClick() }

        assertEquals(YouSection.entries.toList(), opened)
    }

    // Scenario: home-screen › Stats from You
    @Test
    fun tappingStatsOnYouOpensStats() {
        val opened = mutableListOf<YouSection>()
        setYou(YouUIState(showsRequests = false), onOpenSection = { opened += it })

        rule.onNodeWithTag(YouScreenTestTags.row(YouSection.Stats)).performScrollTo().performClick()

        assertEquals(listOf(YouSection.Stats), opened)
    }

    @Test
    fun startOnLibraryShowsItsSettingAndReportsAChange() {
        val changes = mutableListOf<Boolean>()
        setYou(YouUIState(startOnLibrary = false), onStartOnLibraryChange = { changes += it })

        rule.onNodeWithTag(YouScreenTestTags.START_ON_LIBRARY).performScrollTo().assertIsOff().performClick()

        assertEquals(listOf(true), changes)
    }

    @Test
    fun startOnLibraryReadsOnWhenItIsOn() {
        setYou(YouUIState(startOnLibrary = true))

        rule.onNodeWithTag(YouScreenTestTags.START_ON_LIBRARY).performScrollTo().assertIsOn()
    }
}
