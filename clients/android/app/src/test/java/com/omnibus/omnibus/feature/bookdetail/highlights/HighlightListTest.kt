package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.randomHighlight
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.enum

/** A highlight with neither passage nor note, so a test sets only what it searches. */
private fun aHighlight(id: Long, color: HighlightColor? = null): Highlight =
    randomHighlight().copy(
        id = id,
        text = null,
        note = null,
        location = null,
        spineIndex = null,
        createdAtMillis = 0,
        color = color ?: randomHighlight().color,
    )

private fun aPassage(id: Long, text: String) = aHighlight(id).copy(text = text)

private fun aNoted(id: Long, note: String) = aHighlight(id).copy(note = note)

private fun List<Highlight>.ids() = map { it.id }

private fun cfi(docSteps: String) = "epubcfi(/6/6!$docSteps,/1:0,/1:5)"

private val everything = HighlightFilter(color = null, scope = SearchScope.Both, query = "")

class HighlightListTest : DescribeSpec({

    describe("filtering highlights") {
        it("matches a query in a note, ignoring case") {
            val list = listOf(aNoted(1, "fire imagery again"), aNoted(2, "nothing here"))

            filterHighlights(list, everything.copy(query = "FIRE")).ids() shouldBe listOf(1L)
        }

        it("matches a query in a passage") {
            val list = listOf(aPassage(1, "The fire spreads"), aPassage(2, "Rain falls"))

            filterHighlights(list, everything.copy(query = "fire")).ids() shouldBe listOf(1L)
        }

        context("when the scope is notes") {
            it("leaves out a passage-only match") {
                val list = listOf(aPassage(1, "The fire spreads"), aNoted(2, "fire notes"))

                filterHighlights(list, everything.copy(scope = SearchScope.Notes, query = "fire")).ids() shouldBe listOf(2L)
            }
        }

        context("when the scope is passages") {
            it("leaves out a note-only match") {
                val list = listOf(aPassage(1, "The fire spreads"), aNoted(2, "fire notes"))

                filterHighlights(list, everything.copy(scope = SearchScope.Passages, query = "fire")).ids() shouldBe listOf(1L)
            }
        }

        context("when the query is blank") {
            it("keeps every highlight, whatever the scope") {
                val list = listOf(aHighlight(1), aNoted(2, "fire"))

                checkAll(Exhaustive.enum<SearchScope>()) { scope ->
                    filterHighlights(list, everything.copy(scope = scope, query = "   ")).ids() shouldBe listOf(1L, 2L)
                }
            }
        }

        context("when the query spans a break") {
            it("matches a phrase across a paragraph break in a note") {
                val list = listOf(aNoted(1, "fire\n\nplace"))

                filterHighlights(list, everything.copy(query = "fire place")).ids() shouldBe listOf(1L)
            }

            it("matches a phrase across a line break in a passage") {
                val list = listOf(aPassage(1, "The fire\n  spreads"))

                filterHighlights(list, everything.copy(query = " fire   spreads ")).ids() shouldBe listOf(1L)
            }

            it("never joins two paragraphs of a note into one word") {
                val list = listOf(aNoted(1, "fire\n\nplace"))

                filterHighlights(list, everything.copy(query = "fireplace")) shouldBe emptyList()
            }
        }

        context("when the note hides text from the reader") {
            it("never matches inside a spoiler, even across lines") {
                val list = listOf(aNoted(1, "a ||secret\nplan|| b"), aNoted(2, "a ||secret||"))

                filterHighlights(list, everything.copy(query = "secret")) shouldBe emptyList()
            }

            it("matches the text around a spoiler") {
                val list = listOf(aNoted(1, "a ||secret|| b"))

                filterHighlights(list, everything.copy(query = "a b")).ids() shouldBe listOf(1L)
            }

            it("never matches a Markdown link's address") {
                val list = listOf(aNoted(1, "see [the link](https://fire.example) now"), aNoted(2, "<https://fire.example>"))

                filterHighlights(list, everything.copy(query = "fire")) shouldBe emptyList()
            }

            it("matches a Markdown link's label") {
                val list = listOf(aNoted(1, "see [the fire](https://example.com) now"))

                filterHighlights(list, everything.copy(query = "the fire")).ids() shouldBe listOf(1L)
            }
        }

        it("keeps only the chosen colour") {
            val list = listOf(aHighlight(1, HighlightColor.Amber), aHighlight(2, HighlightColor.Rose))

            filterHighlights(list, everything.copy(color = HighlightColor.Rose)).ids() shouldBe listOf(2L)
        }

        it("keeps only highlights with a note") {
            val list = listOf(aHighlight(1), aNoted(2, "x"))

            filterHighlights(list, everything.copy(hasNote = true)).ids() shouldBe listOf(2L)
        }
    }

    describe("sorting highlights") {
        it("orders two highlights in one document by position, not creation time") {
            val later = aHighlight(1).copy(spineIndex = 2, location = cfi("/4/10"), createdAtMillis = 100)
            val earlier = aHighlight(2).copy(spineIndex = 2, location = cfi("/4/2"), createdAtMillis = 300)

            sortHighlights(listOf(later, earlier), HighlightSort.Book).ids() shouldBe listOf(2L, 1L)
        }

        it("sorts an unreadable position after the readable ones in its document") {
            val a = aHighlight(1).copy(spineIndex = 2, location = cfi("/4/10"), createdAtMillis = 1)
            val pdf = aHighlight(2).copy(spineIndex = 2, location = "pdf:2", createdAtMillis = 2)
            val c = aHighlight(3).copy(spineIndex = 2, location = cfi("/4/2"), createdAtMillis = 3)

            sortHighlights(listOf(a, pdf, c), HighlightSort.Book).ids() shouldBe listOf(3L, 1L, 2L)
        }

        it("puts highlights without a spine index last in book order") {
            val list = listOf(
                aHighlight(1).copy(createdAtMillis = 50),
                aHighlight(2).copy(createdAtMillis = 40),
                aHighlight(3).copy(spineIndex = 5, location = cfi("/4/2")),
                aHighlight(4).copy(spineIndex = 1, location = cfi("/4/2")),
            )

            sortHighlights(list, HighlightSort.Book).ids() shouldBe listOf(4L, 3L, 2L, 1L)
        }

        context("when highlights share a creation time") {
            val list = listOf(
                aHighlight(2).copy(createdAtMillis = 300),
                aHighlight(1).copy(createdAtMillis = 100),
                aHighlight(3).copy(createdAtMillis = 300),
            )

            it("orders newest first by creation time, ties by id") {
                sortHighlights(list, HighlightSort.Newest).ids() shouldBe listOf(3L, 2L, 1L)
            }

            it("orders oldest first by creation time, ties by id") {
                sortHighlights(list, HighlightSort.Oldest).ids() shouldBe listOf(1L, 2L, 3L)
            }
        }

        it("treats an unknown creation time as the oldest") {
            val list = listOf(aHighlight(1).copy(createdAtMillis = 5), aHighlight(2).copy(createdAtMillis = null))

            sortHighlights(list, HighlightSort.Oldest).ids() shouldBe listOf(2L, 1L)
        }

        it("orders by colour, then book order") {
            val list = listOf(
                aHighlight(1, HighlightColor.Violet).copy(spineIndex = 1),
                aHighlight(2, HighlightColor.Amber).copy(spineIndex = 4),
                aHighlight(3, HighlightColor.Amber).copy(spineIndex = 2),
                aHighlight(4, HighlightColor.Green).copy(spineIndex = 3),
            )

            sortHighlights(list, HighlightSort.Color).ids() shouldBe listOf(3L, 2L, 4L, 1L)
        }

        it("puts highlights with notes first") {
            val list = listOf(
                aHighlight(1).copy(spineIndex = 1),
                aHighlight(2).copy(spineIndex = 3, note = "x"),
                aHighlight(3).copy(spineIndex = 2, note = "y"),
                aHighlight(4).copy(spineIndex = 0),
            )

            sortHighlights(list, HighlightSort.Notes).ids() shouldBe listOf(3L, 2L, 4L, 1L)
        }

        it("leaves the list it was given as it was") {
            val list = listOf(aHighlight(1).copy(spineIndex = 3), aHighlight(2).copy(spineIndex = 1))

            sortHighlights(list, HighlightSort.Book).ids() shouldBe listOf(2L, 1L)
            list.ids() shouldBe listOf(1L, 2L)
        }
    }

    describe("finding where a query matches in a note") {
        it("marks a match after a spoiler at its offset in the raw note") {
            noteMatchRanges("a ||secret|| fire", "fire") shouldBe listOf(13..16)
        }

        it("marks a match in a link's label at the label's offset in the raw note") {
            noteMatchRanges("see [the fire](https://example.com) now", "fire") shouldBe listOf(9..12)
        }

        it("never marks the text inside a spoiler") {
            noteMatchRanges("fire ||fire||", "fire") shouldBe listOf(0..3)
        }

        it("never marks a link's address") {
            noteMatchRanges("[link](https://fire.example)", "fire") shouldBe emptyList()
        }

        it("splits a match that spans a spoiler into the runs on either side") {
            noteMatchRanges("fire ||x|| place", "fire place") shouldBe listOf(0..4, 10..15)
        }

        context("when the query is blank") {
            it("marks nothing") {
                noteMatchRanges("fire", "  ") shouldBe emptyList()
            }
        }
    }

    describe("finding where a query matches") {
        it("returns the case-insensitive ranges of the query in the original text") {
            matchRanges("Fire and fire", "FIRE") shouldBe listOf(0..3, 9..12)
        }

        it("spans a run of whitespace between the query's words") {
            matchRanges("a fire \n  place", "fire place") shouldBe listOf(2..14)
        }

        it("reads the query's characters literally") {
            matchRanges("a.b and axb", "a.b") shouldBe listOf(0..2)
        }

        context("when the query is blank") {
            it("gives no ranges") {
                matchRanges("Fire and fire", "   ") shouldBe emptyList()
            }
        }
    }
})
