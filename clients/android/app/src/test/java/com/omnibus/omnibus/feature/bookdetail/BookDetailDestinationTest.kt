package com.omnibus.omnibus.feature.bookdetail

import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.data.library.FacetKind
import com.omnibus.omnibus.feature.bookdetail.reviews.all.HouseholdReviewsRoute
import com.omnibus.omnibus.feature.bookdetail.stub.BookDetailPlaceholderRoute
import com.omnibus.omnibus.feature.requests.BookRequestRoute
import com.omnibus.omnibus.feature.search.facet.FacetBooksRoute
import com.omnibus.omnibus.feature.series.SeriesDetailsRoute
import com.omnibus.omnibus.testing.randomDouble
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

private fun randomPlaceholderTitles() = PlaceholderTitles(checkIn = randomString(), settings = randomString())

/** Records where a dispatched destination went. */
private class Opened {
    val pushed = mutableListOf<NavKey>()
    val readers = mutableListOf<Pair<String, String?>>()
    val players = mutableListOf<Triple<String, Long?, Double?>>()
    val uris = mutableListOf<String>()
}

private fun BookDetailDestination.dispatched(
    titles: PlaceholderTitles = randomPlaceholderTitles(),
): Opened = Opened().also { opened ->
    dispatch(
        titles = titles,
        push = { opened.pushed += it },
        openReader = { uuid, cfi -> opened.readers += uuid to cfi },
        openPlayer = { uuid, fileId, seconds -> opened.players += Triple(uuid, fileId, seconds) },
        openUri = { opened.uris += it },
    )
}

class BookDetailDestinationTest : DescribeSpec({

    describe("the route a destination pushes") {

        context("when the destination is something to browse") {
            it("#93 TC-43: is a placeholder with its name, for an author") {
                val name = randomString()

                checkAll(
                    Exhaustive.of(
                        BookDetailDestination.Author(randomLong(), name),
                    ),
                ) { destination ->
                    destination.shellRoute(randomPlaceholderTitles()) shouldBe BookDetailPlaceholderRoute(name)
                }
            }
        }

        context("when the destination is a tag") {
            it("#352 TC-43: is the books tagged list for that tag") {
                val name = randomString()

                BookDetailDestination.Tag(name).shellRoute(randomPlaceholderTitles()) shouldBe
                    FacetBooksRoute(FacetKind.Tag, name)
            }
        }

        context("when the destination is a genre") {
            it("#353 TC-43: is the books in genre list for that genre") {
                val name = randomString()

                BookDetailDestination.Genre(name).shellRoute(randomPlaceholderTitles()) shouldBe
                    FacetBooksRoute(FacetKind.Genre, name)
            }
        }

        context("when the destination has no screen yet") {
            it("#93 TC-44: is a placeholder with its title, for check in or settings") {
                val titles = randomPlaceholderTitles()

                BookDetailDestination.CheckIn(randomString()).shellRoute(titles) shouldBe
                    BookDetailPlaceholderRoute(titles.checkIn)
                BookDetailDestination.Settings.shellRoute(titles) shouldBe BookDetailPlaceholderRoute(titles.settings)
            }
        }

        context("when the destination is a series") {
            it("#349 TC-1: is the series page route for that series") {
                val seriesId = randomLong()
                val name = randomString()

                BookDetailDestination.Series(seriesId, name).shellRoute(randomPlaceholderTitles()) shouldBe
                    SeriesDetailsRoute(seriesId, name)
            }
        }

        context("when the destination is a book's request page") {
            it("is the request route for that book") {
                val uuid = randomString()

                BookDetailDestination.Request(uuid).shellRoute(randomPlaceholderTitles()) shouldBe BookRequestRoute(uuid)
            }
        }

        context("when the destination is a book's household reviews") {
            it("is the household reviews route for that book") {
                val uuid = randomString()

                BookDetailDestination.HouseholdReviews(uuid).shellRoute(randomPlaceholderTitles()) shouldBe
                    HouseholdReviewsRoute(uuid)
            }
        }

        context("when the destination opens outside the shell") {
            it("#93 TC-45 / #165 TC-6 / #165 TC-8: is none, for reader, player or external url") {
                checkAll(
                    Exhaustive.of(
                        BookDetailDestination.Reader(randomString()),
                        BookDetailDestination.Player(randomString(), randomLong(), randomDouble()),
                        BookDetailDestination.ExternalUrl(randomString()),
                    ),
                ) { destination ->
                    destination.shellRoute(randomPlaceholderTitles()).shouldBeNull()
                }
            }
        }
    }

    describe("dispatching a destination") {

        context("when the destination is the player") {
            it("#117 TC-56 / #165 TC-7: opens it with its file and position, pushing nothing") {
                val uuid = randomString()
                val fileId = randomLong()
                val seconds = randomDouble()

                val opened = BookDetailDestination.Player(uuid, fileId, seconds).dispatched()

                opened.players shouldContainExactly listOf(Triple(uuid, fileId, seconds))
                opened.pushed.shouldBeEmpty()
            }
        }

        context("when the destination is the reader") {
            it("#117 TC-57: opens it at the start cfi") {
                val uuid = randomString()
                val cfi = randomString()

                BookDetailDestination.Reader(uuid, cfi).dispatched().readers shouldContainExactly listOf(uuid to cfi)
            }
        }

        context("when the destination is an external url") {
            it("#93 TC-134: opens the url") {
                val url = randomString()

                BookDetailDestination.ExternalUrl(url).dispatched().uris shouldContainExactly listOf(url)
            }

            context("when no app can open it") {
                it("#93 TC-134: swallows the failure") {
                    shouldNotThrowAny {
                        BookDetailDestination.ExternalUrl(randomString()).dispatch(
                                                titles = randomPlaceholderTitles(),
                            push = {},
                            openReader = { _, _ -> },
                            openPlayer = { _, _, _ -> },
                            openUri = { error("no app can open this") },
                        )
                    }
                }
            }
        }

        context("when the destination is a request page") {
            it("pushes it onto the stack that asked") {
                val uuid = randomString()

                BookDetailDestination.Request(uuid).dispatched().pushed shouldContainExactly listOf(BookRequestRoute(uuid))
            }
        }

        context("when the destination is a book's household reviews") {
            it("pushes them onto the stack that asked") {
                val uuid = randomString()

                BookDetailDestination.HouseholdReviews(uuid).dispatched().pushed shouldContainExactly
                    listOf(HouseholdReviewsRoute(uuid))
            }
        }

        context("when the destination has a shell route") {
            it("#93 TC-134: pushes it") {
                val titles = randomPlaceholderTitles()

                BookDetailDestination.Settings.dispatched(titles).pushed shouldContainExactly
                    listOf(BookDetailPlaceholderRoute(titles.settings))
            }
        }
    }
})
