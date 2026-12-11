package com.omnibus.omnibus.feature.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.reader.ReaderTheme
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private const val UNDERLAY_TAG = "reader_sync_offer_test_underlay"

/** Matches the copy in strings.xml, so the test reads the real text. */
private const val TITLE = "Continue from another device?"
private const val DETAIL = "Another device left off further along."

// TC-108 to TC-113. Tests use tags, text and relative bounds only, and never pin a window size, so they
// hold on the 320dp CI AVD and on a phone-sized one.
/**
 * Callbacks and touch handling. ReaderUIStatePageTest covers when the banner shows, and
 * ReaderSyncOfferBannerScreenshotTest how it looks.
 */
class ReaderSyncOfferBannerTest {

    @get:Rule
    val rule = createComposeRule()

    /** The banner with the reader's real copy and colours for [theme]. */
    @Composable
    private fun Banner(
        theme: ReaderTheme,
        detail: String = DETAIL,
        onAccept: () -> Unit,
        onDismiss: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        ReaderSyncOfferBanner(
            title = stringResource(R.string.reader_sync_offer_title),
            detail = detail,
            goLabel = stringResource(R.string.reader_sync_offer_go),
            dismissLabel = stringResource(R.string.reader_sync_offer_dismiss),
            colors = readerChromeColors(theme),
            actionColor = readerSyncOfferActionColor(theme),
            onAccept = onAccept,
            onDismiss = onDismiss,
            modifier = modifier,
        )
    }

    // TC-108
    @Test
    fun tc108_goAcceptsAndDismissDismisses() {
        var accepted = 0
        var dismissed = 0
        rule.setContent {
            OmnibusTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    Banner(
                        theme = ReaderTheme.Light,
                        onAccept = { accepted++ },
                        onDismiss = { dismissed++ },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        rule.onNodeWithText("Go").performClick()
        rule.onNodeWithContentDescription("Dismiss").performClick()
        rule.runOnIdle {
            assertEquals(1, accepted)
            assertEquals(1, dismissed)
        }
    }

    // TC-112
    @Test
    fun tc112_bannerDoesNotInterceptTouchesOutsideItsBounds() {
        var underlayTaps = 0
        var accepted = 0
        var dismissed = 0
        rule.setContent {
            OmnibusTheme(darkTheme = false) {
                // As on the reader screen, the banner is an overlay sibling of the page, not its child.
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .testTag(UNDERLAY_TAG)
                            .clickable { underlayTaps++ },
                    )
                    Banner(
                        theme = ReaderTheme.Light,
                        onAccept = { accepted++ },
                        onDismiss = { dismissed++ },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        rule.onNodeWithTag(UNDERLAY_TAG).performTouchInput { click(center) }
        rule.runOnIdle { assertEquals(1, underlayTaps) }

        // A tap on the banner's own title stays with the banner.
        rule.onNodeWithText(TITLE).performTouchInput { click() }
        rule.runOnIdle {
            assertEquals(1, underlayTaps)
            assertEquals(0, accepted)
            assertEquals(0, dismissed)
        }
    }
}
