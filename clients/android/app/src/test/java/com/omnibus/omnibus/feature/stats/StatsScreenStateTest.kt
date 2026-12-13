package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.testing.randomLong
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.enum

/** A reader with some reading on record, who doesn't get the new-reader state. */
private fun readerSummary(): StatsSummary = randomStatsSummary().copy(readingSeconds = randomLong(1L..1_000_000L))

/** A reader who has never read, listened or finished a book. */
private fun newReaderSummary(): StatsSummary =
    randomStatsSummary().copy(readingSeconds = 0L, listeningSeconds = 0L, booksFinished = 0)

class StatsScreenStateTest : DescribeSpec({

    describe("the page's sections and footer") {

        context("when the overall stats have not loaded") {

            it("are shown") {
                StatsUIState().screen.showsSections shouldBe true
            }
        }

        context("when the overall stats have loaded") {

            it("are shown") {
                StatsUIState(overall = readerSummary()).screen.showsSections shouldBe true
            }
        }

        context("when the reader is new") {

            // Scenario: stats-page › Brand-new account
            it("are not shown") {
                StatsUIState(overall = newReaderSummary()).screen.showsSections shouldBe false
            }
        }

        context("when the overall stats failed with nothing on screen") {

            it("are not shown, whatever the cause") {
                checkAll(Exhaustive.enum<StatsLoadFailure>()) { failure ->
                    StatsUIState(overallFailure = failure).screen.showsSections shouldBe false
                }
            }
        }
    }

    describe("the page error") {

        context("when the overall stats failed with nothing on screen") {

            it("is for the failure's cause, whatever the cause") {
                checkAll(Exhaustive.enum<StatsLoadFailure>()) { failure ->
                    StatsUIState(overallFailure = failure).screen.failure shouldBe failure
                }
            }
        }

        context("when the reader is new") {

            it("is not shown") {
                StatsUIState(overall = newReaderSummary()).screen.failure.shouldBeNull()
            }
        }

        context("when the overall stats have loaded") {

            it("is not shown") {
                StatsUIState(overall = readerSummary()).screen.failure.shouldBeNull()
            }
        }
    }

    describe("the error text") {

        context("when the server can't be reached") {

            // Scenario: stats-page › Offline on first open
            it("is headed Can't reach your server") {
                StatsLoadFailure.Unreachable.title shouldBe R.string.stats_unreachable_title
            }

            // Scenario: stats-page › Offline on first open
            it("says to check the connection") {
                StatsLoadFailure.Unreachable.message shouldBe R.string.stats_unreachable_body
            }
        }

        context("when the server rejects the session") {

            // Scenario: stats-page › Session expired
            it("is headed Stats aren't loading") {
                StatsLoadFailure.SessionExpired.title shouldBe R.string.stats_went_wrong_title
            }

            // Scenario: stats-page › Session expired
            it("says the session expired") {
                StatsLoadFailure.SessionExpired.message shouldBe R.string.library_error_session_expired
            }
        }

        context("when the load fails another way") {

            // Scenario: stats-page › Server error
            it("is headed Stats aren't loading") {
                StatsLoadFailure.WentWrong.title shouldBe R.string.stats_went_wrong_title
            }

            // Scenario: stats-page › Server error
            it("says the server couldn't load the stats") {
                StatsLoadFailure.WentWrong.message shouldBe R.string.stats_went_wrong_body
            }
        }
    }
})
