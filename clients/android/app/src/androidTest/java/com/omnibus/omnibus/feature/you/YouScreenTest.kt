package com.omnibus.omnibus.feature.you

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.omnibus.omnibus.feature.requests.RequestWording
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The You root's Stats row. */
class YouScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setYou(
        state: YouUIState,
        onOpenStats: () -> Unit = {},
    ) = rule.setContent {
        OmnibusTheme {
            YouScreenContent(state, RequestWording(), onOpenRequests = {}, onOpenStats = onOpenStats)
        }
    }

    // Scenario: home-screen › Stats from You
    // Scenario: home-screen › Stats widget removed
    @Test
    fun tappingStatsOnYouOpensStats() {
        var opened = 0
        setYou(YouUIState(showsRequests = false), onOpenStats = { opened++ })

        rule.onNodeWithTag(YouScreenTestTags.STATS_ROW).performScrollTo().performClick()

        assertEquals(1, opened)
    }

}
