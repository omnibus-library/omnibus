package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.clubs.ClubsError
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.clubs.TestClubsRepository
import com.omnibus.omnibus.data.clubs.randomClub
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.BooksPage
import com.omnibus.omnibus.data.library.BooksPageQuery
import com.omnibus.omnibus.data.library.LibraryError
import com.omnibus.omnibus.data.library.LibraryPageResult
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.library.ShelfPreviewsResult
import com.omnibus.omnibus.data.library.SortDirection
import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.data.library.randomShelfPreview
import kotlinx.coroutines.flow.flow
import com.omnibus.omnibus.data.series.SeriesError
import com.omnibus.omnibus.data.series.SeriesInProgressResult
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.data.series.TestSeriesRepository
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.TestStatsRepository
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.data.wishlist.TestWishlistRepository
import com.omnibus.omnibus.data.wishlist.WantedBook
import com.omnibus.omnibus.data.wishlist.WishlistError
import com.omnibus.omnibus.data.wishlist.WishlistListResult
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
import com.omnibus.omnibus.feature.home.widgets.weekBars
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe

class DefaultHomeWidgetsRepositoryTest : DescribeSpec({

    fun sut(
        library: LibraryRepository = TestLibraryRepository(),
        requests: TestRequestsRepository = TestRequestsRepository(),
        clubs: TestClubsRepository = TestClubsRepository(),
        stats: TestStatsRepository = TestStatsRepository(),
        wishlist: TestWishlistRepository = TestWishlistRepository(),
        series: TestSeriesRepository = TestSeriesRepository(),
    ) = DefaultHomeWidgetsRepository(library, requests, clubs, stats, wishlist, series)

    val currentRead = HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo)

    describe("loading Current Read") {

        context("when the server answers with the books in progress") {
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

        context("when the widget is 3×1 and the list can't be read") {
            it("still shows the counts, with no newest request") {
                val summary = randomRequestSummary()
                val requests = TestRequestsRepository().apply {
                    answer("summary", RequestsResult.Success(summary))
                    answer("list", RequestsResult.Failure(RequestsError.Unreachable))
                }

                sut(requests = requests).load(requestsItem(WidgetSize.ThreeByOne)) shouldBe
                    WidgetResult.Success(WidgetData.Requests(summary, emptyList()))
            }
        }

        context("when the widget is 3×1") {
            it("also reads the requests, for the newest beside the pie") {
                val summary = randomRequestSummary()
                val listings = listOf(randomRequestListing())
                val requests = TestRequestsRepository().apply {
                    answer("summary", RequestsResult.Success(summary))
                    answer("list", RequestsResult.Success(listings))
                }

                sut(requests = requests).load(requestsItem(WidgetSize.ThreeByOne)) shouldBe
                    WidgetResult.Success(WidgetData.Requests(summary, listings))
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

    describe("loading Library") {

        /** A library that answers an All query with [all] and an Audiobooks query with [audiobooks], and records each query. */
        class BooksByCategory(val all: LibraryPageResult, val audiobooks: LibraryPageResult) :
            LibraryRepository by TestLibraryRepository() {
            val queries = mutableListOf<BooksPageQuery>()

            override fun getBooksPageFlow(query: BooksPageQuery, cursor: String?) = flow {
                queries += query
                emit(if (query.formats.isEmpty()) all else audiobooks)
            }
        }

        fun pageOf(total: Long?, books: List<Book>) = LibraryPageResult.Success(BooksPage(books, null, total, null))

        fun libraryItem(size: WidgetSize, sort: String? = null) =
            HomeItem(WidgetKind.Library, size, sort?.let { mapOf("sort" to it) } ?: emptyMap())

        val books = List(20) { randomBook() }

        context("when the widget is 1×1") {
            it("asks only for the library's size, in the default sort") {
                val library = BooksByCategory(pageOf(1284, books), pageOf(312, emptyList()))

                sut(library = library).load(libraryItem(WidgetSize.OneByOne)) shouldBe
                    WidgetResult.Success(WidgetData.Library(total = 1284, audiobooks = null, books = emptyList()))

                library.queries shouldBe listOf(BooksPageQuery(sort = LibrarySort.NewestAdded, dir = SortDirection.Desc))
            }
        }

        context("when the widget is one row of covers") {
            it("asks only for the covers and the book count, since its caption names no audiobooks") {
                val sizes = mapOf(WidgetSize.TwoByOne to 4, WidgetSize.ThreeByOne to 6)
                sizes.forEach { (size, covers) ->
                    val library = BooksByCategory(pageOf(1284, books), pageOf(312, emptyList()))

                    sut(library = library).load(libraryItem(size)) shouldBe
                        WidgetResult.Success(WidgetData.Library(total = 1284, audiobooks = null, books = books.take(covers)))

                    library.queries.size shouldBe 1
                }
            }
        }

        context("when the widget is two rows") {
            it("adds the audiobook count and as many covers as its size shows") {
                val sizes = mapOf(WidgetSize.TwoByTwo to 8, WidgetSize.ThreeByTwo to 12)
                sizes.forEach { (size, covers) ->
                    val library = BooksByCategory(pageOf(1284, books), pageOf(312, emptyList()))

                    sut(library = library).load(libraryItem(size)) shouldBe
                        WidgetResult.Success(WidgetData.Library(total = 1284, audiobooks = 312, books = books.take(covers)))
                }
            }

            // Scenario: home-widgets › Sorted by Recently Interacted
            it("reads both counts and the covers in the item's sort") {
                val library = BooksByCategory(pageOf(1, books), pageOf(1, emptyList()))

                sut(library = library).load(libraryItem(WidgetSize.TwoByTwo, sort = "recently_interacted"))

                library.queries.map { it.sort to it.dir } shouldBe
                    listOf(LibrarySort.RecentlyInteracted to SortDirection.Desc, LibrarySort.RecentlyInteracted to SortDirection.Desc)
                library.queries.map { it.formats.isEmpty() }.sorted() shouldBe listOf(false, true)
            }
        }

        it("counts the books it was given when the server reports no total") {
            val library = BooksByCategory(pageOf(null, books.take(3)), pageOf(null, books.take(2)))

            sut(library = library).load(libraryItem(WidgetSize.TwoByTwo)) shouldBe
                WidgetResult.Success(WidgetData.Library(total = 3, audiobooks = 2, books = books.take(3)))
        }

        it("fails when either read fails, and reports no server when none is saved") {
            val failing = BooksByCategory(pageOf(1, books), LibraryPageResult.Failure(LibraryError.Unreachable))
            val noServer = BooksByCategory(LibraryPageResult.NoServer, LibraryPageResult.NoServer)

            listOf(sut(library = failing), sut(library = noServer)).map { it.load(libraryItem(WidgetSize.TwoByTwo)) } shouldBe
                listOf(WidgetResult.Failure, WidgetResult.NoServer)
        }
    }

    describe("loading Shelves") {
        val shelvesItem = HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne)

        it("is the shelves the server listed") {
            val previews = listOf(randomShelfPreview(), randomShelfPreview())
            val library = TestLibraryRepository().apply { defaultShelfPreviews = ShelfPreviewsResult.Success(previews) }

            sut(library = library).load(shelvesItem) shouldBe WidgetResult.Success(WidgetData.Shelves(previews))
        }

        it("fails when the shelves can't be read, and reports no server when none is saved") {
            val failing = TestLibraryRepository().apply { defaultShelfPreviews = ShelfPreviewsResult.Failure(LibraryError.Unreachable) }
            val noServer = TestLibraryRepository().apply { defaultShelfPreviews = ShelfPreviewsResult.NoServer }

            listOf(sut(library = failing), sut(library = noServer)).map { it.load(shelvesItem) } shouldBe
                listOf(WidgetResult.Failure, WidgetResult.NoServer)
        }
    }

    describe("loading Stats") {

        fun statsItem(figure: StatsFigure, size: WidgetSize = WidgetSize.TwoByOne) =
            HomeItem(WidgetKind.Stats, size, mapOf("figure" to figure.key))

        fun answering(week: StatsResult, allTime: StatsResult? = null, range: StatsRange = StatsRange.Week) = TestStatsRepository().apply {
            answer(range, week)
            allTime?.let { answer(StatsRange.Lifetime, it) }
        }

        it("asks for the figure's range, and from 2×1 for the all-time answer too") {
            StatsFigure.entries.forEach { figure ->
                val stats = answering(StatsResult.Success(randomStatsSummary()), StatsResult.Success(randomStatsSummary()), figure.range)

                sut(stats = stats).load(statsItem(figure))

                stats.loads shouldContainExactlyInAnyOrder listOf(figure.range, StatsRange.Lifetime)
            }
        }

        it("also asks for the month at 3×2, whose hours it shows beside the figure") {
            val week = randomStatsSummary()
            val allTime = randomStatsSummary()
            val month = randomStatsSummary()
            val stats = TestStatsRepository().apply {
                answer(StatsRange.Week, StatsResult.Success(week))
                answer(StatsRange.Lifetime, StatsResult.Success(allTime))
                answer(StatsRange.Month, StatsResult.Success(month))
            }

            sut(stats = stats).load(statsItem(StatsFigure.Streak, WidgetSize.ThreeByTwo)) shouldBe
                WidgetResult.Success(WidgetData.Stats(week, allTime.activity, month))
        }

        it("shows the stats without the month at 3×2 when only the month can't be read") {
            val week = randomStatsSummary()
            val allTime = randomStatsSummary()
            val stats = TestStatsRepository().apply {
                answer(StatsRange.Week, StatsResult.Success(week))
                answer(StatsRange.Lifetime, StatsResult.Success(allTime))
                answer(StatsRange.Month, StatsResult.Failure(StatsError.Unreachable))
            }

            sut(stats = stats).load(statsItem(StatsFigure.Streak, WidgetSize.ThreeByTwo)) shouldBe
                WidgetResult.Success(WidgetData.Stats(week, allTime.activity, month = null))
        }

        it("uses the figure's own answer as the month at 3×2 when the figure already asks for the month") {
            val month = randomStatsSummary()
            val stats = answering(StatsResult.Success(month), StatsResult.Success(randomStatsSummary()), StatsRange.Month)

            val result = sut(stats = stats).load(statsItem(StatsFigure.HoursThisMonth, WidgetSize.ThreeByTwo))

            stats.loads shouldContainExactlyInAnyOrder listOf(StatsRange.Month, StatsRange.Lifetime)
            ((result as WidgetResult.Success).data as WidgetData.Stats).month shouldBe month
        }

        it("asks for the figure's range alone at 1×1, which draws no bars") {
            val stats = answering(StatsResult.Success(randomStatsSummary()))

            sut(stats = stats).load(statsItem(StatsFigure.Streak, WidgetSize.OneByOne))

            stats.loads shouldBe listOf(StatsRange.Week)
        }

        it("says at 1×1 that its activity is the figure's range, not the reader's whole history") {
            val week = randomStatsSummary()

            val result = sut(stats = answering(StatsResult.Success(week))).load(statsItem(StatsFigure.Streak, WidgetSize.OneByOne))

            result shouldBe WidgetResult.Success(WidgetData.Stats(week, week.activity, activityIsLifetime = false))
        }

        it("is the figure's summary, with the activity of the all-time answer") {
            val week = randomStatsSummary()
            val allTime = randomStatsSummary()
            val stats = answering(StatsResult.Success(week), StatsResult.Success(allTime))

            sut(stats = stats).load(statsItem(StatsFigure.Streak)) shouldBe WidgetResult.Success(WidgetData.Stats(week, allTime.activity))
        }

        context("when the week's answer holds only the days since Monday") {
            it("draws the last seven days from the all-time answer, so last Friday's reading shows on a Wednesday") {
                val wednesday = 20_000L
                val friday = wednesday - 5
                val week = randomStatsSummary().copy(
                    asOfDay = wednesday,
                    activity = ReadingActivity(wednesday, 600L, mapOf(wednesday to 60L)),
                )
                val allTime = randomStatsSummary().copy(
                    asOfDay = wednesday,
                    activity = ReadingActivity(wednesday, 600L, mapOf(wednesday to 60L, friday to 600L)),
                )

                val result = sut(stats = answering(StatsResult.Success(week), StatsResult.Success(allTime))).load(statsItem(StatsFigure.Streak))

                val data = (result as WidgetResult.Success).data as WidgetData.Stats
                weekBars(data.activity, data.summary.asOfDay) shouldBe listOf(0L, 10L, 0L, 0L, 0L, 0L, 1L)
            }
        }

        context("when the all-time answer can't be read") {
            it("draws the bars from the figure's own days instead of failing") {
                val week = randomStatsSummary()

                val result = sut(stats = answering(StatsResult.Success(week), StatsResult.Failure(StatsError.Unreachable))).load(statsItem(StatsFigure.Streak))

                result shouldBe WidgetResult.Success(WidgetData.Stats(week, week.activity, activityIsLifetime = false))
            }
        }

        context("when the figure's answer fails") {
            it("fails") {
                val failing = StatsResult.Failure(StatsError.Unreachable)

                sut(stats = answering(failing, StatsResult.Success(randomStatsSummary()))).load(statsItem(StatsFigure.Streak)) shouldBe WidgetResult.Failure
            }
        }

        context("when either answer says no server is saved") {
            it("reports no server") {
                val ok = StatsResult.Success(randomStatsSummary())

                listOf(
                    sut(stats = answering(StatsResult.NoServer, ok)),
                    sut(stats = answering(ok, StatsResult.NoServer)),
                ).map { it.load(statsItem(StatsFigure.Streak)) } shouldBe listOf(WidgetResult.NoServer, WidgetResult.NoServer)
            }
        }
    }

    describe("loading Wishlist") {
        val wishlistItem = HomeItem(WidgetKind.Wishlist, WidgetSize.TwoByOne)

        it("is the books the reader wants") {
            val wanted = listOf(WantedBook(randomBook(), arrived = true), WantedBook(randomBook(), arrived = false))
            val wishlist = TestWishlistRepository().apply { wantedResult = WishlistListResult.Success(wanted) }

            sut(wishlist = wishlist).load(wishlistItem) shouldBe WidgetResult.Success(WidgetData.Wishlist(wanted))
        }

        it("fails when the list can't be read, and reports no server when none is saved") {
            val failing = TestWishlistRepository().apply { wantedResult = WishlistListResult.Failed(WishlistError.Unreachable) }
            val noServer = TestWishlistRepository().apply { wantedResult = WishlistListResult.NoServer }

            listOf(sut(wishlist = failing), sut(wishlist = noServer)).map { it.load(wishlistItem) } shouldBe
                listOf(WidgetResult.Failure, WidgetResult.NoServer)
        }
    }

    describe("loading Series") {
        val seriesItem = HomeItem(WidgetKind.Series, WidgetSize.ThreeByOne)

        it("is the series in progress") {
            val inProgress = listOf(SeriesProgress(1, "S", listOf(randomBook()), emptySet(), emptySet(), "x"))
            val series = TestSeriesRepository().apply { inProgressResult = SeriesInProgressResult.Success(inProgress) }

            sut(series = series).load(seriesItem) shouldBe WidgetResult.Success(WidgetData.Series(inProgress))
        }

        it("fails when the read fails, and reports no server when none is saved") {
            val failing = TestSeriesRepository().apply { inProgressResult = SeriesInProgressResult.Failure(SeriesError.Unreachable) }
            val noServer = TestSeriesRepository().apply { inProgressResult = SeriesInProgressResult.NoServer }

            listOf(sut(series = failing), sut(series = noServer)).map { it.load(seriesItem) } shouldBe
                listOf(WidgetResult.Failure, WidgetResult.NoServer)
        }
    }
})
