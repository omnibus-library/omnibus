package com.omnibus.omnibus.feature.bookdetail.status

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.data.readstatus.ReadStatus
import com.omnibus.omnibus.feature.bookdetail.SectionContextRecorder
import com.omnibus.omnibus.feature.bookdetail.stage.bookAccent
import com.omnibus.omnibus.feature.bookdetail.testDetailBook
import com.omnibus.omnibus.feature.bookdetail.testSectionContext
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.testing.pressBack
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The read status pill and its menu, rendered alone with recording callbacks. Each test sets its content once and
 * changes the state it shows through the returned [MutableState]. ReadStatusPillScreenshotTest covers how the pill
 * looks.
 */
class ReadStatusPillTest {

    @get:Rule
    val rule = createComposeRule()

    private val tone = testDetailBook().coverIdentity().tone
    private val accent = bookAccent(tone, lightGround = false)
    private val rim = statusRim(tone, lightGround = false)

    /**
     * Sets the pill alone on a full-size host, in dark theme. Returns the state it shows, so a test can change it with
     * `rule.runOnIdle { state.value = … }`.
     */
    private fun setPill(
        initial: ReadStatusUIState,
        onSelect: (ReadStatus) -> Unit = {},
    ): MutableState<ReadStatusUIState> {
        val state = mutableStateOf(initial)
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize()) {
                    ReadStatusPill(
                        uiState = state.value,
                        accent = accent,
                        rim = rim,
                        onSelect = onSelect,
                        reducedMotion = true,
                    )
                }
            }
        }
        return state
    }

    private fun openMenu() {
        rule.onNodeWithTag(ReadStatusTestTags.PILL).performClick()
        rule.waitForIdle()
    }

    /** Closes the open menu with back, then opens it again. */
    private fun reopenMenu() {
        rule.pressBack()
        rule.waitForIdle()
        openMenu()
    }

    // TC-84
    @Test
    fun tc84_pillIsAButtonWithAClickAction() {
        setPill(ReadStatusUIState(status = ReadStatus.Unread))

        rule.onNodeWithTag(ReadStatusTestTags.PILL)
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    // TC-88
    @Test
    fun tc88_onlyTheCurrentRowIsChecked() {
        val state = setPill(ReadStatusUIState(status = ReadStatus.Unread))
        val statuses = listOf<ReadStatus?>(ReadStatus.Unread, ReadStatus.Reading, ReadStatus.Finished, null)

        statuses.forEachIndexed { index, current ->
            rule.runOnIdle { state.value = ReadStatusUIState(status = current) }
            if (index > 0) reopenMenu() else openMenu()

            ReadStatus.entries.forEach { status ->
                rule.onNodeWithTag(ReadStatusTestTags.row(status))
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, status == current))
            }
        }
    }

    // TC-93
    @Test
    fun tc93_rowsAreRadioButtonsWithAClickAction() {
        setPill(ReadStatusUIState(status = ReadStatus.Reading))
        openMenu()

        ReadStatus.entries.forEach { status ->
            rule.onNodeWithTag(ReadStatusTestTags.row(status))
                .assertHasClickAction()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        }
    }

    // TC-94
    @Test
    fun tc94_choosingADifferentStatusCallsOnSelectAndCloses() {
        val picked = mutableListOf<ReadStatus>()
        setPill(ReadStatusUIState(status = ReadStatus.Reading), onSelect = { picked += it })

        openMenu()
        rule.onNodeWithTag(ReadStatusTestTags.row(ReadStatus.Finished)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(ReadStatusTestTags.MENU).assertDoesNotExist()
        assertEquals(listOf(ReadStatus.Finished), picked)
    }

    // TC-95
    @Test
    fun tc95_choosingTheCurrentStatusClosesWithoutOnSelect() {
        val picked = mutableListOf<ReadStatus>()
        setPill(ReadStatusUIState(status = ReadStatus.Reading), onSelect = { picked += it })

        openMenu()
        rule.onNodeWithTag(ReadStatusTestTags.row(ReadStatus.Reading)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(ReadStatusTestTags.MENU).assertDoesNotExist()
        assertTrue(picked.isEmpty())
    }

    // TC-96
    @Test
    fun tc96_backDismissesTheMenuWithoutOnSelect() {
        val picked = mutableListOf<ReadStatus>()
        setPill(ReadStatusUIState(status = ReadStatus.Reading), onSelect = { picked += it })
        openMenu()

        rule.pressBack()
        rule.waitForIdle()

        rule.onNodeWithTag(ReadStatusTestTags.MENU).assertDoesNotExist()
        assertTrue(picked.isEmpty())
    }

    // TC-100
    @Test
    fun tc100_noMessageForNullAndOneMessagePerFailure() {
        val recorder = SectionContextRecorder()
        val context = testSectionContext(recorder = recorder)
        var failure by mutableStateOf<ReadStatusSaveFailure?>(null)
        var recompositions by mutableIntStateOf(0)
        rule.setContent {
            Column {
                Text("recomposed $recompositions")
                ReadStatusSaveMessage(
                    failure = failure,
                    onShowMessage = context.onShowMessage,
                    onShown = {},
                )
            }
        }
        rule.waitForIdle()
        assertTrue(recorder.messages.isEmpty())

        rule.runOnIdle { failure = ReadStatusSaveFailure.Other }
        rule.waitForIdle()
        rule.runOnIdle { recompositions++ }
        rule.waitForIdle()

        assertEquals(1, recorder.messages.size)
    }
}
