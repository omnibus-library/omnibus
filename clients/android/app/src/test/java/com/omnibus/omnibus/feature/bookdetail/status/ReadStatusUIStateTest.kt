package com.omnibus.omnibus.feature.bookdetail.status

import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.readstatus.ReadStatus
import com.omnibus.omnibus.testing.randomLong
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.enum
import io.kotest.property.exhaustive.of

class ReadStatusUIStateTest : DescribeSpec({

    describe("the pill's label") {

        context("when the status is known") {

            it("TC-82: names the status") {
                checkAll(
                    Exhaustive.of(
                        ReadStatus.Unread to R.string.book_detail_status_unread,
                        ReadStatus.Reading to R.string.book_detail_status_reading,
                        ReadStatus.Finished to R.string.book_detail_status_finished,
                    ),
                ) { (status, label) ->
                    ReadStatusUIState(status = status).pillLabel shouldBe label
                }
            }
        }

        context("when the status is unknown") {

            it("TC-82: reads Reading status") {
                ReadStatusUIState(status = null).pillLabel shouldBe R.string.book_detail_status_unknown
            }
        }
    }

    describe("the pill's spoken name") {

        context("when the status is known") {

            it("TC-82: is Read status followed by the label, whatever the status") {
                checkAll(Exhaustive.enum<ReadStatus>()) { status ->
                    ReadStatusUIState(status = status).pillDescription shouldBe R.string.book_detail_status_cd
                }
            }
        }

        context("when the status is unknown") {

            it("TC-82: is plain Read status") {
                ReadStatusUIState(status = null).pillDescription shouldBe R.string.book_detail_status_cd_unknown
            }
        }
    }

    describe("a menu row's finished date") {

        context("when the book is finished on a known date") {

            it("TC-92: is the date on the Finished row") {
                val finishedAt = randomLong()
                val state = ReadStatusUIState(status = ReadStatus.Finished, finishedAtMillis = finishedAt)

                state.finishedAtFor(ReadStatus.Finished) shouldBe finishedAt
            }

            it("TC-92: is not on the other rows") {
                val state = ReadStatusUIState(status = ReadStatus.Finished, finishedAtMillis = randomLong())

                checkAll(Exhaustive.of(ReadStatus.Unread, ReadStatus.Reading)) { row ->
                    state.finishedAtFor(row).shouldBeNull()
                }
            }
        }

        context("when the book is not finished") {

            it("TC-92: is not on any row, whether the status is another or unknown") {
                checkAll(Exhaustive.of(ReadStatus.Unread, ReadStatus.Reading, null), Exhaustive.enum<ReadStatus>()) { status, row ->
                    ReadStatusUIState(status = status, finishedAtMillis = randomLong()).finishedAtFor(row).shouldBeNull()
                }
            }
        }

        context("when the book is finished with no date") {

            it("TC-92: is not on the Finished row") {
                ReadStatusUIState(status = ReadStatus.Finished, finishedAtMillis = null)
                    .finishedAtFor(ReadStatus.Finished).shouldBeNull()
            }
        }
    }

    describe("a failed save's snackbar text") {

        context("when the write never reached the server") {

            it("TC-98: says there is no connection") {
                ReadStatusSaveFailure.Offline.message shouldBe R.string.book_detail_status_save_failed_offline
            }
        }

        context("when the write failed another way") {

            it("TC-98: says the read status wasn't saved") {
                ReadStatusSaveFailure.Other.message shouldBe R.string.book_detail_status_save_failed
            }
        }
    }
})
