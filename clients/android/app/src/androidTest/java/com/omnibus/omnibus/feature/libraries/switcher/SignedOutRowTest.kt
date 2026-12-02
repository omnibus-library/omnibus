package com.omnibus.omnibus.feature.libraries.switcher

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SignedOutRowTest {

    @get:Rule
    val rule = createComposeRule()

    private fun library(id: String, name: String, username: String?, addedAt: Long, isActive: Boolean) =
        Library(id, "https://$id.example", name, username, addedAt, lastUsedAt = addedAt, isActive = isActive)

    private val home = library("home", "Home", "hoon", 1, isActive = true)
    private val mum = library("mum", "Mum's library", "hoon", 2, isActive = false)
    private val work = library("work", "Work book club", "hjames", 3, isActive = false)

    private fun state(description: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description)

    /** The "Signed out" pills that are direct children of [libraryId]'s row, read from the unmerged tree. */
    private fun signedOutPillsIn(libraryId: String) = rule
        .onNodeWithTag(LibraryRowTestTags.row(libraryId), useUnmergedTree = true)
        .onChildren()
        .filter(hasText("Signed out"))
        .fetchSemanticsNodes()
        .size

    // #372 TC-21 (AC8)
    @Test
    fun issue372_tc21_rowsReadTheirSignedOutState() {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                Column {
                    LibraryRow(mum, isCurrent = false, onClick = {}, isSignedOut = true)
                    LibraryRow(home, isCurrent = true, onClick = {}, isSignedOut = true)
                    LibraryRow(work, isCurrent = true, onClick = {})
                }
            }
        }

        rule.onNodeWithTag(LibraryRowTestTags.row("mum")).assert(state("signed out"))
        rule.onNodeWithTag(LibraryRowTestTags.row("home")).assert(state("current, signed out"))
        rule.onNodeWithTag(LibraryRowTestTags.row("work")).assert(state("current"))
        // Each row is one element: the pill is part of it, not a node of its own.
        rule.onAllNodesWithText("Signed out").assertCountEquals(0)
    }

    // #372 TC-22 (AC3, AC8)
    @Test
    fun issue372_tc22_theSheetTagsEverySignedOutLibrary() {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibrarySwitcherContent(
                    libraries = listOf(home, mum, work),
                    onLibraryClick = {},
                    signedOutLibraryIds = setOf("home", "mum"),
                )
            }
        }

        rule.onAllNodesWithText("Signed out", useUnmergedTree = true).assertCountEquals(2)
        assertEquals("The active signed-out library should carry the pill", 1, signedOutPillsIn("home"))
        assertEquals("The signed-out library should carry the pill", 1, signedOutPillsIn("mum"))
        assertEquals("A signed-in library should carry no pill", 0, signedOutPillsIn("work"))
        listOf("home", "mum", "work").forEach { id ->
            rule.onNodeWithTag(LibraryRowTestTags.row(id)).assertHeightIsAtLeast(48.dp)
        }
    }

    // #372 TC-23 (R10)
    @Test
    fun issue372_tc23_manageLibrariesCanBeHidden() {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibrarySwitcherContent(
                    libraries = listOf(home, mum),
                    onLibraryClick = {},
                    showManageLibraries = false,
                )
            }
        }

        rule.onAllNodesWithTag(LibrarySwitcherTestTags.MANAGE).assertCountEquals(0)
        rule.onNodeWithTag(LibrarySwitcherTestTags.ADD).assertIsDisplayed()
    }
}
