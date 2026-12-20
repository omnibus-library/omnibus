package com.omnibus.omnibus.data.stats

import com.omnibus.omnibus.data.audiobook.position.DeviceTimeZone
import com.omnibus.omnibus.testing.TestTimeSource
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.reply
import com.omnibus.omnibus.testing.testOmnibusHttpClient
import com.omnibus.omnibus.testing.unmockAndroidLog
import com.omnibus.omnibus.testing.unreachableUrl
import com.omnibus.omnibus.testing.withMockServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl

/** 2026-03-15T23:30:00Z. */
private const val LATE_ON_15_MARCH = 1_773_617_400_000L

/** An answer whose local time fields are all null. */
private const val NULL_LOCAL_TIME = """{"heatmap":[],"hour_of_day":null,"day_of_week":null,"unzoned_seconds":null}"""

private fun body(asOfDay: String, vararg days: Pair<String, Long>): String =
    """{"as_of_day":"$asOfDay","heatmap":[${days.joinToString(",") { (day, seconds) ->
        """{"day":"$day","seconds":$seconds}"""
    }}]}"""

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

private val NO_RECORDS = StatsRecords(null, null, null, null, null)

class DefaultStatsRepositoryTest : DescribeSpec({

    fun sut(
        baseUrl: HttpUrl? = null,
        timeSource: TestTimeSource = TestTimeSource(randomLong()),
        zone: TimeZone = TimeZone.getTimeZone("UTC"),
    ) = DefaultStatsRepository(
        ioDispatcher = Dispatchers.Unconfined,
        omnibusHttpClient = testOmnibusHttpClient(baseUrl),
        timeSource = timeSource,
        deviceTimeZone = DeviceTimeZone { zone },
    )

    /** The summary the server's answer [body] reads as. */
    suspend fun summaryOf(body: String): StatsSummary = withMockServer(reply(200, body)) { server ->
        sut(server.url("/")).load(randomStatsRange()).shouldBeTypeOf<StatsResult.Success>().summary
    }

    /** The activity the server's answer [body] reads as. */
    suspend fun activityOf(
        body: String,
        timeSource: TestTimeSource = TestTimeSource(randomLong()),
        zone: TimeZone = TimeZone.getTimeZone("UTC"),
    ): ReadingActivity = withMockServer(reply(200, body)) { server ->
        sut(server.url("/"), timeSource, zone).load(StatsRange.Lifetime).shouldBeTypeOf<StatsResult.Success>().summary
            .activity
    }

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("the request") {

        it("gets the stats") {
            withMockServer(reply(200, body("2026-03-15"))) { server ->
                sut(server.url("/")).load(randomStatsRange())

                val request = server.takeRequest()
                request.method shouldBe "GET"
                request.url.encodedPath shouldBe "/api/stats"
            }
        }

        it("asks for the range, whichever it is") {
            checkAll(
                Exhaustive.of(
                    StatsRange.Week to "week",
                    StatsRange.Month to "month",
                    StatsRange.Year to "year",
                    StatsRange.Lifetime to "all_time",
                ),
            ) { (range, query) ->
                withMockServer(reply(200, body("2026-03-15"))) { server ->
                    sut(server.url("/")).load(range)

                    server.takeRequest().url.queryParameter("range") shouldBe query
                }
            }
        }

        it("sends the device's offset at this moment in minutes, daylight saving included") {
            checkAll(
                Exhaustive.of(
                    Triple("America/New_York", LATE_ON_15_MARCH, "-240"),
                    Triple("America/New_York", LATE_ON_15_MARCH - 60L * 86_400_000L, "-300"),
                    Triple("Asia/Kolkata", LATE_ON_15_MARCH, "330"),
                    Triple("UTC", LATE_ON_15_MARCH, "0"),
                ),
            ) { (zone, now, offset) ->
                withMockServer(reply(200, body("2026-03-15"))) { server ->
                    sut(server.url("/"), TestTimeSource(now), TimeZone.getTimeZone(zone)).load(randomStatsRange())

                    server.takeRequest().url.queryParameter("utc_offset_minutes") shouldBe offset
                }
            }
        }
    }

    describe("reading the activity") {

        it("maps the chart's last day and each active day's seconds") {
            val activity = activityOf(body("2026-03-15", "2026-03-14" to 600L, "2026-03-15" to 90L))

            activity shouldBe ReadingActivity(
                lastDay = day("2026-03-15"),
                busiestDaySeconds = 600L,
                secondsByDay = mapOf(day("2026-03-14") to 600L, day("2026-03-15") to 90L),
            )
        }

        it("ignores keys it does not know") {
            val body = """{"range":"all_time","sessions":3,"top_authors":[{"name":"A","seconds":1}],""" +
                """"as_of_day":"2026-03-15","heatmap":[{"day":"2026-03-15","seconds":60,"extra":true}]}"""

            activityOf(body).secondsByDay shouldBe mapOf(day("2026-03-15") to 60L)
        }

        it("takes the busiest day from days older than the chart") {
            val activity = activityOf(body("2026-03-15", "2025-01-01" to 14_400L, "2026-03-15" to 3_600L))

            activity.busiestDaySeconds shouldBe 14_400L
        }

        it("keeps only the 182 days ending on the last day") {
            // 2025-09-15 is 181 days before 2026-03-15.
            val activity = activityOf(
                body("2026-03-15", "2025-09-14" to 1L, "2025-09-15" to 2L, "2026-03-15" to 3L, "2026-03-16" to 4L),
            )

            activity.secondsByDay shouldBe mapOf(day("2025-09-15") to 2L, day("2026-03-15") to 3L)
        }

        it("leaves out a day with no time") {
            activityOf(body("2026-03-15", "2026-03-15" to 0L)).secondsByDay shouldBe emptyMap()
        }

        it("leaves out a day whose date it cannot read") {
            val activity = activityOf(body("2026-03-15", "2026-02-30" to 500L, "2026-03-15" to 60L))

            activity.secondsByDay shouldBe mapOf(day("2026-03-15") to 60L)
        }

        context("when the as-of day cannot be read") {

            it("ends on the day it is in the device's time zone, however the day is wrong") {
                checkAll(Exhaustive.of("{\"heatmap\":[]}", body(""), body("yesterday"), body("2026-13-01"))) { body ->
                    val activity = activityOf(
                        body,
                        timeSource = TestTimeSource(LATE_ON_15_MARCH),
                        zone = TimeZone.getTimeZone("Asia/Tokyo"),
                    )

                    activity.lastDay shouldBe day("2026-03-16")
                }
            }
        }
    }

    describe("reading the totals") {

        it("maps each figure the server sends") {
            val summary = summaryOf(
                """{"as_of_day":"2026-03-15","heatmap":[],"reading_seconds":4200,"listening_seconds":3600,""" +
                    """"books_finished":3,"pages_read":1167,"avg_stars":4.25,""" +
                    """"pages_detail":{"measured_books":2,"unmeasured_books":1,"audio_books":4},""" +
                    """"previous":{"books_finished":1,"avg_stars":3.5,"listening_seconds":60,"pages_read":900},""" +
                    """"current_streak_days":3,"longest_streak_days":12,"books_this_year":18,""" +
                    """"genre_share":[{"name":"Fantasy","books":5},{"name":"Horror","books":2}],""" +
                    """"genre_tagged_books":6,"books_active":8,""" +
                    """"superlatives":{"longest_book":{"book_uuid":"b1","title":"Dune","value":897}},""" +
                    """"busiest_week_start":"2026-03-09","busiest_week_seconds":19800,""" +
                    """"top_authors":[{"name":"Le Guin","seconds":7200}],"top_tags":[{"name":"Fantasy","seconds":3600}],""" +
                    """"books_per_month":[{"month":"2026-02","books":2},{"month":"2026-03","books":1}],""" +
                    """"finished_books":[{"book_uuid":"b2","title":"Dune","author":"Frank Herbert",""" +
                    """"finished_at":1773500000,"cover_url":"/api/covers/b2","rating":4.5}]}""",
            )

            summary.copy(activity = ReadingActivity(0L, 0L, emptyMap())) shouldBe StatsSummary(
                asOfDay = day("2026-03-15"),
                activity = ReadingActivity(0L, 0L, emptyMap()),
                readingSeconds = 4_200L,
                listeningSeconds = 3_600L,
                booksFinished = 3,
                pagesRead = 1_167L,
                pagesDetail = PagesDetail(measuredBooks = 2, unmeasuredBooks = 1, audioBooks = 4),
                averageStars = 4.25,
                previous = PeriodTotals(booksFinished = 1, averageStars = 3.5, listeningSeconds = 60L, pagesRead = 900L),
                currentRunDays = 3,
                longestRunDays = 12,
                booksThisYear = 18,
                secondsByHour = List(HOURS_PER_DAY) { 0L },
                secondsByWeekday = List(WEEKDAYS) { 0L },
                unzonedSeconds = 0L,
                genreShares = listOf(GenreShare("Fantasy", 5), GenreShare("Horror", 2)),
                genreTaggedBooks = 6,
                booksActive = 8,
                records = NO_RECORDS.copy(longestBook = BookRecord("b1", "Dune", 897L)),
                busiestWeekStartDay = day("2026-03-09"),
                busiestWeekSeconds = 19_800L,
                topAuthors = listOf(RankedTime("Le Guin", 7_200L)),
                topSubjects = listOf(RankedTime("Fantasy", 3_600L)),
                booksPerMonth = listOf(MonthBooks(2026, 2, 2), MonthBooks(2026, 3, 1)),
                finishedBooks = listOf(FinishedBook("b2", "Dune", "Frank Herbert", hasCover = true, rating = 4.5)),
            )
        }

        context("when the server sends the sessions and the daily minutes goal") {
            // Scenario: home-widgets › Pick a figure
            it("reads the sessions, the minutes today and the minutes goal") {
                val summary = summaryOf(
                    """{"as_of_day":"2026-03-15","heatmap":[],"sessions":14,""" +
                        """"daily_goals":{"minutes":{"kind":"minutes","target":45,"current":34,"day":"2026-03-15"},""" +
                        """"pages":null,"pages_today":10,"minutes_today":34}}""",
                )

                listOf(summary.sessions, summary.minutesToday, summary.minutesGoal) shouldBe listOf(14L, 34L, 45L)
            }

            it("reads the minutes today when no goal is set") {
                val summary = summaryOf(
                    """{"as_of_day":"2026-03-15","heatmap":[],"daily_goals":{"minutes":null,"minutes_today":12}}""",
                )

                listOf(summary.minutesToday, summary.minutesGoal) shouldBe listOf(12L, null)
            }
        }

        context("when the sessions and the daily goals are absent or null") {
            it("reads no sessions and no minutes") {
                listOf(
                    summaryOf(body("2026-03-15")),
                    summaryOf("""{"as_of_day":"2026-03-15","heatmap":[],"sessions":null,"daily_goals":null}"""),
                ).forEach { summary ->
                    listOf(summary.sessions, summary.minutesToday, summary.minutesGoal) shouldBe listOf(0L, null, null)
                }
            }
        }

        context("when the figures are absent") {

            it("reads none of them as zero, unknown or not sent") {
                val summary = summaryOf(body("2026-03-15"))

                summary.copy(activity = ReadingActivity(0L, 0L, emptyMap())) shouldBe StatsSummary(
                    asOfDay = day("2026-03-15"),
                    activity = ReadingActivity(0L, 0L, emptyMap()),
                    readingSeconds = 0L,
                    listeningSeconds = 0L,
                    booksFinished = 0,
                    pagesRead = null,
                    pagesDetail = PagesDetail(0, 0, 0),
                    averageStars = null,
                    previous = null,
                    currentRunDays = 0,
                    longestRunDays = 0,
                    booksThisYear = null,
                    secondsByHour = List(HOURS_PER_DAY) { 0L },
                    secondsByWeekday = List(WEEKDAYS) { 0L },
                    unzonedSeconds = 0L,
                    genreShares = emptyList(),
                    genreTaggedBooks = 0,
                    booksActive = 0,
                    records = NO_RECORDS,
                    busiestWeekStartDay = null,
                    busiestWeekSeconds = 0L,
                    topAuthors = emptyList(),
                    topSubjects = emptyList(),
                    booksPerMonth = emptyList(),
                    finishedBooks = emptyList(),
                )
            }
        }

        context("when the figures are null") {

            it("reads them as zero, unknown or not sent") {
                val summary = summaryOf(
                    """{"as_of_day":"2026-03-15","heatmap":[],"reading_seconds":null,"listening_seconds":null,""" +
                        """"books_finished":null,"pages_read":null,"avg_stars":null,"pages_detail":null,""" +
                        """"previous":null,"current_streak_days":null,"longest_streak_days":null,""" +
                        """"books_this_year":null,"genre_share":null,"genre_tagged_books":null,"books_active":null,""" +
                        """"superlatives":null,"busiest_week_start":null,"busiest_week_seconds":null,""" +
                        """"top_authors":null,"top_tags":null,"books_per_month":null,""" +
                        """"finished_books":null}""",
                )

                summary.copy(activity = ReadingActivity(0L, 0L, emptyMap())) shouldBe StatsSummary(
                    asOfDay = day("2026-03-15"),
                    activity = ReadingActivity(0L, 0L, emptyMap()),
                    readingSeconds = 0L,
                    listeningSeconds = 0L,
                    booksFinished = 0,
                    pagesRead = null,
                    pagesDetail = PagesDetail(0, 0, 0),
                    averageStars = null,
                    previous = null,
                    currentRunDays = 0,
                    longestRunDays = 0,
                    booksThisYear = null,
                    secondsByHour = List(HOURS_PER_DAY) { 0L },
                    secondsByWeekday = List(WEEKDAYS) { 0L },
                    unzonedSeconds = 0L,
                    genreShares = emptyList(),
                    genreTaggedBooks = 0,
                    booksActive = 0,
                    records = NO_RECORDS,
                    busiestWeekStartDay = null,
                    busiestWeekSeconds = 0L,
                    topAuthors = emptyList(),
                    topSubjects = emptyList(),
                    booksPerMonth = emptyList(),
                    finishedBooks = emptyList(),
                )
            }
        }

        context("when the stretch before has no rating") {

            it("reads its average as unknown") {
                val summary = summaryOf(
                    """{"heatmap":[],"previous":{"books_finished":0,"avg_stars":null,""" +
                        """"listening_seconds":0,"pages_read":0}}""",
                )

                summary.previous shouldBe PeriodTotals(0, null, 0L, 0L)
            }
        }
    }

    describe("reading the genres") {

        it("keeps each genre with its books, in the server's order") {
            val summary = summaryOf(
                """{"heatmap":[],"genre_share":[{"name":"Horror","books":2},{"name":"Fantasy","books":5}]}""",
            )

            summary.genreShares shouldBe listOf(GenreShare("Horror", 2), GenreShare("Fantasy", 5))
        }

        it("leaves out a genre with no books") {
            val summary = summaryOf(
                """{"heatmap":[],"genre_share":[{"name":"Horror","books":0},{"name":"Fantasy","books":-1},""" +
                    """{"name":"Mystery"}]}""",
            )

            summary.genreShares shouldBe emptyList()
        }
    }

    describe("reading the standouts") {

        it("maps each record") {
            val summary = summaryOf(
                """{"heatmap":[],"superlatives":{""" +
                    """"longest_book":{"book_uuid":"b1","title":"Dune","author":"Frank Herbert","value":897},""" +
                    """"shortest_book":{"book_uuid":"b2","title":"Animal Farm","author":null,"value":112},""" +
                    """"fastest_read":{"book_uuid":"b3","title":"The Hunger Games","value":2},""" +
                    """"longest_sit":{"book_uuid":"b4","title":"Piranesi","value":7740},""" +
                    """"biggest_day":{"day":"2026-03-11","seconds":7740}}}""",
            )

            summary.records shouldBe StatsRecords(
                longestBook = BookRecord("b1", "Dune", 897L),
                shortestBook = BookRecord("b2", "Animal Farm", 112L),
                fastestRead = BookRecord("b3", "The Hunger Games", 2L),
                longestSitting = BookRecord("b4", "Piranesi", 7_740L),
                biggestDay = DayRecord(day("2026-03-11"), 7_740L),
            )
        }

        it("reads the busiest week's Monday") {
            summaryOf("""{"heatmap":[],"busiest_week_start":"2026-03-09"}""").busiestWeekStartDay shouldBe
                day("2026-03-09")
        }

        it("reads the busiest week's time") {
            summaryOf("""{"heatmap":[],"busiest_week_seconds":19800}""").busiestWeekSeconds shouldBe 19_800L
        }

        it("keeps the top authors in the server's order") {
            val summary = summaryOf(
                """{"heatmap":[],"top_authors":[{"name":"Le Guin","seconds":7200},{"name":"Atwood","seconds":60}]}""",
            )

            summary.topAuthors shouldBe listOf(RankedTime("Le Guin", 7_200L), RankedTime("Atwood", 60L))
        }

        it("keeps the top subjects in the server's order") {
            val summary = summaryOf(
                """{"heatmap":[],"top_tags":[{"name":"Fantasy","seconds":3600},{"name":"Horror","seconds":0}]}""",
            )

            summary.topSubjects shouldBe listOf(RankedTime("Fantasy", 3_600L), RankedTime("Horror", 0L))
        }

        context("when a record is absent") {

            it("reads it as none") {
                summaryOf("""{"heatmap":[],"superlatives":{}}""").records shouldBe NO_RECORDS
            }
        }

        context("when a record is null") {

            it("reads it as none") {
                val summary = summaryOf(
                    """{"heatmap":[],"superlatives":{"longest_book":null,"shortest_book":null,""" +
                        """"fastest_read":null,"longest_sit":null,"biggest_day":null}}""",
                )

                summary.records shouldBe NO_RECORDS
            }
        }

        context("when the biggest day cannot be read") {

            it("leaves it out") {
                summaryOf("""{"heatmap":[],"superlatives":{"biggest_day":{"day":"soon","seconds":600}}}""")
                    .records.biggestDay shouldBe null
            }
        }
    }

    describe("reading the books per month") {

        it("keeps each month with its books, in the server's order") {
            val summary = summaryOf(
                """{"heatmap":[],"books_per_month":[{"month":"2025-12","books":4},{"month":"2026-01","books":0}]}""",
            )

            summary.booksPerMonth shouldBe listOf(MonthBooks(2025, 12, 4), MonthBooks(2026, 1, 0))
        }

        it("leaves out a month it cannot read") {
            checkAll(Exhaustive.of("soon", "2026-13", "2026-00", "2026-3", "")) { month ->
                summaryOf("""{"heatmap":[],"books_per_month":[{"month":"$month","books":4}]}""")
                    .booksPerMonth shouldBe emptyList()
            }
        }

        it("reads a negative count as none") {
            summaryOf("""{"heatmap":[],"books_per_month":[{"month":"2026-03","books":-2}]}""").booksPerMonth shouldBe
                listOf(MonthBooks(2026, 3, 0))
        }
    }

    describe("reading the finished books") {

        it("keeps each book in the server's order") {
            val summary = summaryOf(
                """{"heatmap":[],"finished_books":[""" +
                    """{"book_uuid":"b1","title":"Morning Star","author":"Pierce Brown","finished_at":1773500000,""" +
                    """"cover_url":"/api/covers/b1","rating":5},""" +
                    """{"book_uuid":"b2","title":"Reaper","author":"Leigh Bardugo","finished_at":1773400000,""" +
                    """"cover_url":"/api/covers/b2","rating":1.5}]}""",
            )

            summary.finishedBooks shouldBe listOf(
                FinishedBook("b1", "Morning Star", "Pierce Brown", hasCover = true, rating = 5.0),
                FinishedBook("b2", "Reaper", "Leigh Bardugo", hasCover = true, rating = 1.5),
            )
        }

        context("when a book's optional fields are absent") {

            it("reads them as none") {
                summaryOf("""{"heatmap":[],"finished_books":[{"book_uuid":"b1","title":"Reaper","finished_at":1}]}""")
                    .finishedBooks shouldBe listOf(FinishedBook("b1", "Reaper", null, hasCover = false, rating = null))
            }
        }

        context("when a book's optional fields are null") {

            it("reads them as none") {
                summaryOf(
                    """{"heatmap":[],"finished_books":[{"book_uuid":"b1","title":"Reaper","finished_at":1,""" +
                        """"author":null,"cover_url":null,"rating":null}]}""",
                ).finishedBooks shouldBe listOf(FinishedBook("b1", "Reaper", null, hasCover = false, rating = null))
            }
        }

        context("when a book's author is blank") {

            it("reads it as none") {
                summaryOf(
                    """{"heatmap":[],"finished_books":[{"book_uuid":"b1","title":"Reaper","author":" ","finished_at":1}]}""",
                ).finishedBooks.single().author shouldBe null
            }
        }
    }

    describe("reading the local time") {

        it("puts each hour's time at its hour, midnight first") {
            val summary = summaryOf(
                """{"heatmap":[],"hour_of_day":[{"hour":0,"seconds":60},{"hour":7,"seconds":3600},""" +
                    """{"hour":23,"seconds":120}]}""",
            )

            summary.secondsByHour shouldBe List(HOURS_PER_DAY) { hour ->
                when (hour) {
                    0 -> 60L
                    7 -> 3_600L
                    23 -> 120L
                    else -> 0L
                }
            }
        }

        it("puts each weekday's time at its weekday, Monday first") {
            val summary = summaryOf(
                """{"heatmap":[],"day_of_week":[{"weekday":0,"label":"Mon","seconds":60},""" +
                    """{"weekday":1,"label":"Tue","seconds":13680},{"weekday":6,"label":"Sun","seconds":5}]}""",
            )

            summary.secondsByWeekday shouldBe listOf(60L, 13_680L, 0L, 0L, 0L, 0L, 5L)
        }

        it("reads the time recorded without a time zone") {
            summaryOf("""{"heatmap":[],"unzoned_seconds":3900}""").unzonedSeconds shouldBe 3_900L
        }

        it("leaves out an hour or weekday outside the day or week") {
            val summary = summaryOf(
                """{"heatmap":[],"hour_of_day":[{"hour":24,"seconds":60},{"hour":-1,"seconds":60},""" +
                    """{"seconds":60}],"day_of_week":[{"weekday":7,"seconds":60},{"seconds":60}]}""",
            )

            (summary.secondsByHour + summary.secondsByWeekday).sum() shouldBe 0L
        }

        context("when it is absent") {

            it("reads 24 hours with no time") {
                summaryOf(body("2026-03-15")).secondsByHour shouldBe List(HOURS_PER_DAY) { 0L }
            }

            it("reads 7 weekdays with no time") {
                summaryOf(body("2026-03-15")).secondsByWeekday shouldBe List(WEEKDAYS) { 0L }
            }

            it("reads no time without a time zone") {
                summaryOf(body("2026-03-15")).unzonedSeconds shouldBe 0L
            }
        }

        context("when it is null") {

            it("reads 24 hours with no time") {
                summaryOf(NULL_LOCAL_TIME).secondsByHour shouldBe List(HOURS_PER_DAY) { 0L }
            }

            it("reads 7 weekdays with no time") {
                summaryOf(NULL_LOCAL_TIME).secondsByWeekday shouldBe List(WEEKDAYS) { 0L }
            }

            it("reads no time without a time zone") {
                summaryOf(NULL_LOCAL_TIME).unzonedSeconds shouldBe 0L
            }
        }
    }

    describe("today") {

        it("is the day it is in the device's time zone") {
            sut(timeSource = TestTimeSource(LATE_ON_15_MARCH), zone = TimeZone.getTimeZone("Asia/Tokyo")).today() shouldBe
                day("2026-03-16")
        }
    }

    describe("a failed read") {

        it("reports each failure status as its own error") {
            checkAll(
                Exhaustive.of(
                    401 to StatsError.SessionExpired,
                    404 to StatsError.Http(404),
                    500 to StatsError.Http(500),
                ),
            ) { (code, error) ->
                withMockServer(reply(code)) { server ->
                    sut(server.url("/")).load(randomStatsRange()) shouldBe StatsResult.Failure(error)
                }
            }
        }

        it("reports a body that is not the stats as an unexpected response") {
            checkAll(Exhaustive.of("", "not json", "{}", """{"as_of_day":"2026-03-15","heatmap":7}""")) { body ->
                withMockServer(reply(200, body)) { server ->
                    sut(server.url("/")).load(randomStatsRange()) shouldBe
                        StatsResult.Failure(StatsError.UnexpectedResponse)
                }
            }
        }

        context("when the server cannot be reached") {

            it("reports Unreachable") {
                sut(unreachableUrl()).load(randomStatsRange()) shouldBe StatsResult.Failure(StatsError.Unreachable)
            }

            context("when an earlier load succeeded") {

                it("reports Unreachable rather than the stats it loaded before") {
                    val range = randomStatsRange()
                    val subject = withMockServer(reply(200, body("2026-03-15", "2026-03-15" to 600L))) { server ->
                        sut(server.url("/")).also { it.load(range).shouldBeTypeOf<StatsResult.Success>() }
                    }

                    // The server has shut down since.
                    subject.load(range) shouldBe StatsResult.Failure(StatsError.Unreachable)
                }
            }
        }

        context("when no server is saved") {

            it("reports NoServer") {
                sut(baseUrl = null).load(randomStatsRange()) shouldBe StatsResult.NoServer
            }
        }
    }
})
