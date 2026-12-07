package com.omnibus.omnibus.feature.stats

import androidx.lifecycle.SavedStateHandle
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.TestStatsRepository
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.testing.randomLong
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

private fun succeeds(summary: StatsSummary = randomStatsSummary()): StatsResult = StatsResult.Success(summary)

private fun fails(error: StatsError): StatsResult = StatsResult.Failure(error)

/** A reader with some reading on record, who doesn't get the new-reader state. */
private fun readerSummary(): StatsSummary = randomStatsSummary().copy(readingSeconds = randomLong(1L..1_000_000L))

/** Every way a load can fail, with the failure it means when there is nothing on screen. */
private val FAILURES = listOf(
    fails(StatsError.Unreachable) to StatsLoadFailure.Unreachable,
    fails(StatsError.SessionExpired) to StatsLoadFailure.SessionExpired,
    StatsResult.NoServer to StatsLoadFailure.SessionExpired,
    fails(StatsError.UnexpectedResponse) to StatsLoadFailure.WentWrong,
    fails(StatsError.Http(500)) to StatsLoadFailure.WentWrong,
)

/** The page state each failure shows when the overall stats fail with nothing on screen. */
private val PAGE_STATES = mapOf(
    StatsLoadFailure.Unreachable to StatsScreenState.Unreachable,
    StatsLoadFailure.SessionExpired to StatsScreenState.SessionExpired,
    StatsLoadFailure.WentWrong to StatsScreenState.WentWrong,
)

/** The ranges with a load of their own. */
private val OWN_LOAD_RANGES = listOf(StatsRange.Week, StatsRange.Month, StatsRange.Year)

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest : DescribeSpec({

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    afterSpec { Dispatchers.resetMain() }

    fun sut(
        repository: TestStatsRepository = TestStatsRepository(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ) = StatsViewModel(repository, savedStateHandle)

    /** A view model that has loaded [overall] and the Month [month]. */
    fun loaded(
        repository: TestStatsRepository,
        overall: StatsSummary = readerSummary(),
        month: StatsSummary = randomStatsSummary(),
    ): StatsViewModel {
        repository.answer(StatsRange.Lifetime, succeeds(overall))
        repository.answer(StatsRange.Month, succeeds(month))
        return sut(repository).apply { load() }
    }

    describe("creating the page") {

        it("loads nothing until the screen asks") {
            val repository = TestStatsRepository()

            sut(repository)

            repository.loads.shouldBeEmpty()
        }

        it("opens the recap on Month") {
            sut().uiState.value.range shouldBe StatsRange.Month
        }

        context("when a range was chosen before the page was recreated") {

            it("opens the recap on that range, whichever it is") {
                checkAll(Exhaustive.of(*StatsRange.entries.toTypedArray())) { range ->
                    val handle = SavedStateHandle()
                    sut(savedStateHandle = handle).selectRange(range)

                    sut(savedStateHandle = handle).uiState.value.range shouldBe range
                }
            }
        }
    }

    describe("the first load") {

        it("loads the overall stats and the chosen range") {
            val repository = TestStatsRepository()

            sut(repository).load()

            repository.loads shouldContainExactlyInAnyOrder listOf(StatsRange.Lifetime, StatsRange.Month)
        }

        context("when the server has not answered") {

            it("is Loading") {
                val viewModel = sut()

                viewModel.load()

                viewModel.uiState.value.screen shouldBe StatsScreenState.Loading
            }

            it("draws the recap's placeholders") {
                val viewModel = sut()

                viewModel.load()

                viewModel.uiState.value.recap shouldBe RecapState.Loading
            }

            it("shows no pull to refresh indicator") {
                val viewModel = sut()

                viewModel.load()

                viewModel.uiState.value.isRefreshing shouldBe false
            }
        }

        context("when it succeeds") {

            it("shows the overall stats") {
                val repository = TestStatsRepository()
                val overall = readerSummary()

                val viewModel = loaded(repository, overall = overall)

                viewModel.uiState.value.overall shouldBe overall
            }

            it("is Loaded") {
                loaded(TestStatsRepository()).uiState.value.screen shouldBe StatsScreenState.Loaded
            }

            it("shows the chosen range in the recap") {
                val repository = TestStatsRepository()
                val month = randomStatsSummary()

                val viewModel = loaded(repository, month = month)

                viewModel.uiState.value.recap shouldBe RecapState.Loaded(month)
            }
        }

        context("when the overall stats fail") {

            it("shows the page error for its cause, whatever the cause") {
                checkAll(Exhaustive.of(*FAILURES.toTypedArray())) { (result, failure) ->
                    val repository = TestStatsRepository()
                    repository.answer(StatsRange.Lifetime, result)
                    repository.answer(StatsRange.Month, succeeds())
                    val viewModel = sut(repository)

                    viewModel.load()

                    viewModel.uiState.value.screen shouldBe PAGE_STATES.getValue(failure)
                }
            }
        }

        context("when the reader has never read, listened or finished a book") {

            it("is the new-reader state") {
                val repository = TestStatsRepository()
                val overall = randomStatsSummary().copy(readingSeconds = 0L, listeningSeconds = 0L, booksFinished = 0)

                val viewModel = loaded(repository, overall = overall)

                viewModel.uiState.value.screen shouldBe StatsScreenState.NewReader
            }
        }

        context("when the reader has any reading, listening or finished book on record, however old") {

            it("is Loaded") {
                checkAll(
                    Exhaustive.of(
                        randomStatsSummary().copy(readingSeconds = 1L, listeningSeconds = 0L, booksFinished = 0),
                        randomStatsSummary().copy(readingSeconds = 0L, listeningSeconds = 1L, booksFinished = 0),
                        randomStatsSummary().copy(readingSeconds = 0L, listeningSeconds = 0L, booksFinished = 1),
                    ),
                ) { overall ->
                    val repository = TestStatsRepository()

                    val viewModel = loaded(repository, overall = overall)

                    viewModel.uiState.value.screen shouldBe StatsScreenState.Loaded
                }
            }
        }
    }

    describe("picking a range") {

        it("keeps the range for when the page is recreated") {
            val handle = SavedStateHandle()
            sut(savedStateHandle = handle).selectRange(StatsRange.Year)

            sut(savedStateHandle = handle).uiState.value.range shouldBe StatsRange.Year
        }

        context("when the range has not loaded") {

            it("draws the recap's placeholders until it answers") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)

                viewModel.selectRange(StatsRange.Year)

                viewModel.uiState.value.recap shouldBe RecapState.Loading
            }

            it("leaves the overall stats as they were") {
                val repository = TestStatsRepository()
                val overall = readerSummary()
                val viewModel = loaded(repository, overall = overall)

                viewModel.selectRange(StatsRange.Year)

                viewModel.uiState.value.overall shouldBe overall
            }
        }

        context("when the range answers") {

            it("shows it in the recap") {
                val repository = TestStatsRepository()
                val year = randomStatsSummary()
                val viewModel = loaded(repository)
                repository.answer(StatsRange.Year, succeeds(year))

                viewModel.selectRange(StatsRange.Year)

                viewModel.uiState.value.recap shouldBe RecapState.Loaded(year)
            }
        }

        context("when the range was loaded before") {

            it("shows it at once while it reloads") {
                val repository = TestStatsRepository()
                val month = randomStatsSummary()
                val viewModel = loaded(repository, month = month)
                repository.answer(StatsRange.Year, succeeds())
                viewModel.selectRange(StatsRange.Year)

                viewModel.selectRange(StatsRange.Month)

                viewModel.uiState.value.recap shouldBe RecapState.Loaded(month)
            }
        }

        context("when the range is Lifetime") {

            it("shows the overall stats") {
                val repository = TestStatsRepository()
                val overall = readerSummary()
                val viewModel = loaded(repository, overall = overall)

                viewModel.selectRange(StatsRange.Lifetime)

                viewModel.uiState.value.recap shouldBe RecapState.Loaded(overall)
            }

            it("makes no request of its own") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)

                viewModel.selectRange(StatsRange.Lifetime)
                viewModel.load()

                repository.loads.count { it == StatsRange.Lifetime } shouldBe 2
            }
        }
    }

    describe("a range that fails to load") {

        context("when it has nothing on screen") {

            it("shows the error for its cause in the recap, whatever the cause") {
                checkAll(Exhaustive.of(*FAILURES.toTypedArray())) { (result, failure) ->
                    val repository = TestStatsRepository()
                    val viewModel = loaded(repository)
                    repository.answer(StatsRange.Year, result)

                    viewModel.selectRange(StatsRange.Year)

                    viewModel.uiState.value.recap shouldBe RecapState.Failed(failure)
                }
            }

            it("leaves the overall stats on screen") {
                val repository = TestStatsRepository()
                val overall = readerSummary()
                val viewModel = loaded(repository, overall = overall)
                repository.answer(StatsRange.Year, fails(StatsError.Unreachable))

                viewModel.selectRange(StatsRange.Year)

                viewModel.uiState.value.screen shouldBe StatsScreenState.Loaded
                viewModel.uiState.value.overall shouldBe overall
            }

            it("still lets another range show") {
                val repository = TestStatsRepository()
                val month = randomStatsSummary()
                val viewModel = loaded(repository, month = month)
                repository.answer(StatsRange.Year, fails(StatsError.Unreachable))
                viewModel.selectRange(StatsRange.Year)

                viewModel.selectRange(StatsRange.Month)

                viewModel.uiState.value.recap shouldBe RecapState.Loaded(month)
            }
        }

        context("when the reader tries again") {

            it("draws the placeholders until it answers") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)
                repository.answer(StatsRange.Year, fails(StatsError.Unreachable))
                viewModel.selectRange(StatsRange.Year)

                viewModel.retryRange()

                viewModel.uiState.value.recap shouldBe RecapState.Loading
            }

            it("shows the range once it answers") {
                val repository = TestStatsRepository()
                val year = randomStatsSummary()
                val viewModel = loaded(repository)
                repository.answer(StatsRange.Year, fails(StatsError.Unreachable))
                repository.answer(StatsRange.Year, succeeds(year))
                viewModel.selectRange(StatsRange.Year)

                viewModel.retryRange()

                viewModel.uiState.value.recap shouldBe RecapState.Loaded(year)
            }
        }
    }

    describe("retrying after the page error") {

        context("when the server has not answered") {

            it("goes back to Loading") {
                val repository = TestStatsRepository()
                repository.answer(StatsRange.Lifetime, fails(StatsError.Unreachable))
                val viewModel = sut(repository).apply { load() }

                viewModel.retry()

                viewModel.uiState.value.screen shouldBe StatsScreenState.Loading
            }
        }

        context("when it succeeds") {

            it("shows the stats") {
                val repository = TestStatsRepository()
                val overall = readerSummary()
                repository.answer(StatsRange.Lifetime, fails(StatsError.Unreachable))
                repository.answer(StatsRange.Lifetime, succeeds(overall))
                val viewModel = sut(repository).apply { load() }

                viewModel.retry()

                viewModel.uiState.value.overall shouldBe overall
            }
        }
    }

    describe("pulling to refresh on the page error") {

        context("when the server has not answered") {

            it("keeps the error under the refresh indicator") {
                val repository = TestStatsRepository()
                repository.answer(StatsRange.Lifetime, fails(StatsError.Unreachable))
                val viewModel = sut(repository).apply { load() }

                viewModel.refresh()

                viewModel.uiState.value.screen shouldBe StatsScreenState.Unreachable
            }
        }

        context("when it fails another way") {

            it("shows the new error") {
                val repository = TestStatsRepository()
                repository.answer(StatsRange.Lifetime, fails(StatsError.Unreachable))
                repository.answer(StatsRange.Lifetime, fails(StatsError.Http(500)))
                val viewModel = sut(repository).apply { load() }

                viewModel.refresh()

                viewModel.uiState.value.screen shouldBe StatsScreenState.WentWrong
            }
        }
    }

    describe("reloading with stats on screen") {

        context("when the server has not answered") {

            it("keeps every section as it was when the page comes back on screen") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)
                val shown = viewModel.uiState.value

                viewModel.load()

                viewModel.uiState.value shouldBe shown
            }

            it("shows the refresh indicator for a pull to refresh") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)

                viewModel.refresh()

                viewModel.uiState.value.isRefreshing shouldBe true
            }

            it("reloads the overall stats and the chosen range") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)
                repository.loads.clear()

                viewModel.refresh()

                repository.loads shouldContainExactlyInAnyOrder listOf(StatsRange.Lifetime, StatsRange.Month)
            }
        }

        context("when both answer") {

            it("replaces what was shown") {
                val repository = TestStatsRepository()
                val overall = readerSummary()
                val month = randomStatsSummary()
                val viewModel = loaded(repository)
                repository.answer(StatsRange.Lifetime, succeeds(overall))
                repository.answer(StatsRange.Month, succeeds(month))

                viewModel.refresh()

                viewModel.uiState.value.overall to viewModel.uiState.value.recap shouldBe
                    (overall to RecapState.Loaded(month))
            }

            it("takes the refresh indicator away") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)
                repository.answer(StatsRange.Lifetime, succeeds(readerSummary()))
                repository.answer(StatsRange.Month, succeeds())

                viewModel.refresh()

                viewModel.uiState.value.isRefreshing shouldBe false
            }
        }

        context("when only one has answered") {

            it("keeps the refresh indicator") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)
                repository.answer(StatsRange.Lifetime, succeeds(readerSummary()))

                viewModel.refresh()

                viewModel.uiState.value.isRefreshing shouldBe true
            }
        }

        context("when they fail") {

            it("leaves every section as it was with no error, whatever the cause") {
                checkAll(Exhaustive.of(*FAILURES.toTypedArray())) { (result, _) ->
                    val repository = TestStatsRepository()
                    val viewModel = loaded(repository)
                    val shown = viewModel.uiState.value
                    repository.answer(StatsRange.Lifetime, result)
                    repository.answer(StatsRange.Month, result)

                    viewModel.refresh()

                    viewModel.uiState.value shouldBe shown
                }
            }
        }
    }

    describe("a load overtaken by a newer one") {

        context("when the older overall load answers last") {

            it("leaves the newer result") {
                val repository = TestStatsRepository()
                val older = CompletableDeferred<Unit>()
                val stale = readerSummary()
                val fresh = readerSummary()
                repository.answer(StatsRange.Lifetime, succeeds(stale))
                repository.gate(StatsRange.Lifetime, older)
                val viewModel = sut(repository).apply { load() }
                repository.answer(StatsRange.Lifetime, succeeds(fresh))
                viewModel.load()

                older.complete(Unit)

                viewModel.uiState.value.overall shouldBe fresh
            }
        }

        context("when the older range load answers last") {

            it("leaves the newer result") {
                checkAll(Exhaustive.of(*OWN_LOAD_RANGES.toTypedArray())) { range ->
                    val repository = TestStatsRepository()
                    val older = CompletableDeferred<Unit>()
                    val fresh = randomStatsSummary()
                    val viewModel = loaded(repository).apply { selectRange(range) }
                    repository.answer(range, succeeds(randomStatsSummary()))
                    repository.gate(range, older)
                    viewModel.load()
                    repository.answer(range, succeeds(fresh))
                    viewModel.load()

                    older.complete(Unit)

                    viewModel.uiState.value.recap shouldBe RecapState.Loaded(fresh)
                }
            }
        }

        context("when it was a pull to refresh") {

            it("takes its refresh indicator away") {
                val repository = TestStatsRepository()
                val viewModel = loaded(repository)
                viewModel.refresh()

                viewModel.load()

                viewModel.uiState.value.isRefreshing shouldBe false
            }
        }
    }

    describe("the range label") {

        context("when the range has not loaded") {

            it("counts to the device's today") {
                val repository = TestStatsRepository().apply { deviceToday = 20_424L } // 2 December 2025
                val viewModel = sut(repository)

                viewModel.load()

                viewModel.uiState.value.rangeLabel shouldBe "December 2025 · month to date"
            }
        }

        context("when the range has loaded") {

            it("counts to the server's today") {
                val repository = TestStatsRepository().apply { deviceToday = 20_424L }
                val month = randomStatsSummary().copy(asOfDay = 20_455L) // 2 January 2026

                val viewModel = loaded(repository, month = month)

                viewModel.uiState.value.rangeLabel shouldBe "January 2026 · month to date"
            }
        }
    }

    describe("loading the page with another range picked") {

        it("loads that range rather than Month") {
            val repository = TestStatsRepository()
            val viewModel = sut(repository)
            viewModel.selectRange(StatsRange.Year)

            viewModel.load()

            repository.loads shouldNotContain StatsRange.Month
        }
    }
})
