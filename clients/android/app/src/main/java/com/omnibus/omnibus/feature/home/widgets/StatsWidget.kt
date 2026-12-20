package com.omnibus.omnibus.feature.home.widgets

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.optionValue
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.calendarAt
import com.omnibus.omnibus.data.stats.utcCalendar
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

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
 * Stats: one headline figure the reader picks, and from 2×1 the last week's reading as seven bars, a streak line, from 2×2
 * a goal ring and day letters, and at 3×2 the year's books and the month's hours beside them. Tapping it opens Stats.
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
        nudge = WidgetNudge(R.string.home_stats_empty, intents.onOpenStats),
        isEmpty = { it.summary.hasNoReading() },
    ) { data -> StatsContent(item.size, figure, data, intents) }
}

/** Whether the reader has read or listened to nothing the stats can count, so the widget invites them to start. */
private fun StatsSummary.hasNoReading(): Boolean =
    readingSeconds + listeningSeconds == 0L && (booksThisYear ?: 0) == 0 && booksFinished == 0 && currentRunDays == 0 && longestRunDays == 0

@Composable
private fun StatsContent(size: WidgetSize, figure: StatsFigure, data: WidgetData.Stats, intents: HomeIntents) {
    val today = data.summary.asOfDay
    val text = headlineText(headline(figure, data.summary), size, today)
    val bars = remember(data) { weekBars(data.activity, data.summary.asOfDay) }
    val streak = data.summary.currentRunDays.takeIf { it > 0 && figure != StatsFigure.Streak }
    Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenStats).padding(WidgetPadding)) {
        when (size) {
            WidgetSize.OneByOne -> OneByOneStats(figure, text)

            WidgetSize.TwoByOne, WidgetSize.ThreeByOne -> StripStats(size, text, streak, bars)

            WidgetSize.TwoByTwo -> TallStats(text, streak, data.summary, bars, today)

            WidgetSize.ThreeByTwo -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                TallStats(text, streak, data.summary, bars, today, Modifier.weight(1f))
                Box(Modifier.fillMaxHeight().width(1.dp).background(OmnibusTheme.palette.line))
                MonthColumn(data, today, Modifier.width(MonthColumnWidth))
            }
        }
    }
}

private val MonthColumnWidth = 100.dp

@Composable
private fun OneByOneStats(figure: StatsFigure, text: HeadlineText) {
    val palette = OmnibusTheme.palette
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) { WidgetHeader(WidgetKind.Stats, onClick = null) }
        }
        Column {
            Text(text.value, style = displayTextStyle(34, palette.ink0, FontWeight.SemiBold), maxLines = 1, softWrap = false)
            Text(text.caption, style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 2)
        }
    }
    // The figure's own glyph sits at the card's top right, beside the header.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Icon(painterResource(figure.glyph()), contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun StripStats(size: WidgetSize, text: HeadlineText, streak: Int?, bars: List<Long>) {
    val palette = OmnibusTheme.palette
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        WidgetHeader(WidgetKind.Stats, onClick = null)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(text.value, style = displayTextStyle(28, palette.ink0, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                Text(text.caption, style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 1)
                if (streak != null) StreakLine(streak)
            }
            WeekBars(bars, barWidth = if (size == WidgetSize.ThreeByOne) 12.dp else 8.dp, gap = 6.dp, height = StripBarsHeight)
        }
    }
}

private val StripBarsHeight = 54.dp

@Composable
private fun StreakLine(days: Int) {
    Text(
        text = stringResource(R.string.home_stats_streak_line, days),
        style = uiTextStyle(11, FontWeight.SemiBold, OmnibusTheme.palette.accent),
        maxLines = 1,
    )
}

@Composable
private fun TallStats(text: HeadlineText, streak: Int?, summary: StatsSummary, bars: List<Long>, today: Long, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
        WidgetHeader(WidgetKind.Stats, onClick = null)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(text.value, style = displayTextStyle(40, palette.ink0, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                Text(text.caption, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 2)
                if (streak != null) StreakLine(streak)
            }
            summary.minutesToday?.let { GoalRing(it, summary.minutesGoal) }
        }
        DayBars(bars, today)
    }
}

/** A ring of today's minutes against the goal, with the minutes inside. With no goal it is only the track. */
@Composable
private fun GoalRing(minutes: Long, goal: Long?) {
    val palette = OmnibusTheme.palette
    val fraction = if (goal != null && goal > 0) (minutes.toFloat() / goal).coerceIn(0f, 1f) else 0f
    Box(Modifier.size(GoalRingSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val arc = Size(size.width - stroke, size.height - stroke)
            val inset = Offset(stroke / 2, stroke / 2)
            drawArc(palette.bg3, 0f, 360f, useCenter = false, topLeft = inset, size = arc, style = Stroke(stroke))
            if (fraction > 0f) drawArc(palette.accent, -90f, 360f * fraction, useCenter = false, topLeft = inset, size = arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(stringResource(R.string.home_stats_minutes_value, minutes), style = displayTextStyle(22, palette.ink0, FontWeight.SemiBold), maxLines = 1)
    }
}

private val GoalRingSize = 84.dp

/** Seven bars up to [DayBarsHeight] tall, each over the letter of its weekday. */
@Composable
private fun DayBars(bars: List<Long>, today: Long) {
    val palette = OmnibusTheme.palette
    val letters = remember(today) { weekdayLetters(today) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        val busiest = (bars.maxOrNull() ?: 0L).coerceAtLeast(1L)
        bars.forEachIndexed { index, seconds ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(width = 18.dp, height = DayBarsHeight), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(18.dp).height(barHeight(seconds, busiest, DayBarsHeight)).clip(RoundedCornerShape(3.dp)).background(if (index == bars.lastIndex) palette.accent else palette.bg3))
                }
                Text(letters[index], style = monoTextStyle(9, palette.ink2), maxLines = 1)
            }
        }
    }
}

private val DayBarsHeight = 81.dp

@Composable
private fun MonthColumn(data: WidgetData.Stats, today: Long, modifier: Modifier = Modifier) {
    val books = data.summary.booksThisYear
    val hours = data.month?.let { (it.readingSeconds + it.listeningSeconds) / SECONDS_PER_HOUR }
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically)) {
        if (books != null) FigureBlock(books.toString(), stringResource(R.string.home_stats_books_in_year, yearOf(today)))
        if (hours != null) FigureBlock(hoursText(hours), stringResource(R.string.home_stats_read_this_month))
    }
}

@Composable
private fun FigureBlock(value: String, caption: String) {
    val palette = OmnibusTheme.palette
    Column {
        Text(value, style = displayTextStyle(24, palette.ink0, FontWeight.SemiBold), maxLines = 1)
        Text(caption, style = uiTextStyle(10.5.sp, FontWeight.Normal, palette.ink2), maxLines = 2)
    }
}

/** The headline's big [value] and the [caption] under it. */
internal data class HeadlineText(val value: String, val caption: String)

@Composable
private fun headlineText(headline: Headline, size: WidgetSize, today: Long): HeadlineText = when (headline) {
    is Headline.Streak -> HeadlineText(headline.days.toString(), stringResource(R.string.home_stats_streak))
    is Headline.BooksThisYear -> HeadlineText(headline.books.toString(), stringResource(R.string.home_stats_books_in_year, yearOf(today)))
    is Headline.Sessions -> HeadlineText(headline.sessions.toString(), stringResource(R.string.home_stats_sessions))
    is Headline.Hours -> HeadlineText(hoursText(headline.hours), stringResource(R.string.home_stats_read_in, monthNameOf(today)))
    // The 1×1 spells the unit out in its caption; the wider cards have no room for more than the number and an m.
    is Headline.Minutes -> if (size == WidgetSize.OneByOne) {
        HeadlineText(
            value = headline.today.toString(),
            caption = headline.goal?.let { stringResource(R.string.home_stats_minutes_of_goal, it) } ?: stringResource(R.string.home_stats_minutes_today_plain),
        )
    } else {
        HeadlineText(
            value = stringResource(R.string.home_stats_minutes_value, headline.today),
            caption = headline.goal?.let { stringResource(R.string.home_stats_minutes_today_goal, it) } ?: stringResource(R.string.home_stats_minutes_today),
        )
    }
}

/** Hours with a tenth only when it isn't whole: "42h" and "42.5h". */
@Composable
private fun hoursText(hours: Double): String =
    if (hours % 1.0 == 0.0) stringResource(R.string.home_stats_hours_whole, hours.toInt()) else stringResource(R.string.home_stats_hours_fraction, hours)

/** The year [epochDay], a count of days since 1970-01-01, falls in. */
internal fun yearOf(epochDay: Long): Int = calendarAt(epochDay).get(Calendar.YEAR)

/** The name of the month [epochDay] falls in, in [locale]. */
internal fun monthNameOf(epochDay: Long, locale: Locale = Locale.getDefault()): String = dayNames("MMMM", locale).format(calendarAt(epochDay).time)

/** The first letter of the weekday name of each of the seven days ending on [today], oldest first. */
internal fun weekdayLetters(today: Long, locale: Locale = Locale.getDefault()): List<String> =
    (today - 6..today).map { dayNames("EEE", locale).format(calendarAt(it).time).take(1).uppercase(locale) }

private fun dayNames(pattern: String, locale: Locale) = SimpleDateFormat(pattern, locale).apply { calendar = utcCalendar() }

/** The glyph that marks a figure on the 1×1. */
@DrawableRes
internal fun StatsFigure.glyph(): Int = when (this) {
    StatsFigure.Streak -> R.drawable.ic_widget_sparkle
    StatsFigure.BooksThisYear -> R.drawable.ic_widget_finished
    StatsFigure.MinutesToday, StatsFigure.SessionsThisWeek -> R.drawable.ic_widget_bars
    StatsFigure.HoursThisMonth -> R.drawable.ic_widget_note
}

/** A bar's height: [seconds] against the [busiest] day, never less than a stub so an empty day still shows. */
private fun barHeight(seconds: Long, busiest: Long, tallest: Dp): Dp = maxOf(StubBar, tallest * (seconds.toFloat() / busiest))

private val StubBar = 4.dp

/** Seven bars, [barWidth] wide and [gap] apart, up to [height] tall: past days in bg3 and today in the accent. */
@Composable
private fun WeekBars(bars: List<Long>, barWidth: Dp, gap: Dp, height: Dp, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val busiest = (bars.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
        bars.forEachIndexed { index, seconds ->
            Box(Modifier.width(barWidth).height(barHeight(seconds, busiest, height)).clip(RoundedCornerShape(3.dp)).background(if (index == bars.lastIndex) palette.accent else palette.bg3))
        }
    }
}
