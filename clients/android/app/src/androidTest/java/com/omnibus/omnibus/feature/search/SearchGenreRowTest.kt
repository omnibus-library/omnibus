package com.omnibus.omnibus.feature.search

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.data.search.GenreMatch
import com.omnibus.omnibus.feature.bookdetail.BookDetailDestination
import com.omnibus.omnibus.feature.search.rows.SearchGenreRow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SearchGenreRowTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setRow(match: GenreMatch, onOpen: (SearchOpen) -> Unit = {}) {
        rule.setContent {
            OmnibusTheme {
                SearchGenreRow(match = match, query = "fan", onOpen = onOpen, modifier = Modifier)
            }
        }
    }

    // TC-11
    @Test
    fun issue353_tc11_theRowIsOneAnnouncedGenreThatOpensItsDestination() {
        val opened = mutableListOf<SearchOpen>()
        setRow(GenreMatch("Fantasy", 40), onOpen = { opened += it })

        rule.onNodeWithContentDescription("Genre, Fantasy, 40 books").performClick()

        assertEquals(
            listOf<SearchOpen>(SearchOpen.Destination(BookDetailDestination.Genre("Fantasy"))),
            opened,
        )
    }
}
