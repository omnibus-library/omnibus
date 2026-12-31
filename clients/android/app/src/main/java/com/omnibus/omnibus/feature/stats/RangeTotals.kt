package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsSummary
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MINUS = "−"
private const val NO_VALUE = "—"
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_TENTH_HOUR = 360L
private const val TEN_HOURS = 36_000L
private const val MAX_STARS = 5.0
private const val FLAT_PERCENT = 0.5
private const val FLAT_STARS = 0.05

/** Which range totals tile a [RangeTotalTile] is. Tiles come in this order. */
enum class RangeTotal { Finished, PagesRead, Listening, HowYouRated }

/** Whether a comparison badge shows a rise ("+18", "new"), a fall, or no change. */
enum class BadgeTone { Up, Down, Flat }

/**
 * A tile's comparison with the same stretch of the range before.
 *
 * @property badge The badge's text, or null for no badge.
 * @property fill How full the bar is, from 0 to 1.
 */
data class TileComparison(val badge: String?, val tone: BadgeTone, val fill: Float)

/**
 * One range totals tile.
 *
 * @property value The figure, such as "1,167" or "—".
 * @property unit The unit after it, such as "pages", or empty for none.
 * @property comparison The badge and bar, or null in Lifetime, where there is nothing to compare with.
 */
data class RangeTotalTile(
    val total: RangeTotal,
    val value: String,
    val unit: String,
    val comparison: TileComparison?,
) {

    /** What a screen reader says for the tile, as "Finished, 4 books, flat", after its [label]. */
    fun spoken(label: String): String {
        val figure = if (unit.isEmpty()) value else "$value $unit"
        return listOfNotNull(label, figure, comparison?.badge).joinToString(", ")
    }
}

/** The four range totals tiles for [summary], the summary of [range], in their order. */
fun rangeTotals(summary: StatsSummary, range: StatsRange): List<RangeTotalTile> {
    // A server that doesn't send the stretch before has nothing to compare with, as in Lifetime.
    val previous = summary.previous?.takeIf { range != StatsRange.Lifetime }
    val pages = summary.pagesRead
    val listening = listeningValue(summary.listeningSeconds)
    val stars = summary.averageStars
    return listOf(
        RangeTotalTile(
            total = RangeTotal.Finished,
            value = formatWholeNumber(summary.booksFinished.toLong()),
            unit = if (summary.booksFinished == 1) "book" else "books",
            comparison = previous?.let { countComparison(summary.booksFinished.toLong(), it.booksFinished.toLong()) },
        ),
        RangeTotalTile(
            total = RangeTotal.PagesRead,
            value = when {
                pages != null -> formatWholeNumber(pages)
                summary.isAudioOnly() -> "0"
                else -> NO_VALUE
            },
            unit = when {
                pages == 1L -> "page"
                pages != null || summary.isAudioOnly() -> "pages"
                else -> ""
            },
            comparison = previous?.let { percentComparison(pages ?: 0L, it.pagesRead) },
        ),
        RangeTotalTile(
            total = RangeTotal.Listening,
            value = listening.first,
            unit = listening.second,
            comparison = previous?.let { percentComparison(summary.listeningSeconds, it.listeningSeconds) },
        ),
        RangeTotalTile(
            total = RangeTotal.HowYouRated,
            value = stars?.let { oneDecimal(it) } ?: NO_VALUE,
            unit = if (stars == null) "" else "★ avg",
            comparison = previous?.let { starsComparison(stars, it.averageStars) },
        ),
    )
}

/** Listening with no reading at all, the one range with no page estimate whose pages read are 0 rather than unknown. */
private fun StatsSummary.isAudioOnly(): Boolean =
    pagesDetail.audioBooks > 0 && pagesDetail.measuredBooks == 0 && pagesDetail.unmeasuredBooks == 0

/** Minutes under an hour, hours to one decimal under ten, and whole hours from ten, all rounded down. */
private fun listeningValue(seconds: Long): Pair<String, String> {
    val time = seconds.coerceAtLeast(0)
    return when {
        time < SECONDS_PER_HOUR -> "${time / SECONDS_PER_MINUTE}" to "min"
        time < TEN_HOURS -> (time / SECONDS_PER_TENTH_HOUR).let { "${it / 10}.${it % 10}" } to "hours"
        else -> "${time / SECONDS_PER_HOUR}" to "hours"
    }
}

/** [value] to one decimal, rounded half up as it is written, so 4.35 reads "4.4". */
private fun oneDecimal(value: Double): String = BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toPlainString()

/** How close [current] has come to [previous], up to full. With no [previous], full when there is any [current]. */
private fun fill(current: Long, previous: Long): Float = when {
    previous <= 0 -> if (current > 0) 1f else 0f
    else -> (current.toFloat() / previous).coerceIn(0f, 1f)
}

private fun toneOf(change: Double): BadgeTone = when {
    change > 0 -> BadgeTone.Up
    change < 0 -> BadgeTone.Down
    else -> BadgeTone.Flat
}

/** A change in whole books: "+2", "−1" or "flat". */
private fun countComparison(current: Long, previous: Long): TileComparison {
    val change = current - previous
    return TileComparison(
        badge = when {
            change > 0 -> "+$change"
            change < 0 -> "$MINUS${-change}"
            else -> "flat"
        },
        tone = toneOf(change.toDouble()),
        fill = fill(current, previous),
    )
}

/** A change as a whole percent: "+12%", "−12%", "flat" under half a percent, or "new" from nothing. */
private fun percentComparison(current: Long, previous: Long): TileComparison {
    val fill = fill(current, previous)
    if (previous <= 0) {
        return if (current > 0) TileComparison("new", BadgeTone.Up, fill) else TileComparison("flat", BadgeTone.Flat, fill)
    }
    val change = (current - previous) * 100.0 / previous
    if (abs(change) < FLAT_PERCENT) return TileComparison("flat", BadgeTone.Flat, fill)
    val percent = abs(change).roundToLong()
    return TileComparison("${if (change > 0) "+" else MINUS}$percent%", toneOf(change), fill)
}

/**
 * A change in average stars, to one decimal, on a bar filled to the average out of 5. No badge when nothing in the range
 * was rated, and "new" when nothing in the stretch before was.
 */
private fun starsComparison(current: Double?, previous: Double?): TileComparison {
    if (current == null) return TileComparison(badge = null, tone = BadgeTone.Flat, fill = 0f)
    val fill = (current / MAX_STARS).toFloat().coerceIn(0f, 1f)
    if (previous == null) return TileComparison("new", BadgeTone.Up, fill)
    val change = current - previous
    if (abs(change) < FLAT_STARS) return TileComparison("flat", BadgeTone.Flat, fill)
    return TileComparison("${if (change > 0) "+" else MINUS}${oneDecimal(abs(change))}", toneOf(change), fill)
}
