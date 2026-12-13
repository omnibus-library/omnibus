package com.omnibus.omnibus.feature.bookdetail.highlights

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

/** English wording, as the screen's resources give it, so the tests read as the summary does. */
private val english = SummaryWording(
    matches = { "$it match${if (it == 1) "" else "es"}" },
    chapters = { "$it chapter${if (it == 1) "" else "s"}" },
    joined = { matches, chapters -> "$matches in $chapters" },
)

class SearchSummaryTest : DescribeSpec({

    describe("summarising a search") {
        context("when the matches sit in chapters") {
            it("names one match in one chapter") {
                matchSummary(matches = 1, chapters = 1, wording = english) shouldBe "1 match in 1 chapter"
            }

            it("names the matches and the chapters") {
                matchSummary(matches = 14, chapters = 7, wording = english) shouldBe "14 matches in 7 chapters"
            }
        }

        context("when no chapter count is known") {
            it("names only the matches") {
                matchSummary(matches = 3, chapters = null, wording = english) shouldBe "3 matches"
            }
        }

        context("when no chapter holds a match") {
            it("names only the matches") {
                matchSummary(matches = 2, chapters = 0, wording = english) shouldBe "2 matches"
            }
        }

        context("when there is one match and no chapter count") {
            it("names it in the singular") {
                matchSummary(matches = 1, chapters = null, wording = english) shouldBe "1 match"
            }
        }
    }
})
