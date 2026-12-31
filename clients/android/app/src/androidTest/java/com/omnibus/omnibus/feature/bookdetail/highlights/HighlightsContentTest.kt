package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.tint
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private const val NOW_MILLIS = 1_793_620_800_000L

/** Retry, semantics, TalkBack text and the colour rule's side in right-to-left. HighlightsScreenshotTest covers how each state looks. */
class HighlightsContentTest {

    @get:Rule
    val rule = createComposeRule()

    /** Renders [HighlightsContent] in dark theme inside a scrolling column, as the panel does. */
    private fun setContent(content: HighlightsUIContent, onRetry: () -> Unit = {}) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HighlightsContent(HighlightsUIState(content, NOW_MILLIS), HighlightsHandlers(onRetry = onRetry))
                }
            }
        }
    }

    // TC-37
    @Test
    fun tc37_theHeadingIsAHeading() {
        setContent(HighlightsUIContent.Failed)

        rule.onNodeWithTag(HighlightsTestTags.HEADING)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    // TC-41
    @Test
    fun tc41_tryAgainCallsRetryOnce() {
        var retries = 0
        setContent(HighlightsUIContent.Failed, onRetry = { retries++ })

        rule.onNodeWithTag(HighlightsTestTags.RETRY).performClick()
        rule.waitForIdle()
        assertEquals(1, retries)
    }

    @Test
    fun aRowsColourName_isOnAChildSoItDoesNotReplaceTheRowsText() {
        val row = testRow(1, text = "Passage 1", color = HighlightColor.Rose)
        setContent(HighlightsUIContent.Loaded(listOf(row)))

        rule.onNodeWithTag(HighlightsTestTags.row(row.id), useUnmergedTree = true)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        rule.onNodeWithTag(HighlightsTestTags.row(row.id))
            .assert(hasText("Passage 1"))
            .assert(hasContentDescription("Rose highlight"))
    }

    @Test
    fun aCardsFooterRow_isAtLeast48dpTall() {
        val row = testRow(1)
        setContent(HighlightsUIContent.Loaded(listOf(row)))

        rule.onNodeWithTag(HighlightsTestTags.footerRow(row.id), useUnmergedTree = true).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun aJumpToACardThatIsNotListed_isStillHandled() {
        val rows = List(3) { testRow(it + 1L) }
        var handled = 0
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HighlightsContent(
                        HighlightsUIState(
                            HighlightsUIContent.Loaded(
                                rows = rows,
                                map = testMap(lead = listOf(testChapterRow(0))),
                                view = HighlightsView.All,
                                jump = JumpTarget.Card(999),
                            ),
                            NOW_MILLIS,
                        ),
                        HighlightsHandlers(onJumpHandled = { handled++ }),
                    )
                }
            }
        }

        rule.waitForIdle()

        assertEquals(1, handled)
    }

    /** Sets [row] and a card after it in dark theme; returns bg1. */
    private fun setCard(row: HighlightRowModel, direction: LayoutDirection): Color {
        var bg1 = Color.Unspecified
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                bg1 = OmnibusTheme.palette.bg1
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        HighlightsContent(
                            HighlightsUIState(HighlightsUIContent.Loaded(listOf(row, testRow(row.id + 1))), NOW_MILLIS),
                            HighlightsHandlers(),
                        )
                    }
                }
            }
        }
        return bg1
    }

    private fun cardPixels(id: Long): PixelMap = rule.onNodeWithTag(HighlightsTestTags.row(id)).captureToImage().toPixelMap()

    private fun Dp.px() = with(rule.density) { roundToPx() }

    private fun assertSameColor(expected: Color, actual: Color) = assertEquals(
        "expected #%08X but was #%08X".format(expected.toArgb(), actual.toArgb()),
        expected.toArgb(),
        actual.toArgb(),
    )

    @Test
    fun aCardsColourRule_sitsOnTheRightEdgeInRightToLeft() {
        val bg1 = setCard(testRow(1, color = HighlightColor.Rose), direction = LayoutDirection.Rtl)
        val pixels = cardPixels(1)

        assertSameColor(HighlightColor.Rose.tint(), pixels[pixels.width - 2.dp.px(), pixels.height / 2])
        assertSameColor(bg1, pixels[2.dp.px(), pixels.height / 2])
    }
}
