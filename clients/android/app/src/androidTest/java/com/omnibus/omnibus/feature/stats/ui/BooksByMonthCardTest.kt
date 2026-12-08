package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.feature.stats.MonthTone
import com.omnibus.omnibus.feature.stats.booksByMonth
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import kotlin.math.abs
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
        // Only the oldest month has books, so its bar is the only one in the busiest month's color.
        val month = booksByMonth(MARCH_2026, listOf(MonthBooks(2025, 4, 6)))
        rule.setContent {
            OmnibusTheme(darkTheme = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ProvideStatsSurface(pageCardSurface()) { BooksByMonthCard(month, Modifier.fillMaxWidth()) }
                }
            }
        }

        val pixels = rule.onNodeWithTag(BooksByMonthTestTags.CHART, useUnmergedTree = true).captureToImage().toPixelMap()
        val peak = OmnibusPalette.Light.barColor(MonthTone.Peak)
        val columns = (0 until pixels.width).filter { x -> (0 until pixels.height).any { y -> pixels[x, y].near(peak) } }
        assertTrue("No bar in the busiest month's color", columns.isNotEmpty())
        assertTrue(
            "The oldest month's bar spans x ${columns.first()}..${columns.last()} of ${pixels.width}",
            columns.last() < pixels.width / 2,
        )
    }

    @Test
    fun drawsTheChartTheSameInARightToLeftLanguage() {
        val month = booksByMonth(MARCH_2026, listOf(MonthBooks(2025, 4, 6), MonthBooks(2025, 11, 3)))
        rule.setContent {
            OmnibusTheme(darkTheme = false) {
                ProvideStatsSurface(pageCardSurface()) {
                    Column {
                        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
                            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                                BooksByMonthCard(month, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }

        val charts = rule.onAllNodesWithTag(BooksByMonthTestTags.CHART, useUnmergedTree = true)
        val (ltr, rtl) = (0..1).map { charts[it].captureToImage().toPixelMap() }
        // The two charts can sit a fraction of a pixel apart, which shades the curves' edges a little differently.
        val alike = ltr.width == rtl.width && ltr.height == rtl.height &&
            (0 until ltr.width).all { x -> (0 until ltr.height).all { y -> ltr[x, y].near(rtl[x, y], EDGE_SHADING) } }
        assertTrue("The right-to-left chart differs from the left-to-right one", alike)
    }
}

/** How far a channel may stray where an edge is shaded differently: a quarter of its range. */
private const val EDGE_SHADING = 0.25f

private fun Color.near(other: Color, tolerance: Float = 0.02f): Boolean =
    abs(red - other.red) < tolerance && abs(green - other.green) < tolerance && abs(blue - other.blue) < tolerance
