package com.omnibus.omnibus.feature.bookdetail.actionbar

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.feature.bookdetail.BookDetailDestination
import com.omnibus.omnibus.feature.bookdetail.testDetailBook
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Oklch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private val book = testDetailBook(formats = listOf("epub", "m4b"))
private val readTo = RoundAction.Read(BookDetailDestination.Reader(book.uuid))
private val immersive = RoundAction.ImmersiveRead(BookDetailDestination.Reader(book.uuid), 7L, loadsAudio = true)
private val listenOn = RoundAction.Listen(true, ListenTarget.Open(BookDetailDestination.Player(book.uuid, 7L)))
private val listenOff = RoundAction.Listen(false, ListenTarget.Open(BookDetailDestination.Player(book.uuid, 7L)))

/**
 * Renders the round buttons for [actions] in a row, in dark theme. The list is read from [actions] so a test can swap it
 * in one composition. Each tap is recorded in the callback the test passes.
 */
private fun ComposeContentTestRule.setRoundButtons(
    actions: State<List<RoundAction>>,
    onRead: (RoundAction.Read) -> Unit = {},
    onListen: (RoundAction.Listen) -> Unit = {},
    onImmersiveRead: (RoundAction.ImmersiveRead) -> Unit = {},
) {
    setContent {
        OmnibusTheme(darkTheme = true) {
            Row(Modifier.fillMaxWidth()) {
                RoundButtons(
                    actions = actions.value,
                    listenColors = listenButtonColors(Oklch(0.62, 0.12, 40.0), lightGround = false),
                    onRead = onRead,
                    onListen = onListen,
                    onImmersiveRead = onImmersiveRead,
                )
            }
        }
    }
}

class ActionBarRoundButtonsTest {

    @get:Rule
    val rule = createComposeRule()

    // TC-9
    @Test
    fun issue99_tc9_readRoundButtonDescribedAndClickable() {
        val calls = mutableListOf<RoundAction.Read>()
        val actions = mutableStateOf<List<RoundAction>>(listOf(readTo, immersive))
        rule.setRoundButtons(actions, onRead = { calls += it })

        rule.onNodeWithTag(ActionBarTestTags.ROUND_READ)
            .assertContentDescriptionEquals("Read")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        rule.onNodeWithTag(ActionBarTestTags.ROUND_READ).performClick()
        rule.waitForIdle()
        assertEquals(listOf(readTo), calls)
    }

    @Test
    fun issue443_enabledListenIsDescribedAsListen() {
        val actions = mutableStateOf<List<RoundAction>>(listOf(listenOn, immersive))
        rule.setRoundButtons(actions)

        rule.onNodeWithTag(ActionBarTestTags.ROUND_LISTEN).assertContentDescriptionEquals("Listen")
    }

    // TC-21
    @Test
    fun issue99_tc21_disabledListenIsDescribedAndInert() {
        val calls = mutableListOf<RoundAction.Listen>()
        val actions = mutableStateOf<List<RoundAction>>(listOf(listenOff, immersive))
        rule.setRoundButtons(actions, onListen = { calls += it })

        rule.onNodeWithTag(ActionBarTestTags.ROUND_LISTEN)
            .assertContentDescriptionEquals("Listen. The audiobook needs a connection.")
            .assertIsNotEnabled()
        rule.onNodeWithTag(ActionBarTestTags.ROUND_LISTEN).performClick()
        rule.waitForIdle()
        assertEquals(emptyList<RoundAction.Listen>(), calls)
    }

    // TC-42
    @Test
    fun issue99_tc42_readAlongDescribedAndClickable() {
        val calls = mutableListOf<RoundAction.ImmersiveRead>()
        val actions = mutableStateOf<List<RoundAction>>(listOf(listenOn, immersive))
        rule.setRoundButtons(actions, onImmersiveRead = { calls += it })

        rule.onNodeWithTag(ActionBarTestTags.ROUND_IMMERSIVE)
            .assertContentDescriptionEquals("Read along")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        rule.waitForIdle()
        assertEquals(listOf(immersive), calls)
    }
}
