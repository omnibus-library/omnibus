package com.omnibus.omnibus.feature.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A notice the shell hands to the tab it opens on, which is Home unless Start on Library is on. */
class HomeNoticeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aNoticeIsShownOnHomeAndSaidToBeShownOnce() {
        var shown = 0
        rule.setContent {
            OmnibusTheme {
                HomeScreenContent(
                    uiState = HomeUiState(),
                    snackbarHostState = remember { SnackbarHostState() },
                    intents = HomeIntents(),
                    notice = "Your account was deleted",
                    onNoticeShown = { shown++ },
                )
            }
        }

        rule.onNodeWithText("Your account was deleted").assertIsDisplayed()
        assertEquals(1, shown)
    }
}
