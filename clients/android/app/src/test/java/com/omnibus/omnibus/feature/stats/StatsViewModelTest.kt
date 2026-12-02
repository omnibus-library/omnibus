package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.ReadingActivityResult
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.TestStatsRepository
import com.omnibus.omnibus.data.stats.randomReadingActivity
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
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

private fun succeeds(activity: ReadingActivity = randomReadingActivity()): ReadingActivityResult =
    ReadingActivityResult.Success(activity)

private fun fails(error: StatsError): ReadingActivityResult = ReadingActivityResult.Failure(error)

/** Every way a load can fail, with the full-screen state it means when there is no chart. */
private val FAILURES = listOf(
    fails(StatsError.Unreachable) to StatsScreenState.Unreachable,
    fails(StatsError.SessionExpired) to StatsScreenState.SessionExpired,
    ReadingActivityResult.NoServer to StatsScreenState.SessionExpired,
    fails(StatsError.UnexpectedResponse) to StatsScreenState.WentWrong,
    fails(StatsError.Http(500)) to StatsScreenState.WentWrong,
)

/** A view model over [repository] that has loaded [activity]. */
private fun loadedViewModel(
    repository: TestStatsRepository,
    activity: ReadingActivity = randomReadingActivity(),
): StatsViewModel {
    repository.results += succeeds(activity)
    return StatsViewModel(repository).apply { load() }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest : DescribeSpec({

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    afterSpec { Dispatchers.resetMain() }

    fun sut(repository: TestStatsRepository = TestStatsRepository()) = StatsViewModel(repository)

    describe("creating the page") {

        it("loads nothing until the screen asks") {
            val repository = TestStatsRepository()

            sut(repository)

            repository.refreshCalls shouldBe 0
        }
    }

    describe("the first load") {

        context("when the server has not answered") {

            it("is Loading") {
                val viewModel = sut()

                viewModel.load()

                viewModel.uiState.value.screen shouldBe StatsScreenState.Loading
            }

            it("shows no pull to refresh indicator") {
                val viewModel = sut()

                viewModel.load()

                viewModel.uiState.value.isRefreshing shouldBe false
            }
        }

        context("when it succeeds") {

            it("shows the activity") {
                val repository = TestStatsRepository()
                val activity = randomReadingActivity()

                val viewModel = loadedViewModel(repository, activity)

                viewModel.uiState.value.activity shouldBe activity
                viewModel.uiState.value.screen shouldBe StatsScreenState.Loaded
            }
        }

        context("when it fails") {

            it("shows the state for its cause, whatever the cause") {
                checkAll(Exhaustive.of(*FAILURES.toTypedArray())) { (result, screen) ->
                    val repository = TestStatsRepository()
                    repository.results += result
                    val viewModel = sut(repository)

                    viewModel.load()

                    viewModel.uiState.value.screen shouldBe screen
                }
            }
        }
    }

    describe("retrying after a failure") {

        context("when the server has not answered") {

            it("goes back to Loading") {
                val repository = TestStatsRepository()
                repository.results += fails(StatsError.Unreachable)
                val viewModel = sut(repository).apply { load() }

                viewModel.retry()

                viewModel.uiState.value.screen shouldBe StatsScreenState.Loading
            }
        }

        context("when it succeeds") {

            it("shows the activity") {
                val repository = TestStatsRepository()
                val activity = randomReadingActivity()
                repository.results += fails(StatsError.Unreachable)
                repository.results += succeeds(activity)
                val viewModel = sut(repository).apply { load() }

                viewModel.retry()

                viewModel.uiState.value.activity shouldBe activity
            }
        }
    }

    describe("pulling to refresh on an error") {

        context("when the server has not answered") {

            it("keeps the error under the refresh indicator") {
                val repository = TestStatsRepository()
                repository.results += fails(StatsError.Unreachable)
                val viewModel = sut(repository).apply { load() }

                viewModel.refresh()

                viewModel.uiState.value shouldBe
                    StatsUIState(loadFailure = StatsLoadFailure.Unreachable, isRefreshing = true)
            }
        }

        context("when it succeeds") {

            it("replaces the error with the activity") {
                val repository = TestStatsRepository()
                val activity = randomReadingActivity()
                repository.results += fails(StatsError.Unreachable)
                repository.results += succeeds(activity)
                val viewModel = sut(repository).apply { load() }

                viewModel.refresh()

                viewModel.uiState.value shouldBe StatsUIState(activity = activity)
            }
        }

        context("when it fails another way") {

            it("shows the new error") {
                val repository = TestStatsRepository()
                repository.results += fails(StatsError.Unreachable)
                repository.results += fails(StatsError.Http(500))
                val viewModel = sut(repository).apply { load() }

                viewModel.refresh()

                viewModel.uiState.value shouldBe StatsUIState(loadFailure = StatsLoadFailure.WentWrong)
            }
        }
    }

    describe("reloading with a chart on screen") {

        context("when the server has not answered") {

            it("keeps the chart when the page comes back on screen") {
                val repository = TestStatsRepository()
                val activity = randomReadingActivity()
                val viewModel = loadedViewModel(repository, activity)

                viewModel.load()

                viewModel.uiState.value shouldBe StatsUIState(activity = activity)
            }

            it("keeps the chart under the refresh indicator for a pull to refresh") {
                val repository = TestStatsRepository()
                val activity = randomReadingActivity()
                val viewModel = loadedViewModel(repository, activity)

                viewModel.refresh()

                viewModel.uiState.value shouldBe StatsUIState(activity = activity, isRefreshing = true)
            }
        }

        context("when it succeeds") {

            it("replaces the chart") {
                val repository = TestStatsRepository()
                val first = randomReadingActivity()
                val second = first.copy(lastDay = first.lastDay + 1)
                val viewModel = loadedViewModel(repository, first)
                repository.results += succeeds(second)

                viewModel.refresh()

                viewModel.uiState.value shouldBe StatsUIState(activity = second)
            }
        }

        context("when it fails") {

            it("leaves the chart as it was with no error, whatever the cause") {
                checkAll(Exhaustive.of(*FAILURES.toTypedArray())) { (result, _) ->
                    val repository = TestStatsRepository()
                    val activity = randomReadingActivity()
                    val viewModel = loadedViewModel(repository, activity)
                    repository.results += result

                    viewModel.refresh()

                    viewModel.uiState.value shouldBe StatsUIState(activity = activity)
                }
            }
        }
    }

    describe("a load overtaken by a newer one") {

        context("when it answers last") {

            it("leaves the newer result") {
                val repository = TestStatsRepository()
                val older = CompletableDeferred<Unit>()
                val stale = randomReadingActivity()
                val fresh = stale.copy(lastDay = stale.lastDay + 1)
                repository.results += succeeds(stale)
                repository.gates += older
                val viewModel = sut(repository).apply { load() }
                repository.results += succeeds(fresh)
                viewModel.load()

                older.complete(Unit)

                viewModel.uiState.value.activity shouldBe fresh
            }
        }

        context("when it was a pull to refresh") {

            it("takes its refresh indicator away") {
                val repository = TestStatsRepository()
                val viewModel = loadedViewModel(repository)
                viewModel.refresh()

                viewModel.load()

                viewModel.uiState.value.isRefreshing shouldBe false
            }
        }
    }

    describe("opening with saved activity") {

        context("when the server has not answered") {

            it("shows the saved chart") {
                val saved = randomReadingActivity()
                val repository = TestStatsRepository().apply { this.saved = saved }
                val viewModel = sut(repository)

                viewModel.load()

                viewModel.uiState.value shouldBe StatsUIState(activity = saved)
            }
        }

        context("when the load succeeds") {

            it("replaces the saved chart") {
                val saved = randomReadingActivity()
                val fresh = saved.copy(lastDay = saved.lastDay + 1)
                val repository = TestStatsRepository().apply { this.saved = saved }
                repository.results += succeeds(fresh)
                val viewModel = sut(repository)

                viewModel.load()

                viewModel.uiState.value shouldBe StatsUIState(activity = fresh)
            }
        }

        context("when the load fails") {

            it("keeps the saved chart with no error, whatever the cause") {
                checkAll(Exhaustive.of(*FAILURES.toTypedArray())) { (result, _) ->
                    val saved = randomReadingActivity()
                    val repository = TestStatsRepository().apply { this.saved = saved }
                    repository.results += result
                    val viewModel = sut(repository)

                    viewModel.load()

                    viewModel.uiState.value shouldBe StatsUIState(activity = saved)
                }
            }
        }
    }

    describe("a chart already on screen") {

        context("when the saved activity differs from it") {

            it("is not swapped for the saved one on a reload") {
                val repository = TestStatsRepository()
                val shown = randomReadingActivity()
                val viewModel = loadedViewModel(repository, shown)
                repository.saved = shown.copy(lastDay = shown.lastDay - 1)

                viewModel.load()

                viewModel.uiState.value.activity shouldBe shown
            }
        }
    }

    describe("a failed first load") {

        it("has no activity") {
            val repository = TestStatsRepository()
            repository.results += fails(StatsError.Unreachable)

            sut(repository).apply { load() }.uiState.value.activity.shouldBeNull()
        }
    }
})
