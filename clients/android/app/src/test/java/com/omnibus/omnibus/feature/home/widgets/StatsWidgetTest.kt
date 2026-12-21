package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.data.stats.randomStatsSummary
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.util.Locale

class StatsWidgetTest : DescribeSpec({

    describe("the figure stored for a Stats widget") {
        it("reads an unknown stored figure as minutes today") {
            StatsFigure.fromKey("miles_walked") shouldBe StatsFigure.MinutesToday
        }

        it("reads no stored figure as minutes today") {
            StatsFigure.fromKey(null) shouldBe StatsFigure.MinutesToday
        }
    }

    describe("the headline figure") {

        // Scenario: home-widgets › Pick a figure
        it("is the books finished this year for Books this year") {
            headline(StatsFigure.BooksThisYear, randomStatsSummary().copy(booksThisYear = 18)) shouldBe Headline.BooksThisYear(18)
        }

        it("is no books this year when the server sent none") {
            headline(StatsFigure.BooksThisYear, randomStatsSummary().copy(booksThisYear = null)) shouldBe Headline.BooksThisYear(0)
        }

        it("is the current run for the day streak") {
            headline(StatsFigure.Streak, randomStatsSummary().copy(currentRunDays = 6)) shouldBe Headline.Streak(6)
        }

        it("is the sessions of the week for Sessions this week") {
            headline(StatsFigure.SessionsThisWeek, randomStatsSummary().copy(sessions = 9)) shouldBe Headline.Sessions(9)
        }

        it("is the month's reading and listening, in hours, for Hours this month") {
            val summary = randomStatsSummary().copy(readingSeconds = 27_000, listeningSeconds = 18_000)

            headline(StatsFigure.HoursThisMonth, summary) shouldBe Headline.Hours(12.5)
        }

        context("when minutes today has a goal") {
            it("is the minutes against the goal") {
                val summary = randomStatsSummary().copy(minutesToday = 34, minutesGoal = 45)

                headline(StatsFigure.MinutesToday, summary) shouldBe Headline.Minutes(today = 34, goal = 45)
            }
        }

        context("when minutes today has no goal") {
            it("is the minutes alone") {
                val summary = randomStatsSummary().copy(minutesToday = 34, minutesGoal = null)

                headline(StatsFigure.MinutesToday, summary) shouldBe Headline.Minutes(today = 34, goal = null)
            }
        }

        context("when the server couldn't measure the minutes today") {
            it("is zero minutes") {
                headline(StatsFigure.MinutesToday, randomStatsSummary().copy(minutesToday = null, minutesGoal = null)) shouldBe
                    Headline.Minutes(today = 0, goal = null)
            }
        }
    }

    describe("the week's bars") {
        val today = 20_000L

        it("is seven days in whole minutes, oldest first, ending on the day the stats are as of") {
            val activity = ReadingActivity(
                lastDay = today,
                busiestDaySeconds = 0,
                secondsByDay = mapOf(today to 60L, today - 6 to 600L, today - 2 to 150L),
            )

            weekBars(activity, today) shouldBe listOf(10L, 0L, 0L, 0L, 2L, 0L, 1L)
        }

        it("leaves out days before the week and counts a day with no reading as zero") {
            val activity = ReadingActivity(today, 0, mapOf(today - 7 to 999L))

            weekBars(activity, today) shouldBe List(7) { 0L }
        }
    }

    describe("the heights of the bars") {
        val tallest = 300.dp

        it("are all the stub when every day holds only a 12 second session, as the headline reads 0m") {
            val today = 20_000L
            val activity = ReadingActivity(today, 12, List(7) { today - it }.associateWith { 12L })

            barHeights(weekBars(activity, today), tallest) shouldBe List(7) { StubBar }
        }

        it("scale each day against the busiest, so a day of 90 seconds against one of 30 minutes is a thirtieth of the tallest") {
            val today = 20_000L
            val activity = ReadingActivity(today, 1_800, mapOf(today to 1_800L, today - 1 to 90L))

            val heights = barHeights(weekBars(activity, today), tallest)

            heights.last() shouldBe tallest
            heights[5].value shouldBe (10f plusOrMinus 0.01f)
            heights.take(5) shouldBe List(5) { StubBar }
        }
    }

    describe("the letters under the bars") {
        it("are one letter for each weekday of the seven days ending today, oldest first") {
            // 2026-03-15 is a Sunday.
            weekdayLetters(epochDayOf("2026-03-15")!!, Locale.ENGLISH) shouldBe listOf("M", "T", "W", "T", "F", "S", "S")
        }

        it("start on whichever day a week before today was") {
            // 2026-03-12 is a Thursday, so the week began on the Friday before.
            weekdayLetters(epochDayOf("2026-03-12")!!, Locale.ENGLISH) shouldBe listOf("F", "S", "S", "M", "T", "W", "T")
        }

        it("are a single letter in any language, even where the host spells the weekday out") {
            checkAll(Exhaustive.of(Locale.ENGLISH, Locale.CHINESE, Locale.JAPANESE, Locale.forLanguageTag("ar"), Locale.GERMAN)) { locale ->
                weekdayLetters(epochDayOf("2026-03-15")!!, locale).map { it.codePointCount(0, it.length) } shouldBe List(7) { 1 }
            }
        }
    }

    describe("the hours a figure shows") {
        it("round to the nearest tenth first, so a figure just under a whole number reads as whole") {
            // 151,100 seconds is 41.97 hours, which is 42.0 to the tenth.
            roundToTenth(151_100 / 3600.0) shouldBe 42.0
        }

        it("keep a tenth when it isn't zero") {
            roundToTenth(152_000 / 3600.0) shouldBe 42.2
        }
    }

    describe("a Stats widget with nothing to show") {
        val week = randomStatsSummary()

        it("is a reader whose all-time activity is empty") {
            WidgetData.Stats(week, ReadingActivity(week.asOfDay, 0, emptyMap())).hasNoReading() shouldBe true
        }

        it("is not a reader with history who has read nothing this week") {
            val quiet = week.copy(activity = ReadingActivity(week.asOfDay, 0, emptyMap()), currentRunDays = 0, booksThisYear = 0)
            val history = ReadingActivity(week.asOfDay, 600, mapOf(week.asOfDay - 40 to 600L))

            WidgetData.Stats(quiet, history).hasNoReading() shouldBe false
        }

        it("is never one whose activity is only the figure's own range, which says nothing about their history") {
            WidgetData.Stats(week, ReadingActivity(week.asOfDay, 0, emptyMap()), activityIsLifetime = false).hasNoReading() shouldBe false
        }
    }

    describe("the glyph of a figure") {
        it("is never the icon the widget's own header already draws") {
            StatsFigure.entries.map { it.glyph() }.none { it == WidgetKind.Stats.icon() } shouldBe true
        }
    }

    describe("the date a figure's caption names") {
        it("is the year and the month of the day the stats are as of") {
            val day = epochDayOf("2026-12-31")!!

            listOf(yearOf(day), monthNameOf(day, Locale.ENGLISH)) shouldBe listOf(2026, "December")
        }
    }
})
