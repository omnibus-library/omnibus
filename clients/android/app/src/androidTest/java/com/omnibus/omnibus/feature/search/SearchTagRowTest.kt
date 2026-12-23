package com.omnibus.omnibus.feature.search

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.data.search.TagMatch
import com.omnibus.omnibus.feature.bookdetail.BookDetailDestination
import com.omnibus.omnibus.feature.search.rows.SearchTagRow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SearchTagRowTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setRow(match: TagMatch, onOpen: (SearchOpen) -> Unit = {}) {
        rule.setContent {
            OmnibusTheme {
                SearchTagRow(match = match, query = "wood", onOpen = onOpen, modifier = Modifier)
            }
        }
    }

    // TC-15, TC-46
    @Test
    fun issue352_tc46_theRowIsOneAnnouncedTagThatOpensItsDestination() {
        val opened = mutableListOf<SearchOpen>()
        setRow(TagMatch("Woodland", 14), onOpen = { opened += it })

        rule.onNodeWithContentDescription("Tag, Woodland, 14 books").performClick()

        assertEquals(
            listOf<SearchOpen>(SearchOpen.Destination(BookDetailDestination.Tag("Woodland"))),
            opened,
        )
    }
}
