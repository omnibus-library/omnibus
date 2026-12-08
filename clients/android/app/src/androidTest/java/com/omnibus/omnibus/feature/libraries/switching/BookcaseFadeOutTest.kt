package com.omnibus.omnibus.feature.libraries.switching

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.feature.libraries.Monogram
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The fade-out of a removed library's spine, and the gap closing after it (#374). Relative asserts only. */
class BookcaseFadeOutTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** The left edge of [libraryId]'s spine, in px from the root. */
    private fun leftOf(libraryId: String): Float =
        rule.onNodeWithTag(bookcaseSpineTag(libraryId), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left

    @Test
    fun issue374_raTc42_removeAnimationsClosesTheGapInOneStep() {
        rule.mainClock.autoAdvance = false
        val state = mutableStateOf(resting())
        rule.setContent {
            OmnibusTheme {
                CompositionLocalProvider(LocalRemoveAnimations provides true) {
                    Bookcase(state = state.value)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        val removedLeft = leftOf("removed")
        val beforeLeft = leftOf("before")

        rule.runOnIdle { state.value = state.value.copy(transition = BookcaseTransition.FadeOut("removed")) }
        // The clock is paused, so idling alone draws nothing: one frame starts the snap, the next draws its result.
        // Two frames are far shorter than the animated fade, which would leave the gap open.
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        assertEquals(
            "the spine after the removed one is in the removed one's slot straight away",
            removedLeft.toDouble(),
            leftOf("after").toDouble(),
            1.0,
        )
        assertEquals(
            "the spine before the removed one does not move",
            beforeLeft.toDouble(),
            leftOf("before").toDouble(),
            1.0,
        )
    }

    @Test
    fun issue374_raTc43_theSpineFadesBeforeTheGapCloses() {
        rule.mainClock.autoAdvance = false
        val state = mutableStateOf(resting())
        rule.setContent {
            OmnibusTheme {
                CompositionLocalProvider(LocalRemoveAnimations provides false) {
                    Bookcase(state = state.value)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        val removedLeft = leftOf("removed")
        val afterLeftAtRest = leftOf("after")

        rule.runOnIdle { state.value = state.value.copy(transition = BookcaseTransition.FadeOut("removed")) }
        rule.mainClock.advanceTimeByFrame()
        // Part way through the fade, before the gap starts to close.
        rule.mainClock.advanceTimeBy(BOOKCASE_FADE_OUT.inWholeMilliseconds / 4)

        assertEquals(
            "the spine after the removed one has not moved while the removed one is still fading",
            afterLeftAtRest.toDouble(),
            leftOf("after").toDouble(),
            1.0,
        )

        rule.mainClock.advanceTimeBy(BOOKCASE_FADE_OUT.inWholeMilliseconds)
        rule.mainClock.advanceTimeByFrame()

        assertEquals(
            "the spine after the removed one has closed the gap once the fade-out is over",
            removedLeft.toDouble(),
            leftOf("after").toDouble(),
            1.0,
        )
    }

    /** Three spines on one shelf: [before], [removed] raised, and [after]. */
    private fun resting() = BookcaseState(
        spines = listOf(spine("before", 100), spine("removed", 90), spine("after", 110)),
        raisedLibraryId = "removed",
        transition = BookcaseTransition.Still,
    )

    private fun spine(id: String, heightDp: Int) = BookcaseSpine(
        libraryId = id,
        monogram = Monogram.Letter(id.uppercase()),
        height = heightDp.dp,
    )
}
