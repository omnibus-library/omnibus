package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.clubs.ClubsError
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.clubs.TestClubsRepository
import com.omnibus.omnibus.data.clubs.randomClub
import com.omnibus.omnibus.data.library.LibraryError
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.TestStatsRepository
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.TestLibraryRepository
import com.omnibus.omnibus.data.library.randomResumePoint
import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.data.requests.RequestsError
import com.omnibus.omnibus.data.requests.RequestsResult
import com.omnibus.omnibus.data.requests.TestRequestsRepository
import com.omnibus.omnibus.data.requests.randomRequestListing
import com.omnibus.omnibus.data.requests.randomRequestSummary
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class DefaultHomeWidgetsRepositoryTest : DescribeSpec({

    fun sut(
        library: TestLibraryRepository = TestLibraryRepository(),
        requests: TestRequestsRepository = TestRequestsRepository(),
        clubs: TestClubsRepository = TestClubsRepository(),
        stats: TestStatsRepository = TestStatsRepository(),
    ) = DefaultHomeWidgetsRepository(library, requests, clubs, stats)

    val currentRead = HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo)

    describe("loading Current Read") {

        context("when the server answers with the books in progress") {
            // Scenario: home-widgets › Two books in progress
            it("is those resume points, in the server's order") {
                val points = listOf(randomResumePoint(), randomResumePoint())
                val library = TestLibraryRepository().apply { defaultRecentProgress = RecentProgressResult.Success(points) }

                sut(library).load(currentRead) shouldBe WidgetResult.Success(WidgetData.CurrentRead(points))
            }

            it("remembers them for the next time Home opens") {
                val points = listOf(randomResumePoint())
                val library = TestLibraryRepository().apply { defaultRecentProgress = RecentProgressResult.Success(points) }
                val repository = sut(library)

                repository.load(currentRead)

                repository.cached(currentRead) shouldBe WidgetData.CurrentRead(points)
            }
        }

        context("when nothing has loaded yet") {
            it("has nothing cached") {
                sut().cached(currentRead) shouldBe null
            }
        }

        context("when the server can't be reached") {
            it("fails, and caches nothing") {
                val library = TestLibraryRepository().apply {
                    defaultRecentProgress = RecentProgressResult.Failure(LibraryError.Unreachable)
                }
                val repository = sut(library)

                repository.load(currentRead) shouldBe WidgetResult.Failure
                repository.cached(currentRead) shouldBe null
            }
        }

        context("when no server is saved") {
            it("reports no server") {
                val library = TestLibraryRepository().apply { defaultRecentProgress = RecentProgressResult.NoServer }

                sut(library).load(currentRead) shouldBe WidgetResult.NoServer
            }
        }
    }

    describe("loading Requests") {

        fun requestsItem(size: WidgetSize, scope: String? = null) =
            HomeItem(WidgetKind.Requests, size, scope?.let { mapOf("scope" to it) } ?: emptyMap())

        context("when the widget is small") {
            it("counts the reader's own requests and lists none") {
                val summary = randomRequestSummary()
                val requests = TestRequestsRepository().apply { answer("summary", RequestsResult.Success(summary)) }

                sut(requests = requests).load(requestsItem(WidgetSize.TwoByOne)) shouldBe
                    WidgetResult.Success(WidgetData.Requests(summary, emptyList()))

                requests.calls.map { it.function to it.args } shouldBe listOf("summary" to listOf(RequestScope.Mine))
            }
        }

        context("when the widget's scope option is Everyone") {
            // Scenario: home-widgets › Switch to Everyone
            it("counts every reader's requests") {
                val requests = TestRequestsRepository().apply { answer("summary", RequestsResult.Success(randomRequestSummary())) }

                sut(requests = requests).load(requestsItem(WidgetSize.OneByOne, scope = "everyone"))

                requests.callsTo("summary").single().args shouldBe listOf(RequestScope.Everyone)
            }
        }

        context("when the widget is tall enough to list requests") {
            it("also reads the newest requests") {
                val summary = randomRequestSummary()
                val listings = listOf(randomRequestListing(), randomRequestListing())
                val requests = TestRequestsRepository().apply {
                    answer("summary", RequestsResult.Success(summary))
                    answer("list", RequestsResult.Success(listings))
                }

                sut(requests = requests).load(requestsItem(WidgetSize.TwoByTwo)) shouldBe
                    WidgetResult.Success(WidgetData.Requests(summary, listings))
            }

            it("fails when the list can't be read") {
                val requests = TestRequestsRepository().apply {
                    answer("summary", RequestsResult.Success(randomRequestSummary()))
                    answer("list", RequestsResult.Failure(RequestsError.Unreachable))
                }

                sut(requests = requests).load(requestsItem(WidgetSize.ThreeByTwo)) shouldBe WidgetResult.Failure
            }
        }

        context("when the summary can't be read") {
            it("fails") {
                val requests = TestRequestsRepository().apply { answer("summary", RequestsResult.Failure(RequestsError.Http(404, null))) }

                sut(requests = requests).load(requestsItem(WidgetSize.OneByOne)) shouldBe WidgetResult.Failure
            }

            it("reports no server when none is saved") {
                val requests = TestRequestsRepository().apply { answer("summary", RequestsResult.NoServer) }

                sut(requests = requests).load(requestsItem(WidgetSize.OneByOne)) shouldBe WidgetResult.NoServer
            }
        }
    }

    describe("loading Clubs") {
        val clubsItem = HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne)

        it("is the reader's clubs, in the server's order") {
            val clubs = listOf(randomClub(), randomClub())

            sut(clubs = TestClubsRepository(ClubsResult.Success(clubs))).load(clubsItem) shouldBe
                WidgetResult.Success(WidgetData.Clubs(clubs))
        }

        it("fails when clubs are off or the list can't be read") {
            listOf(ClubsResult.Disabled, ClubsResult.Failure(ClubsError.Unreachable)).forEach { answer ->
                sut(clubs = TestClubsRepository(answer)).load(clubsItem) shouldBe WidgetResult.Failure
            }
        }

        it("reports no server when none is saved") {
            sut(clubs = TestClubsRepository(ClubsResult.NoServer)).load(clubsItem) shouldBe WidgetResult.NoServer
        }
    }

    describe("loading Stats") {

        fun statsItem(figure: StatsFigure) = HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne, mapOf("figure" to figure.key))

        it("asks for the week for every figure but hours this month, and the month for that one") {
            StatsFigure.entries.forEach { figure ->
                val stats = TestStatsRepository().apply { answer(figure.range, StatsResult.Success(randomStatsSummary())) }

                sut(stats = stats).load(statsItem(figure))

                stats.loads shouldBe listOf(figure.range)
            }
        }

        it("is the summary the server answered") {
            val summary = randomStatsSummary()
            val stats = TestStatsRepository().apply { answer(StatsRange.Week, StatsResult.Success(summary)) }

            sut(stats = stats).load(statsItem(StatsFigure.Streak)) shouldBe WidgetResult.Success(WidgetData.Stats(summary))
        }

        it("fails when the stats can't be read, and reports no server when none is saved") {
            val failing = TestStatsRepository().apply { answer(StatsRange.Week, StatsResult.Failure(StatsError.Unreachable)) }
            val noServer = TestStatsRepository().apply { answer(StatsRange.Week, StatsResult.NoServer) }

            listOf(sut(stats = failing), sut(stats = noServer)).map { it.load(statsItem(StatsFigure.Streak)) } shouldBe
                listOf(WidgetResult.Failure, WidgetResult.NoServer)
        }
    }
})
