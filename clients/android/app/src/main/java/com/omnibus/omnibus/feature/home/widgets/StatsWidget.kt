package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.optionValue
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The figure a Stats widget shows, with the numbers the UI words it from. */
internal sealed interface Headline {
    data class Streak(val days: Int) : Headline

    data class BooksThisYear(val books: Int) : Headline

    /** Minutes read and listened today, against [goal] when one is set. */
    data class Minutes(val today: Long, val goal: Long?) : Headline

    data class Hours(val hours: Double) : Headline

    data class Sessions(val sessions: Long) : Headline
}

private const val SECONDS_PER_HOUR = 3600.0

/** The headline [figure] reads off [summary], which the repository loaded for that figure's range. */
internal fun headline(figure: StatsFigure, summary: StatsSummary): Headline = when (figure) {
    StatsFigure.Streak -> Headline.Streak(summary.currentRunDays)
    StatsFigure.BooksThisYear -> Headline.BooksThisYear(summary.booksThisYear ?: 0)
    StatsFigure.MinutesToday -> Headline.Minutes(summary.minutesToday ?: 0, summary.minutesGoal)
    StatsFigure.HoursThisMonth -> Headline.Hours((summary.readingSeconds + summary.listeningSeconds) / SECONDS_PER_HOUR)
    StatsFigure.SessionsThisWeek -> Headline.Sessions(summary.sessions)
}

/** Seconds read and listened on each of the seven days ending on [today], oldest first. A day with none is zero. */
internal fun weekBars(activity: ReadingActivity, today: Long): List<Long> =
    (today - WEEK_DAYS + 1..today).map { activity.secondsByDay[it] ?: 0L }

private const val WEEK_DAYS = 7

/**
 * Stats: one headline figure the reader picks, and from 2×1 the last week's reading as seven bars. Tapping it opens Stats.
 */
@Composable
internal fun StatsWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    val figure = StatsFigure.fromKey(item.optionValue())
    WidgetFrame(
        kind = WidgetKind.Stats,
        size = item.size,
        state = state.map { it as WidgetData.Stats },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
    ) { data -> StatsContent(item.size, data, headline(figure, data.summary), intents) }
}

@Composable
private fun StatsContent(size: WidgetSize, data: WidgetData.Stats, headline: Headline, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val text = headlineText(headline)
    val bars = remember(data) { weekBars(data.activity, data.summary.asOfDay) }
    Column(
        Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenStats).padding(Spacing.md),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (size != WidgetSize.OneByOne) WidgetHeader(WidgetKind.Stats, onClick = null)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(text.value, style = displayTextStyle(if (size == WidgetSize.OneByOne) 28 else 34, palette.ink0), maxLines = 1, softWrap = false)
                    // The unit is small and beside the number, so a 1×1 holds both on one line.
                    text.unit?.let { Text(it, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, modifier = Modifier.padding(bottom = 5.dp)) }
                }
                Text(text.caption, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 2)
            }
            if (size != WidgetSize.OneByOne) WeekBars(bars, Modifier.weight(1f).height(if (size.rows > 1) 72.dp else 40.dp))
        }
    }
}

/** The headline's big [value], its [unit] when the number needs one beside it, and the [caption] under it. */
private data class HeadlineText(val value: String, val unit: String?, val caption: String)

@Composable
private fun headlineText(headline: Headline): HeadlineText = when (headline) {
    is Headline.Streak -> HeadlineText(headline.days.toString(), null, stringResource(R.string.home_stats_streak))
    is Headline.BooksThisYear -> HeadlineText(headline.books.toString(), null, stringResource(R.string.home_stats_books_this_year))
    is Headline.Sessions -> HeadlineText(headline.sessions.toString(), null, stringResource(R.string.home_stats_sessions))
    is Headline.Hours -> HeadlineText(stringResource(R.string.home_stats_hours_value, headline.hours), null, stringResource(R.string.home_stats_hours))
    is Headline.Minutes -> HeadlineText(
        value = headline.today.toString(),
        unit = stringResource(R.string.home_stats_minutes_unit),
        caption = when (headline.goal) {
            null -> stringResource(R.string.home_stats_minutes_today)
            else -> stringResource(R.string.home_stats_minutes_today_goal, headline.goal)
        },
    )
}

@Composable
private fun WeekBars(bars: List<Long>, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val busiest = (bars.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxSize()) {
            val gap = 4.dp.toPx()
            val width = (size.width - gap * (bars.size - 1)) / bars.size
            bars.forEachIndexed { index, seconds ->
                val height = (size.height * seconds / busiest).toFloat().coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    color = if (index == bars.lastIndex) palette.accent else palette.ink3,
                    topLeft = Offset(index * (width + gap), size.height - height),
                    size = Size(width, height),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    alpha = if (seconds == 0L) 0.35f else 1f,
                )
            }
        }
    }
}
