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
import com.omnibus.omnibus.testing.withScriptedServer
import com.omnibus.omnibus.data.stats.local.TestReadingActivityStore
import com.omnibus.omnibus.data.stats.local.randomActivityAccount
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

private fun body(asOfDay: String, vararg days: Pair<String, Long>): String =
    """{"as_of_day":"$asOfDay","heatmap":[${days.joinToString(",") { (day, seconds) ->
        """{"day":"$day","seconds":$seconds}"""
    }}]}"""

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

class DefaultStatsRepositoryTest : DescribeSpec({

    fun sut(
        baseUrl: HttpUrl? = null,
        timeSource: TestTimeSource = TestTimeSource(randomLong()),
        zone: TimeZone = TimeZone.getTimeZone("UTC"),
        store: TestReadingActivityStore = TestReadingActivityStore(),
    ) = DefaultStatsRepository(
        ioDispatcher = Dispatchers.Unconfined,
        omnibusHttpClient = testOmnibusHttpClient(baseUrl),
        timeSource = timeSource,
        deviceTimeZone = DeviceTimeZone { zone },
        store = store,
    )

    /** The activity the server's answer [body] reads as. */
    suspend fun activityOf(
        body: String,
        timeSource: TestTimeSource = TestTimeSource(randomLong()),
        zone: TimeZone = TimeZone.getTimeZone("UTC"),
    ): ReadingActivity = withMockServer(reply(200, body)) { server ->
        sut(server.url("/"), timeSource, zone).refresh().shouldBeTypeOf<ReadingActivityResult.Success>().activity
    }

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("the request") {

        it("asks for the stats of all time") {
            withMockServer(reply(200, body("2026-03-15"))) { server ->
                sut(server.url("/")).refresh()

                val request = server.takeRequest()
                request.method shouldBe "GET"
                request.url.encodedPath shouldBe "/api/stats"
                request.url.queryParameter("range") shouldBe "all_time"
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
                    sut(server.url("/"), TestTimeSource(now), TimeZone.getTimeZone(zone)).refresh()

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

    describe("saving what is loaded") {

        context("when the library has an account") {

            it("saves the activity as that account's") {
                val account = randomActivityAccount()
                val store = TestReadingActivityStore().apply { currentAccount = account }
                withMockServer(reply(200, body("2026-03-15", "2026-03-15" to 60L))) { server ->
                    val result = sut(server.url("/"), store = store).refresh()

                    val activity = result.shouldBeTypeOf<ReadingActivityResult.Success>().activity
                    store.saves shouldBe listOf(account to activity)
                }
            }

            context("when the account changes while the request is on its way") {

                it("saves the activity as the account that asked for it") {
                    val asked = randomActivityAccount()
                    val store = TestReadingActivityStore().apply { currentAccount = asked }
                    withScriptedServer {
                        script.answer(reply(200, body("2026-03-15"))) {
                            store.currentAccount = asked.copy(username = "${asked.username}x")
                        }

                        sut(url, store = store).refresh()

                        store.saves.map { it.first } shouldBe listOf(asked)
                    }
                }
            }

            context("when the load fails") {

                it("saves nothing, whatever the failure") {
                    checkAll(Exhaustive.of(reply(401), reply(500), reply(200, "{}"))) { response ->
                        val store = TestReadingActivityStore().apply { currentAccount = randomActivityAccount() }
                        withMockServer(response) { server ->
                            sut(server.url("/"), store = store).refresh()

                            store.saves shouldBe emptyList()
                        }
                    }
                }
            }
        }

        context("when the library has no known account") {

            it("saves nothing") {
                val store = TestReadingActivityStore()
                withMockServer(reply(200, body("2026-03-15"))) { server ->
                    sut(server.url("/"), store = store).refresh()

                    store.saves shouldBe emptyList()
                }
            }
        }
    }

    describe("the saved activity") {

        it("is what the store holds") {
            val activity = randomReadingActivity()
            val store = TestReadingActivityStore().apply { stored = activity }

            sut(store = store).savedActivity() shouldBe activity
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
                    sut(server.url("/")).refresh() shouldBe ReadingActivityResult.Failure(error)
                }
            }
        }

        it("reports a body that is not the stats as an unexpected response") {
            checkAll(Exhaustive.of("", "not json", "{}", """{"as_of_day":"2026-03-15","heatmap":7}""")) { body ->
                withMockServer(reply(200, body)) { server ->
                    sut(server.url("/")).refresh() shouldBe
                        ReadingActivityResult.Failure(StatsError.UnexpectedResponse)
                }
            }
        }

        context("when the server cannot be reached") {

            it("reports Unreachable") {
                sut(unreachableUrl()).refresh() shouldBe ReadingActivityResult.Failure(StatsError.Unreachable)
            }
        }

        context("when no server is saved") {

            it("reports NoServer") {
                sut(baseUrl = null).refresh() shouldBe ReadingActivityResult.NoServer
            }
        }
    }
})
