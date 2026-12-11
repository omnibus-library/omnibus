package com.omnibus.omnibus.feature.bookdetail.more.bookmarks

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.feature.bookdetail.format.BookDetailFormat
import java.util.TimeZone
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class BookmarksSheetAccessibilityTest {

    @get:Rule
    val rule = createComposeRule()

    private val rows = listOf(
        rowModel(bookmark(1, title = "The Episode of the Barrel"), BookmarkPlacement(7, 47)),
        rowModel(bookmark(2, title = "Second", createdAtSeconds = null), BookmarkPlacement(null, null)),
    )

    /** The first row's date as the sheet writes it on this device: the day it falls on depends on the zone. */
    private fun firstRowDate(): String = BookDetailFormat.longDate(
        rows.first().createdAtMillis!!,
        SHEET_NOW,
        InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.locales[0],
        TimeZone.getDefault(),
    )

    // TC-61
    @Test
    fun issue117_tc61_rowIsOneButtonWithACombinedDescription() {
        rule.setSheetContent(BookmarksContent.Loaded(rows))

        val row = rule.onNodeWithTag(BookmarksTestTags.row("id:1"))
        row.assertIsDisplayed()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        row.assertContentDescriptionEquals("The Episode of the Barrel, Chapter 7, 47%, ${firstRowDate()}")
        row.assert(isFocusable())

        rule.onNodeWithTag(BookmarksTestTags.ribbon("id:1"), useUnmergedTree = true)
            .assertHasNoContentDescription()
        rule.onNodeWithTag(BookmarksTestTags.chevron("id:1"), useUnmergedTree = true)
            .assertHasNoContentDescription()
    }
}

/** Asserts that the node has no content description, so a decorative element stays silent to TalkBack. */
private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertHasNoContentDescription() {
    val config = fetchSemanticsNode().config
    assertFalse(
        "decorative node must not expose a content description",
        config.contains(SemanticsProperties.ContentDescription),
    )
}
