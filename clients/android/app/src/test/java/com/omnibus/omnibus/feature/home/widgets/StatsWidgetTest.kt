package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.data.stats.randomStatsSummary
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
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

        it("is seven days, oldest first, ending on the day the stats are as of") {
            val activity = ReadingActivity(
                lastDay = today,
                busiestDaySeconds = 0,
                secondsByDay = mapOf(today to 60L, today - 6 to 600L, today - 2 to 120L),
            )

            weekBars(activity, today) shouldBe listOf(600L, 0L, 0L, 0L, 120L, 0L, 60L)
        }

        it("leaves out days before the week and counts a day with no reading as zero") {
            val activity = ReadingActivity(today, 0, mapOf(today - 7 to 999L))

            weekBars(activity, today) shouldBe List(7) { 0L }
        }
    }

    describe("the letters under the bars") {
        it("are the weekdays of the seven days ending today, oldest first") {
            // 2026-03-15 is a Sunday.
            weekdayLetters(epochDayOf("2026-03-15")!!, Locale.ENGLISH) shouldBe listOf("M", "T", "W", "T", "F", "S", "S")
        }

        it("start on whichever day a week before today was") {
            // 2026-03-12 is a Thursday, so the week began on the Friday before.
            weekdayLetters(epochDayOf("2026-03-12")!!, Locale.ENGLISH) shouldBe listOf("F", "S", "S", "M", "T", "W", "T")
        }
    }

    describe("the date a figure's caption names") {
        it("is the year and the month of the day the stats are as of") {
            val day = epochDayOf("2026-12-31")!!

            listOf(yearOf(day), monthNameOf(day, Locale.ENGLISH)) shouldBe listOf(2026, "December")
        }
    }
})
