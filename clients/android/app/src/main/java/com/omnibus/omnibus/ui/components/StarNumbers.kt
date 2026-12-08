package com.omnibus.omnibus.ui.components

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.floor

/** The nearest multiple of half a star, with halves rounding up, clamped to 0..5. NaN is zero. */
internal fun halfStarRound(value: Float): Float =
    if (value.isNaN()) 0f else (floor(value * 2f + 0.5f) / 2f).coerceIn(0f, 5f)

/**
 * A number for display: rounded half up to one decimal, with a trailing ".0" dropped and the locale's decimal
 * separator. It rounds the decimal text of the float, so 4.35 reads "4.4" as a reader expects.
 */
internal fun starNumber(value: Float, locale: Locale): String {
    if (!value.isFinite()) return "0"
    val rounded = BigDecimal(value.toString()).setScale(1, RoundingMode.HALF_UP)
    return DecimalFormat("0.#", DecimalFormatSymbols.getInstance(locale)).format(rounded)
}
