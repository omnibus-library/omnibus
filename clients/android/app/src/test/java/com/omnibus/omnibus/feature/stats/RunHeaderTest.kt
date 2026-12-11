package com.omnibus.omnibus.feature.stats

import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.data.stats.randomReadingActivity
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

/** The overall summary of a reader on a [current] day run whose longest on record is [longest] days. */
private fun runOf(current: Int, longest: Int) =
    randomStatsSummary().copy(currentRunDays = current, longestRunDays = longest)

/** An activity ending on a random day with [seconds] on the days that many days before it. */
private fun activityOf(vararg seconds: Pair<Int, Long>): ReadingActivity {
    val lastDay = randomReadingActivity().lastDay
    return ReadingActivity(
        lastDay = lastDay,
        busiestDaySeconds = (seconds.maxOfOrNull { it.second } ?: 0L) + randomLong(0L..3_600L),
        secondsByDay = seconds.associate { (daysAgo, time) -> lastDay - daysAgo to time },
    )
}

/** Which of [spark]'s days, as days before its last, are in the run. */
private fun runDaysAgo(spark: Spark): List<Int> =
    spark.bars.mapIndexedNotNull { index, bar -> (spark.bars.size - 1 - index).takeIf { bar.inRun } }.sorted()

class RunHeaderTest : DescribeSpec({

    describe("the kicker") {

        context("when the reader is on a run") {

            it("reads You are on a run, however long the run") {
                checkAll(seeded(), Arb.int(1..1_000)) { days ->
                    runHeader(runOf(days, randomInt(0..1_000))).kicker shouldBe "You are on a run"
                }
            }
        }

        context("when the run is 0") {

            it("reads No run right now") {
                runHeader(runOf(0, randomInt(0..1_000))).kicker shouldBe "No run right now"
            }
        }
    }

    describe("the run") {

        it("reads its days") {
            checkAll(Exhaustive.of(0 to "0 days", 1 to "1 day", 3 to "3 days", 1_200 to "1,200 days")) { (days, run) ->
                runHeader(runOf(days, randomInt(0..1_000))).run shouldBe run
            }
        }
    }

    describe("the longest-run line") {

        context("when a longer run is on record") {

            it("names the longest") {
                runHeader(runOf(1, 5)).longestLine shouldBe "Your longest ever is 5 days."
            }

            it("says 1 day for a longest run of one") {
                runHeader(runOf(0, 1)).longestLine shouldBe "Your longest ever is 1 day."
            }
        }

        context("when the current run is at least as long as any on record") {

            it("says it is the longest, however long it is") {
                checkAll(Exhaustive.of(1 to 1, 6 to 6, 7 to 6)) { (current, longest) ->
                    runHeader(runOf(current, longest)).longestLine shouldBe "That is the longest run you have recorded."
                }
            }
        }

        context("when no run is on record") {

            it("is not shown") {
                runHeader(runOf(0, 0)).longestLine.shouldBeNull()
            }
        }
    }

    describe("the year count") {

        it("names this year") {
            val summary = randomStatsSummary().copy(asOfDay = day("2026-12-31"), booksThisYear = randomInt(0..100))

            runHeader(summary).yearCount?.label shouldBe "2026 so far"
        }

        it("counts the year's books") {
            val count = runHeader(randomStatsSummary().copy(booksThisYear = 18)).yearCount

            count?.count to count?.unit shouldBe ("18" to "books")
        }

        context("when one book was finished") {

            it("reads book") {
                runHeader(randomStatsSummary().copy(booksThisYear = 1)).yearCount?.unit shouldBe "book"
            }
        }

        context("when the server doesn't send it") {

            it("is not shown") {
                runHeader(randomStatsSummary().copy(booksThisYear = null)).yearCount.shouldBeNull()
            }
        }
    }

    describe("the spark's weeks") {

        it("are as many whole weeks as fit with 8dp bars 2dp apart") {
            checkAll(
                Exhaustive.of(
                    68.dp to 1,
                    137.dp to 1,
                    138.dp to 2,
                    372.dp to 5,
                    558.dp to 8,
                    627.dp to 8,
                    628.dp to 9,
                ),
            ) { (width, weeks) ->
                sparkWeeks(width) shouldBe weeks
            }
        }

        context("when not even a week fits") {

            it("is one week") {
                sparkWeeks(randomInt(0..67).dp) shouldBe 1
            }
        }

        context("when more weeks fit than the reading activity holds") {

            it("is the activity's 26 weeks") {
                sparkWeeks(randomInt(1_818..5_000).dp) shouldBe 26
            }
        }
    }

    describe("the spark's bars") {

        it("are one per day of its weeks, whatever the weeks") {
            checkAll(seeded(), Arb.int(1..26)) { weeks ->
                spark(randomReadingActivity(), randomInt(0..400), weeks).bars shouldHaveSize weeks * 7
            }
        }

        it("end today") {
            val activity = randomReadingActivity()

            spark(activity, randomInt(0..400), randomInt(1..26)).bars.last().day shouldBe activity.lastDay
        }

        it("run day by day, oldest first") {
            val bars = spark(randomReadingActivity(), randomInt(0..400), randomInt(1..26)).bars

            bars.zipWithNext { older, newer -> newer.day - older.day }.distinct() shouldBe listOf(1L)
        }

        it("are as tall as their day's time relative to the busiest day shown") {
            val bars = spark(activityOf(0 to 900L, 2 to 3_600L, 3 to 1_800L, 30 to 7_200L), 0, 1).bars

            bars.takeLast(4).map { it.share } shouldBe listOf(0.5f, 1f, 0f, 0.25f)
        }

        it("count the days with any reading or listening") {
            spark(activityOf(0 to 60L, 4 to 600L, 6 to 1L, 7 to 600L), 0, 1).activeDays shouldBe 3
        }

        context("when a day is idle") {

            it("is a stub, not an active day") {
                val bar = spark(activityOf(0 to 600L), 0, 1).bars.first()

                bar.share to bar.active shouldBe (0f to false)
            }
        }

        context("when no day shown is active") {

            it("are all stubs") {
                spark(activityOf(), 0, randomInt(1..26)).bars.map { it.share }.distinct() shouldBe listOf(0f)
            }
        }
    }

    describe("the run in the spark") {

        context("when the run includes today") {

            it("highlights its days") {
                val spark = spark(activityOf(0 to 60L, 1 to 60L, 2 to 60L, 4 to 60L), 3, 1)

                runDaysAgo(spark) shouldBe listOf(0, 1, 2)
            }
        }

        context("when the run ended yesterday") {

            it("highlights its days, up to yesterday") {
                val spark = spark(activityOf(1 to 60L, 2 to 60L, 3 to 60L, 5 to 60L), 3, 1)

                runDaysAgo(spark) shouldBe listOf(1, 2, 3)
            }
        }

        context("when the run is 0") {

            it("highlights nothing") {
                spark(activityOf(3 to 60L, 4 to 60L), 0, 1).bars.count { it.inRun } shouldBe 0
            }
        }

        context("when the run is longer than the spark") {

            it("highlights every active day shown") {
                val spark = spark(activityOf(*Array(14) { it to 60L }), 40, 1)

                spark.bars.all { it.inRun } shouldBe true
            }
        }

        context("when a run day has no time") {

            it("leaves it a stub out of the run") {
                val spark = spark(activityOf(0 to 60L, 1 to 0L, 2 to 60L), 3, 1)

                runDaysAgo(spark) shouldBe listOf(0, 2)
            }
        }
    }

    describe("the label under the spark's start") {

        it("counts its weeks") {
            checkAll(Exhaustive.of(1 to "1 week ago", 5 to "5 weeks ago")) { (weeks, label) ->
                sparkStartLabel(weeks) shouldBe label
            }
        }
    }

    describe("the spark's screen reader summary") {

        it("names its weeks and active days") {
            checkAll(
                Exhaustive.of(
                    activityOf(0 to 60L) to 1 to "Daily reading, last 1 week. 1 active day.",
                    activityOf(*Array(12) { it * 2 to 60L }) to 5 to "Daily reading, last 5 weeks. 12 active days.",
                    activityOf() to 2 to "Daily reading, last 2 weeks. 0 active days.",
                ),
            ) { (input, summary) ->
                val (activity, weeks) = input
                sparkSummary(spark(activity, randomInt(0..400), weeks)) shouldBe summary
            }
        }
    }
})
