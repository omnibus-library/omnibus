package com.omnibus.omnibus.feature.you

import androidx.compose.ui.test.assertCountEquals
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

/** The You root's Stats row and its Start on Library row. */
class YouScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setYou(
        state: YouUIState,
        onOpenStats: () -> Unit = {},
        onStartOnLibraryChange: (Boolean) -> Unit = {},
    ) = rule.setContent {
        OmnibusTheme {
            YouScreenContent(state, RequestWording(), onOpenRequests = {}, onOpenStats = onOpenStats, onStartOnLibraryChange = onStartOnLibraryChange)
        }
    }

    // Scenario: home-screen › Stats from You
    @Test
    fun tappingStatsOnYouOpensStats() {
        var opened = 0
        setYou(YouUIState(showsRequests = false), onOpenStats = { opened++ })

        rule.onNodeWithTag(YouScreenTestTags.STATS_ROW).performScrollTo().performClick()

        assertEquals(1, opened)
    }

    // Scenario: home-screen › Requests off
    @Test
    fun withRequestsOffYouHasNoRequestsRow() {
        setYou(YouUIState(showsRequests = false))

        rule.onAllNodesWithTag(YouScreenTestTags.REQUESTS_ROW).assertCountEquals(0)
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
