package com.omnibus.omnibus.feature.libraries.remove

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RemoveLibraryButtonTest {

    @get:Rule
    val rule = createComposeRule()

    /** Shows the button with [onClick] as its callback. */
    private fun show(onClick: () -> Unit) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                RemoveLibraryButton(onClick = onClick)
            }
        }
    }

    // TC-21 (R1, R13). The button role is Material's own, so only the size and the tap are ours.
    @Test
    fun issue373_tc21_aTargetAtLeast48dpTallFiresOnClickOnce() {
        var clicks = 0
        show(onClick = { clicks++ })

        rule.onNodeWithText("Remove library").assertHeightIsAtLeast(48.dp).performClick()
        rule.waitForIdle()

        assertEquals(1, clicks)
    }
}
