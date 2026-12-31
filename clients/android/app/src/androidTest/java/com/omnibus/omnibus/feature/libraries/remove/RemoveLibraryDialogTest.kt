package com.omnibus.omnibus.feature.libraries.remove

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.testing.pressBack
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RemoveLibraryDialogTest {

    @get:Rule
    val rule = createComposeRule()

    /** Shows the confirm dialog for "Home" with the given callbacks. */
    private fun showConfirm(
        isRemoving: Boolean = false,
        onCancel: () -> Unit = {},
        onRemove: () -> Unit = {},
    ) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                RemoveLibraryConfirmDialog(
                    name = "Home",
                    onCancel = onCancel,
                    onRemove = onRemove,
                    isRemoving = isRemoving,
                )
            }
        }
    }

    /** Shows the sync-failed dialog for "Home" with the given callbacks. */
    private fun showSyncFailed(onRemoveAnyway: () -> Unit) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                RemoveLibrarySyncFailedDialog(name = "Home", onCancel = {}, onRemoveAnyway = onRemoveAnyway)
            }
        }
    }

    // TC-22 (R2, R3, R13), TC-23 (R10, R13). Both dialogs are one alert, so the semantics are checked once.
    // RemoveLibraryStateTest covers the copy.
    @Test
    fun issue373_tc22_titleIsAPoliteHeadingAndTheButtonsAreAtLeast48dpTall() {
        showConfirm()

        rule.onNodeWithTag(RemoveLibraryTestTags.TITLE)
            .assert(isHeading())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        rule.onNodeWithTag(RemoveLibraryTestTags.CANCEL).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag(RemoveLibraryTestTags.CONFIRM).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun issue373_tc22_cancelFiresOnCancelOnce() {
        var cancels = 0
        showConfirm(onCancel = { cancels++ })

        rule.onNodeWithTag(RemoveLibraryTestTags.CANCEL).performClick()
        rule.waitForIdle()

        assertEquals(1, cancels)
    }

    @Test
    fun issue373_tc22_removeFiresOnRemoveOnce() {
        var removes = 0
        showConfirm(onRemove = { removes++ })

        rule.onNodeWithTag(RemoveLibraryTestTags.CONFIRM).performClick()
        rule.waitForIdle()

        assertEquals(1, removes)
    }

    @Test
    fun issue373_tc22_backCallsOnCancel() {
        var cancels = 0
        showConfirm(onCancel = { cancels++ })

        rule.pressBack()
        rule.waitForIdle()

        assertEquals(1, cancels)
    }

    // TC-23 (R10, R13): the sync-failed dialog wires its confirm button to Remove anyway.
    @Test
    fun issue373_tc23_removeAnywayFiresOnRemoveAnywayOnce() {
        var removeAnyways = 0
        showSyncFailed(onRemoveAnyway = { removeAnyways++ })

        rule.onNodeWithTag(RemoveLibraryTestTags.CONFIRM).performClick()
        rule.waitForIdle()

        assertEquals(1, removeAnyways)
    }

    // TC-24 (R4, R10, R13)
    @Test
    fun issue373_tc24_whileRemovingCancelIsDisabledAndTapsFireNothing() {
        var cancels = 0
        var removes = 0
        showConfirm(isRemoving = true, onCancel = { cancels++ }, onRemove = { removes++ })

        rule.onNodeWithTag(RemoveLibraryTestTags.CANCEL).assertIsNotEnabled()
        rule.onNodeWithTag(RemoveLibraryTestTags.CANCEL).performClick()
        rule.onNodeWithTag(RemoveLibraryTestTags.CONFIRM).performClick()
        rule.waitForIdle()

        assertEquals("cancel should not fire", 0, cancels)
        assertEquals("remove should not fire", 0, removes)
    }

    @Test
    fun issue373_tc24_whileRemovingBackCallsNothing() {
        var cancels = 0
        var removes = 0
        showConfirm(isRemoving = true, onCancel = { cancels++ }, onRemove = { removes++ })

        rule.pressBack()
        rule.waitForIdle()

        assertEquals(0, cancels)
        assertEquals(0, removes)
    }
}
