package com.omnibus.omnibus.feature.home.widgets

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/** Whole minutes read and listened on each of the seven days ending on [today], oldest first, as the headline counts them. A day with none is zero. */
internal fun weekBars(activity: ReadingActivity, today: Long): List<Long> =
    (today - WEEK_DAYS + 1..today).map { (activity.secondsByDay[it] ?: 0L) / SECONDS_PER_MINUTE }

private const val SECONDS_PER_MINUTE = 60L

private const val WEEK_DAYS = 7

/**
 * Stats: one headline figure the reader picks, and from 2×1 the last week's reading as seven bars, a streak line, from 2×2
 * a second figure beside the headline and day letters, and at 3×2 the year's books and the month's hours beside them. A
 * second figure is never one the headline already shows. Tapping it opens Stats.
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
        isEmpty = { it.hasNoReading() },
    ) { data -> StatsContent(item.size, figure, data, intents) }
}

/**
 * Whether the reader has never read or listened to anything, so the widget invites them to start. Only the all-time activity
 * can say: a figure's own range is empty for a reader who simply hasn't read this week, so a widget that didn't load the
 * all-time answer never calls itself empty.
 */
internal fun WidgetData.Stats.hasNoReading(): Boolean = activityIsLifetime && activity.secondsByDay.isEmpty()

@Composable
private fun StatsContent(size: WidgetSize, figure: StatsFigure, data: WidgetData.Stats, intents: HomeIntents) {
    val today = data.summary.asOfDay
    val text = headlineText(headline(figure, data.summary), size, today)
    val bars = remember(data) { weekBars(data.activity, data.summary.asOfDay) }
    val streak = data.summary.currentRunDays.takeIf { it > 0 }
    BoxWithConstraints(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenStats).widgetPadding()) {
        val width = maxWidth
        val height = maxHeight
        when (size) {
            WidgetSize.OneByOne -> OneByOneStats(figure, text, width, height)

            WidgetSize.TwoByOne, WidgetSize.ThreeByOne ->
                StripStats(size, text, streak.takeIf { figure != StatsFigure.Streak }, bars, width, height)

            WidgetSize.TwoByTwo -> TallStats(figure, text, streak, data.summary, bars, today, height)

            WidgetSize.ThreeByTwo -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                TallStats(figure, text, streak, data.summary, bars, today, height, Modifier.weight(1f))
                Box(Modifier.fillMaxHeight().width(1.dp).background(OmnibusTheme.palette.line))
                MonthColumn(figure, data, today, Modifier.width(MonthColumnWidth))
            }
        }
    }
}

private val MonthColumnWidth = 100.dp

/** A card this short drops what it can do without: it is the 360dp phone's 1×1 and 2×1. */
private val TallEnough = 84.dp

@Composable
private fun OneByOneStats(figure: StatsFigure, text: HeadlineText, width: Dp, height: Dp) {
    val palette = OmnibusTheme.palette
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            WidgetHeader(WidgetKind.Stats, onClick = null)
            Column {
                Text(
                    text = text.value,
                    style = displayTextStyle(if (height >= TallEnough) 34 else 24, palette.ink0, FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(text.caption, style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        // The figure's own glyph sits at the card's top right, where the header leaves room for it.
        if (width >= GlyphRoomWidth) {
            Icon(painterResource(figure.glyph()), contentDescription = null, tint = palette.accent, modifier = Modifier.align(Alignment.TopEnd).size(16.dp))
        }
    }
}

private val GlyphRoomWidth = 80.dp

@Composable
private fun StripStats(size: WidgetSize, text: HeadlineText, streak: Int?, bars: List<Long>, width: Dp, height: Dp) {
    val palette = OmnibusTheme.palette
    val wide = size == WidgetSize.ThreeByOne
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        WidgetHeader(WidgetKind.Stats, onClick = null)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = text.value,
                    style = displayTextStyle(if (height >= TallEnough) 28 else 24, palette.ink0, FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(text.caption, style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (streak != null && height >= TallEnough) StreakLine(streak)
            }
            val region = minOf(if (wide) 132.dp else 92.dp, width * 0.42f)
            val gap = if (wide) Spacing.sm else Spacing.xs
            WeekBars(bars, barWidth = (region - gap * 6) / 7, gap = gap, height = StripBarsHeight)
        }
    }
}

private val StripBarsHeight = 54.dp

@Composable
private fun StreakLine(days: Int) {
    Text(
        text = stringResource(R.string.home_stats_streak_line, days),
        style = uiTextStyle(11, FontWeight.SemiBold, OmnibusTheme.palette.accentText),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** From 2×2: the headline, a second figure that isn't it, and the week's bars under day letters, which take what height is left. */
@Composable
private fun TallStats(
    figure: StatsFigure,
    text: HeadlineText,
    streak: Int?,
    summary: StatsSummary,
    bars: List<Long>,
    today: Long,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    val compact = height < TallCompactHeight
    val ring = if (compact) 64.dp else GoalRingSize
    // The second figure: the goal ring, unless the headline is already minutes today, and then the streak.
    val showsStreakBeside = figure == StatsFigure.MinutesToday && streak != null
    val barsHeight = (height - HEADER_HEIGHT - Spacing.sm * 2 - ring - DayLettersHeight).coerceIn(MinDayBarsHeight, DayBarsHeight)
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
        WidgetHeader(WidgetKind.Stats, onClick = null)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = text.value,
                    style = displayTextStyle(if (compact) 32 else 40, palette.ink0, FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(text.caption, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (streak != null && figure != StatsFigure.Streak && !showsStreakBeside && !compact) StreakLine(streak)
            }
            when {
                showsStreakBeside -> StreakFigure(streak!!)
                figure != StatsFigure.MinutesToday -> summary.minutesToday?.let { GoalRing(it, summary.minutesGoal, ring) }
            }
        }
        DayBars(bars, today, barsHeight)
    }
}

private val TallCompactHeight = 200.dp
private val HEADER_HEIGHT = 18.dp
private val DayLettersHeight = 18.dp
private val MinDayBarsHeight = 36.dp

/** The streak as a figure of its own: the count over its words, for a card whose headline is something else. */
@Composable
private fun StreakFigure(days: Int) {
    val palette = OmnibusTheme.palette
    Column(horizontalAlignment = Alignment.End) {
        Text(days.toString(), style = displayTextStyle(28, palette.accentText, FontWeight.SemiBold), maxLines = 1)
        Text(stringResource(R.string.home_stats_streak), style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A ring of today's minutes against the goal, with the minutes inside. With no goal it is only the track. */
@Composable
private fun GoalRing(minutes: Long, goal: Long?, size: Dp) {
    val palette = OmnibusTheme.palette
    val fraction = if (goal != null && goal > 0) (minutes.toFloat() / goal).coerceIn(0f, 1f) else 0f
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            val inset = Offset(stroke / 2, stroke / 2)
            drawArc(palette.bg3, 0f, 360f, useCenter = false, topLeft = inset, size = arc, style = Stroke(stroke))
            if (fraction > 0f) drawArc(palette.accent, -90f, 360f * fraction, useCenter = false, topLeft = inset, size = arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(stringResource(R.string.home_stats_minutes_value, minutes), style = displayTextStyle(22, palette.ink0, FontWeight.SemiBold), maxLines = 1)
    }
}

private val GoalRingSize = 84.dp

/** Seven bars up to [height] tall, each over the letter of its weekday. */
@Composable
private fun DayBars(bars: List<Long>, today: Long, height: Dp) {
    val palette = OmnibusTheme.palette
    val letters = remember(today) { weekdayLetters(today) }
    val heights = barHeights(bars, height)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        heights.forEachIndexed { index, barHeight ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Box(Modifier.size(width = 18.dp, height = height), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(18.dp).height(barHeight).clip(RoundedCornerShape(3.dp)).background(if (index == heights.lastIndex) palette.accent else palette.bg3))
                }
                Text(
                    text = letters[index],
                    style = monoTextStyle(9, palette.ink2),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.width(18.dp),
                )
            }
        }
    }
}

private val DayBarsHeight = 81.dp

/** The year's books and the month's hours beside the 3×2's figures, leaving out the one the headline already is. */
@Composable
private fun MonthColumn(figure: StatsFigure, data: WidgetData.Stats, today: Long, modifier: Modifier = Modifier) {
    val books = data.summary.booksThisYear.takeIf { figure != StatsFigure.BooksThisYear }
    val hours = data.month?.let { roundToTenth((it.readingSeconds + it.listeningSeconds) / SECONDS_PER_HOUR) }?.takeIf { figure != StatsFigure.HoursThisMonth }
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
        Text(caption, style = uiTextStyle(10.5.sp, FontWeight.Normal, palette.ink2), maxLines = 2, overflow = TextOverflow.Ellipsis)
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

/** [hours] to the nearest tenth, so a figure that rounds to a whole number reads as one. */
internal fun roundToTenth(hours: Double): Double = Math.round(hours * 10) / 10.0

/** Hours with a tenth only when it isn't whole: "42h" and "42.5h". */
@Composable
private fun hoursText(hours: Double): String {
    val tenths = roundToTenth(hours)
    return if (tenths % 1.0 == 0.0) stringResource(R.string.home_stats_hours_whole, tenths.toInt()) else stringResource(R.string.home_stats_hours_fraction, tenths)
}

/** The year [epochDay], a count of days since 1970-01-01, falls in. */
internal fun yearOf(epochDay: Long): Int = calendarAt(epochDay).get(Calendar.YEAR)

/** The name of the month [epochDay] falls in, in [locale]. */
internal fun monthNameOf(epochDay: Long, locale: Locale = Locale.getDefault()): String = dayNames("MMMM", locale).format(calendarAt(epochDay).time)

/** The narrow weekday name of each of the seven days ending on [today], oldest first; a host with no narrow form gets the full name's first letter. */
internal fun weekdayLetters(today: Long, locale: Locale = Locale.getDefault()): List<String> {
    val narrow = dayNames("EEEEE", locale)
    val full = dayNames("EEEE", locale)
    return (today - 6..today).map { day ->
        val date = calendarAt(day).time
        narrow.format(date).let { name -> if (name == full.format(date)) name.take(1) else name }
    }
}

private fun dayNames(pattern: String, locale: Locale) = SimpleDateFormat(pattern, locale).apply { calendar = utcCalendar() }

/** The glyph that marks a figure on the 1×1, none of which is the header's own icon. */
@DrawableRes
internal fun StatsFigure.glyph(): Int = when (this) {
    StatsFigure.Streak -> R.drawable.ic_widget_sparkle
    StatsFigure.BooksThisYear -> R.drawable.ic_widget_finished
    StatsFigure.MinutesToday -> R.drawable.ic_widget_clock
    StatsFigure.HoursThisMonth -> R.drawable.ic_widget_note
    StatsFigure.SessionsThisWeek -> R.drawable.ic_tab_library
}

/** Each bar's height: its [bars] value against the busiest day's, never less than a stub so an empty day still shows. */
internal fun barHeights(bars: List<Long>, tallest: Dp): List<Dp> {
    val busiest = (bars.maxOrNull() ?: 0L).coerceAtLeast(1L)
    return bars.map { maxOf(StubBar, tallest * (it.toFloat() / busiest)) }
}

internal val StubBar = 4.dp

/** Seven bars, [barWidth] wide and [gap] apart, up to [height] tall: past days in bg3 and today in the accent. */
@Composable
private fun WeekBars(bars: List<Long>, barWidth: Dp, gap: Dp, height: Dp, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val heights = barHeights(bars, height)
    Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
        heights.forEachIndexed { index, barHeight ->
            Box(Modifier.width(barWidth).height(barHeight).clip(RoundedCornerShape(3.dp)).background(if (index == heights.lastIndex) palette.accent else palette.bg3))
        }
    }
}
