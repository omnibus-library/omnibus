package com.omnibus.omnibus.feature.libraries.switcher

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibrarySwitcherSheetTest {

    @get:Rule
    val rule = createComposeRule()

    private fun library(id: String, name: String, address: String, username: String?, addedAt: Long, isActive: Boolean) =
        Library(id, address, name, username, addedAt, lastUsedAt = addedAt, isActive = isActive)

    private val home = library("home", "Home", "https://books.home.lan", "hoon", 1, isActive = true)
    private val work = library("work", "Work book club", "https://library.acme.io", "hjames", 2, isActive = false)
    private val bare = library("bare", "", "http://10.0.0.40:3000", null, 3, isActive = false)
    private val three = listOf(home, work, bare)

    private val current = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "current")
    private val notCurrent = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)

    private fun showSheet(libraries: List<Library>, centered: Boolean, onDismiss: () -> Unit = {}) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibrarySwitcherLayout(
                    libraries = libraries,
                    onLibraryClick = ::closeOnCurrent,
                    onDismiss = onDismiss,
                    centered = centered,
                )
            }
        }
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag(LibrarySwitcherTestTags.TITLE).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // TC-4 (AC1, AC2, AC5)
    @Test
    fun issue367_tc4_listsLibrariesInOrderUnderTheTitle() {
        showSheet(three, centered = false)

        rule.onNodeWithTag(LibrarySwitcherTestTags.TITLE).assertTextEquals("Libraries").assert(isHeading())
        rule.onNodeWithTag(LibraryRowTestTags.row("home"))
            .assertContentDescriptionEquals("Home, hoon on books.home.lan")
            .assert(current)
        rule.onNodeWithTag(LibraryRowTestTags.row("work"))
            .assertContentDescriptionEquals("Work book club, hjames on library.acme.io")
            .assert(notCurrent)
        rule.onNodeWithTag(LibraryRowTestTags.row("bare"))
            .assertContentDescriptionEquals("10.0.0.40:3000, on 10.0.0.40:3000")
            .assert(notCurrent)

        val tops = three.map { rule.onNodeWithTag(LibraryRowTestTags.row(it.id)).getUnclippedBoundsInRoot().top }
        assertEquals("Rows should follow the order the libraries were added", tops.sorted(), tops)
    }

    // TC-5 (AC2)
    @Test
    fun issue367_tc5_aLongListScrollsToItsLastLibrary() {
        val many = (1..40).map { i ->
            library("lib$i", "Library $i", "https://lib$i.example", "reader", i.toLong(), isActive = i == 1)
        }
        showSheet(many, centered = false)

        rule.onNodeWithTag(LibrarySwitcherTestTags.LIST)
            .performScrollToNode(hasTestTag(LibraryRowTestTags.row("lib40")))
        rule.onNodeWithTag(LibraryRowTestTags.row("lib40")).assertIsDisplayed()
        rule.onNodeWithTag(LibrarySwitcherTestTags.TITLE).assertIsDisplayed()
    }

    // TC-6 (AC3)
    @Test
    fun issue367_tc6_tappingTheOpenLibraryClosesTheSheet() {
        var dismissals = 0
        showSheet(three, centered = false, onDismiss = { dismissals++ })

        rule.onNodeWithTag(LibraryRowTestTags.row("work")).performClick()
        rule.waitForIdle()
        assertEquals("Another library should not close the sheet before switching exists", 0, dismissals)

        rule.onNodeWithTag(LibraryRowTestTags.row("home")).performClick()
        rule.waitUntil(timeoutMillis = 5_000) { dismissals == 1 }
    }

    // TC-7 (AC4): at a density that makes any window 800dp wide, so the cap applies on a narrow device too
    @Test
    fun issue367_tc7_theDialogCardIsCappedAt560dp() {
        rule.setContent {
            BoxWithConstraints(Modifier.fillMaxWidth().testTag(HOST)) {
                val wide = Density(constraints.maxWidth / WIDE_WINDOW_DP, LocalDensity.current.fontScale)
                CompositionLocalProvider(LocalDensity provides wide) {
                    OmnibusTheme(darkTheme = true) {
                        LibrarySwitcherDialogCard(
                            libraries = three,
                            onLibraryClick = {},
                            modifier = Modifier.testTag(LibrarySwitcherTestTags.SHEET),
                        )
                    }
                }
            }
        }

        val window = rule.onNodeWithTag(HOST).fetchSemanticsNode().size.width.toFloat()
        val card = rule.onNodeWithTag(LibrarySwitcherTestTags.SHEET).fetchSemanticsNode().size.width.toFloat()
        assertEquals("The card should be 560 of the window's 800dp", window * 560f / WIDE_WINDOW_DP, card, 1f)
    }

    // TC-7 (AC4)
    @Test
    fun issue367_tc7_tappingTheOpenLibraryClosesTheDialog() {
        var dismissals = 0
        showSheet(three, centered = true, onDismiss = { dismissals++ })

        rule.onNodeWithTag(LibraryRowTestTags.row("home")).performClick()
        rule.waitUntil(timeoutMillis = 5_000) { dismissals == 1 }
    }

    // TC-8 (AC5)
    @Test
    fun issue367_tc8_rowsAreButtonsAtLeast48dpTall() {
        showSheet(three, centered = false)

        three.forEach {
            rule.onNodeWithTag(LibraryRowTestTags.row(it.id)).assertHasClickAction().assertHeightIsAtLeast(48.dp)
        }
    }

    private companion object {
        const val HOST = "switcher_test_window"

        /** Wider than the card's 560dp cap, so the cap is what limits it. */
        const val WIDE_WINDOW_DP = 800f
    }
}
