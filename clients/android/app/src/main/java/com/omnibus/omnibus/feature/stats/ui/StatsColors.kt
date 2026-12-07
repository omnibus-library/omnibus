package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.omnibus.omnibus.ui.theme.OmnibusPalette

/** The accent at [share] of its strength, mixed toward `bg2`: the stats' quieter series colors, as on the web page. */
internal fun OmnibusPalette.series(share: Float): Color = lerp(bg2, accent, share)

/** The series after the accent, for marks that sit beside an accent one. */
internal val OmnibusPalette.secondarySeries: Color
    get() = series(0.65f)

/**
 * The accent mixed [amount] of the way toward black: darker than the accent in both themes, where [series] grows
 * paler in the light one.
 */
internal fun OmnibusPalette.darkerAccent(amount: Float): Color = lerp(accent, Color.Black, amount)

/** How much of the accent each named genre's slice keeps, largest genre first, mixed toward `bg2`. */
private val GENRE_RAMP = listOf(1f, 0.7f, 0.5f, 0.3f)

/**
 * How far "Other" moves from `bg2` toward `ink3`. `line` would be the plain neutral, but on the dark `bg2` it all but
 * disappears, so this is a step stronger, and still apart from the ramp's palest step in both themes.
 */
private const val OTHER_INK_SHARE = 0.35f

/**
 * The color of the genre slice at [rank], 0 for the largest genre, each a step further from the accent toward the
 * card's surface. Null, for "Other", is a neutral grey.
 */
internal fun OmnibusPalette.genreColor(rank: Int?): Color =
    rank?.let { series(GENRE_RAMP[it.coerceIn(GENRE_RAMP.indices)]) } ?: lerp(bg2, ink3, OTHER_INK_SHARE)
