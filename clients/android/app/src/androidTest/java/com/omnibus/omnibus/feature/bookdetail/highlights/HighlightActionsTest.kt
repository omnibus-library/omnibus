package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test

private const val NOW_MILLIS = 1_793_620_800_000L
private const val CFI = "epubcfi(/6/4!/4/2,/1:0,/1:5)"

/**
 * Presses back. Some emulators, the unfolded one among them, never give the app's window focus, and Espresso then has no
 * window to press back in; the test is skipped there rather than failed, as no code under test ran.
 */
private fun pressBackOrSkip() {
    try {
        Espresso.pressBack()
    } catch (e: RuntimeException) {
        // Espresso's exception for it is private.
        if (e.javaClass.simpleName != "RootViewWithoutFocusException") throw e
        Assume.assumeNoException("No window took focus to press back in", e)
    }
}

class HighlightActionsTest {

    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()
    private val quoted = mutableListOf<String>()
    private val copied = mutableListOf<String>()
    private val shared = mutableListOf<String>()
    private val recoloured = mutableListOf<HighlightColor>()
    private var deleteAsks = 0

    /** The list with [rows], each footer carrying [HighlightRowActions] that record what they hand over. */
    private fun setContent(vararg rows: HighlightRowModel) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HighlightsContent(
                        HighlightsUIState(HighlightsUIContent.Loaded(rows.toList()), NOW_MILLIS),
                        HighlightsHandlers(),
                        rowActions = {
                            HighlightRowActions(
                                it,
                                onOpenInBook = opened::add,
                                onQuoteCard = quoted::add,
                                onCopy = copied::add,
                                onShare = shared::add,
                                onRecolor = recoloured::add,
                                onDelete = { deleteAsks++ },
                            )
                        },
                    )
                }
            }
        }
    }

    private fun openMenu() = rule.onNodeWithTag(HighlightsTestTags.ACTIONS).performClick()

    @Test
    fun theButton_showsOnEveryRow_includingOneWithNoPassage() {
        setContent(testRow(1, text = "A passage"), testRow(2, text = null, note = "Kobo note"))

        rule.onAllNodesWithContentDescription("Highlight actions").assertCountEquals(2)
    }

    @Test
    fun theMenu_listsItsActionsInOrder_theColoursBeforeDelete() {
        setContent(testRow(1, text = "A passage", location = CFI))

        openMenu()

        val tops = listOf(
            rule.onNodeWithTag(HighlightsTestTags.MENU_OPEN),
            rule.onNodeWithTag(HighlightsTestTags.MENU_QUOTE),
            rule.onNodeWithTag(HighlightsTestTags.MENU_COPY),
            rule.onNodeWithTag(HighlightsTestTags.MENU_SHARE),
            rule.onNodeWithTag(HighlightsTestTags.swatch(HighlightColor.Amber)),
            rule.onNodeWithTag(HighlightsTestTags.MENU_DELETE),
        ).map { it.assertIsDisplayed().getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun aRowWithNoPassage_hasTheButton_withQuoteCardCopyAndShareDisabled() {
        setContent(testRow(1, text = null, note = "Kobo note", location = CFI))

        openMenu()

        rule.onNodeWithTag(HighlightsTestTags.MENU_QUOTE).assertIsNotEnabled()
        rule.onNodeWithTag(HighlightsTestTags.MENU_COPY).assertIsNotEnabled()
        rule.onNodeWithTag(HighlightsTestTags.MENU_SHARE).assertIsNotEnabled()
        rule.onNodeWithTag(HighlightsTestTags.MENU_OPEN).assertIsEnabled()
        rule.onNodeWithTag(HighlightsTestTags.MENU_DELETE).assertIsEnabled()
    }

    @Test
    fun openInBook_isDisabledForAPdfAnchor() {
        setContent(testRow(1, text = "A", location = "pdf:3"))

        openMenu()

        rule.onNodeWithTag(HighlightsTestTags.MENU_OPEN).assertIsNotEnabled()
    }

    @Test
    fun openInBook_isDisabledForNoLocation() {
        setContent(testRow(1, text = "A", location = null))

        openMenu()

        rule.onNodeWithTag(HighlightsTestTags.MENU_OPEN).assertIsNotEnabled()
    }

    @Test
    fun openInBook_handsOverTheCfi_andClosesTheMenu() {
        setContent(testRow(1, text = "A passage", location = CFI))

        openMenu()
        rule.onNodeWithTag(HighlightsTestTags.MENU_OPEN).performClick()

        assertEquals(listOf(CFI), opened)
        rule.onAllNodesWithTag(HighlightsTestTags.MENU_OPEN).assertCountEquals(0)
    }

    @Test
    fun makeAQuoteCard_handsOverThatRowsPassage() {
        setContent(testRow(1, text = "First"), testRow(2, text = "Second"))

        rule.onAllNodesWithTag(HighlightsTestTags.ACTIONS)[1].performClick()
        rule.onNodeWithTag(HighlightsTestTags.MENU_QUOTE).performClick()

        assertEquals(listOf("Second"), quoted)
        assertTrue(copied.isEmpty() && shared.isEmpty())
        rule.onAllNodesWithTag(HighlightsTestTags.MENU_QUOTE).assertCountEquals(0)
    }

    @Test
    fun copy_handsOverThePassage_andClosesTheMenu() {
        setContent(testRow(1, text = "First"))

        openMenu()
        rule.onNodeWithTag(HighlightsTestTags.MENU_COPY).performClick()

        assertEquals(listOf("First"), copied)
        rule.onAllNodesWithTag(HighlightsTestTags.MENU_COPY).assertCountEquals(0)
    }

    @Test
    fun share_handsOverThePassage() {
        setContent(testRow(1, text = "First"))

        openMenu()
        rule.onNodeWithTag(HighlightsTestTags.MENU_SHARE).performClick()

        assertEquals(listOf("First"), shared)
        rule.onAllNodesWithTag(HighlightsTestTags.MENU_SHARE).assertCountEquals(0)
    }

    @Test
    fun theColourRow_checksTheCurrentColour_only() {
        setContent(testRow(1, text = "A", color = HighlightColor.Green))

        openMenu()

        rule.onNodeWithTag(HighlightsTestTags.swatch(HighlightColor.Green)).assertIsSelected()
        rule.onNodeWithTag(HighlightsTestTags.swatch(HighlightColor.Rose)).assertIsNotSelected()
    }

    @Test
    fun eachColourSwatch_isAtLeast48dpSquare() {
        setContent(testRow(1, text = "A", color = HighlightColor.Green))

        openMenu()

        HighlightColor.entries.forEach {
            rule.onNodeWithTag(HighlightsTestTags.swatch(it)).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun choosingAColour_handsOverThatColour_andClosesTheMenu() {
        setContent(testRow(1, text = "A", color = HighlightColor.Green))

        openMenu()
        rule.onNodeWithTag(HighlightsTestTags.swatch(HighlightColor.Rose)).performClick()

        assertEquals(listOf(HighlightColor.Rose), recoloured)
        rule.onAllNodesWithTag(HighlightsTestTags.MENU_DELETE).assertCountEquals(0)
    }

    @Test
    fun delete_onlyAsks_andClosesTheMenu() {
        setContent(testRow(1, text = "A"))

        openMenu()
        rule.onNodeWithTag(HighlightsTestTags.MENU_DELETE).performClick()

        assertEquals(1, deleteAsks)
        rule.onAllNodesWithTag(HighlightsTestTags.MENU_DELETE).assertCountEquals(0)
    }
}

/** The question before a delete, on its own. */
class DeleteHighlightDialogTest {

    @get:Rule
    val rule = createComposeRule()

    private var confirms = 0
    private var cancels = 0

    private fun setContent(inFlight: Boolean) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                DeleteHighlightDialog(inFlight, onConfirm = { confirms++ }, onCancel = { cancels++ })
            }
        }
    }

    @Test
    fun itAsksDeleteThisPassage_withCancelAndDelete() {
        setContent(inFlight = false)

        rule.onNodeWithText("Delete this passage?").assertIsDisplayed()
        rule.onNodeWithTag(HighlightsTestTags.DELETE_CANCEL).assertIsDisplayed()
        rule.onNodeWithTag(HighlightsTestTags.DELETE_CONFIRM).assertIsDisplayed()
    }

    @Test
    fun confirming_hands_theDeleteOver() {
        setContent(inFlight = false)

        rule.onNodeWithTag(HighlightsTestTags.DELETE_CONFIRM).performClick()

        assertEquals(1, confirms)
        assertEquals(0, cancels)
    }

    @Test
    fun cancelling_handsNothingOver() {
        setContent(inFlight = false)

        rule.onNodeWithTag(HighlightsTestTags.DELETE_CANCEL).performClick()

        assertEquals(1, cancels)
        assertEquals(0, confirms)
    }

    @Test
    fun back_cancels() {
        setContent(inFlight = false)
        rule.waitForIdle()

        pressBackOrSkip()
        rule.waitForIdle()

        assertEquals(1, cancels)
    }

    @Test
    fun whileTheDeleteIsInFlight_bothButtonsAreDisabled() {
        setContent(inFlight = true)

        rule.onNodeWithTag(HighlightsTestTags.DELETE_CONFIRM).assertIsNotEnabled()
        rule.onNodeWithTag(HighlightsTestTags.DELETE_CANCEL).assertIsNotEnabled()
    }

    @Test
    fun whileTheDeleteIsInFlight_backDoesNotCancel_andTheQuestionStays() {
        setContent(inFlight = true)
        rule.waitForIdle()

        pressBackOrSkip()
        rule.waitForIdle()

        assertEquals(0, cancels)
        rule.onNodeWithText("Delete this passage?").assertIsDisplayed()
    }
}
