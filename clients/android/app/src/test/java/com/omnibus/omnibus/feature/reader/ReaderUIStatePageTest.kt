package com.omnibus.omnibus.feature.reader

import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.library.LibraryUIError
import com.omnibus.omnibus.feature.reader.ui.ReaderIndicators
import com.omnibus.omnibus.feature.reader.ui.ReaderLoadFailure
import com.omnibus.omnibus.feature.reader.ui.ReaderLoadStatus
import com.omnibus.omnibus.feature.reader.ui.randomCfi
import com.omnibus.omnibus.feature.reader.ui.randomRelocateData
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.boolean
import io.kotest.property.exhaustive.of

/** A book the reader can open, under a random title. */
private fun readyBook(): ReaderBookState.Ready = ReaderBookState.Ready(title = randomString())

/** Every book state but a ready one. */
private val unreadyBooks = Exhaustive.of(
    ReaderBookState.Loading,
    ReaderBookState.Unavailable(ReaderUnavailableReason.NotFound),
    ReaderBookState.Failed(LibraryUIError.NoServer),
)

/** Every load status but a ready one. */
private val unreadyLoads = Exhaustive.of(ReaderLoadStatus.Loading, ReaderLoadStatus.Failed(ReaderLoadFailure.NotFound))

/** A ready book whose first page has painted. */
private fun readyPage(): ReaderUIState = ReaderUIState(book = readyBook(), loadStatus = ReaderLoadStatus.Ready)

class ReaderUIStatePageTest : DescribeSpec({

    describe("whether the page is ready for the chrome") {

        context("when a ready book's first page has painted") {

            it("is ready") {
                readyPage().pageReady shouldBe true
            }
        }

        context("when the book is ready but its page has not painted") {

            it("is not ready, whether the page is loading or failed") {
                checkAll(unreadyLoads) { load ->
                    ReaderUIState(book = readyBook(), loadStatus = load).pageReady shouldBe false
                }
            }
        }

        context("when the book is not ready") {

            it("is not ready, whatever the page's status") {
                checkAll(unreadyBooks) { book ->
                    ReaderUIState(book = book, loadStatus = ReaderLoadStatus.Ready).pageReady shouldBe false
                }
            }
        }
    }

    describe("context mode") {

        context("when the chrome is up") {

            it("is on over a ready page") {
                readyPage().copy(chromeVisible = true).contextMode shouldBe true
            }

            it("is off over a page that has not painted") {
                checkAll(unreadyLoads) { load ->
                    readyPage().copy(chromeVisible = true, loadStatus = load).contextMode shouldBe false
                }
            }
        }

        context("when the chrome is down") {

            it("is off") {
                readyPage().copy(chromeVisible = false).contextMode shouldBe false
            }
        }
    }

    describe("the sync offer's banner") {

        context("when there is an offer") {

            val offer = SyncOffer(ReaderStart.AtCfi(randomCfi()))

            it("shows over a ready page") {
                readyPage().copy(syncOffer = offer).syncOfferShown shouldBe true
            }

            it("is hidden while the page has not painted") {
                checkAll(unreadyLoads) { load ->
                    readyPage().copy(syncOffer = offer, loadStatus = load).syncOfferShown shouldBe false
                }
            }
        }

        context("when there is no offer") {

            it("is hidden") {
                readyPage().copy(syncOffer = null).syncOfferShown shouldBe false
            }
        }
    }

    describe("the page labels") {

        context("when the page is ready") {

            it("label the focused page, whether or not the chrome is up") {
                val location = randomRelocateData()
                val book = readyBook()
                checkAll(Exhaustive.boolean()) { chromeVisible ->
                    val state = ReaderUIState(
                        book = book,
                        loadStatus = ReaderLoadStatus.Ready,
                        location = location,
                        chromeVisible = chromeVisible,
                    )

                    state.pageLabels shouldBe ReaderIndicators(location, book.title, chromeVisible = false)
                }
            }
        }

        context("when the page has not painted") {

            it("are not shown") {
                checkAll(unreadyLoads) { load ->
                    readyPage().copy(loadStatus = load).pageLabels.shouldBeNull()
                }
            }
        }

        context("when the book is not ready") {

            it("are not shown") {
                checkAll(unreadyBooks) { book ->
                    ReaderUIState(book = book, loadStatus = ReaderLoadStatus.Ready).pageLabels.shouldBeNull()
                }
            }
        }
    }

    describe("a notice's snackbar text") {

        context("when a highlight failed to save") {

            it("reads Couldn't save highlight") {
                ReaderNotice.HighlightSaveFailed.message shouldBe R.string.reader_highlight_save_failed
            }
        }

        context("when a highlight failed to delete") {

            it("reads Couldn't delete highlight") {
                ReaderNotice.HighlightDeleteFailed.message shouldBe R.string.reader_highlight_delete_failed
            }
        }

        context("when a highlight failed to change colour") {

            it("reads Couldn't change highlight colour") {
                ReaderNotice.HighlightRecolorFailed.message shouldBe R.string.reader_highlight_recolor_failed
            }
        }
    }
})
