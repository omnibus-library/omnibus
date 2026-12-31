package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.feature.stats.booksByMonth
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 15 March 2026: the 12 months run from April 2025 to March 2026. */
private const val MARCH_2026 = 20_527L

/** The books by month chart's layout, which no screen reader sees: the card reads it as one summary. */
class BooksByMonthCardTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun putsTheOldestMonthOnTheLeftInARightToLeftLanguage() {
        // The oldest month has 6 books and the newest 3, so each count names its column.
        val month = booksByMonth(MARCH_2026, listOf(MonthBooks(2025, 4, 6), MonthBooks(2026, 3, 3)))
        rule.setContent {
            OmnibusTheme(darkTheme = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ProvideStatsSurface(pageCardSurface()) { BooksByMonthCard(month, Modifier.fillMaxWidth()) }
                }
            }
        }

        fun left(count: String) = rule.onNodeWithText(count, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        val oldest = left("6")
        val newest = left("3")
        assertTrue("the oldest month's count at x $oldest should be left of the newest's at x $newest", oldest < newest)
    }
}
