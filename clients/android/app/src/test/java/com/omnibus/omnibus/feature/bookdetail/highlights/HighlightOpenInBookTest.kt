package com.omnibus.omnibus.feature.bookdetail.highlights

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class HighlightOpenInBookTest : DescribeSpec({

    fun sut(location: String?) = randomHighlightRow().copy(location = location)

    describe("the position Open in book jumps to") {
        context("when the highlight has an EPUB CFI") {
            it("is that CFI") {
                val cfi = "epubcfi(/6/4!/4/2,/1:0,/1:5)"

                sut(cfi).openInBookLocation() shouldBe cfi
            }
        }

        context("when the highlight has a PDF anchor") {
            it("is absent") {
                sut("pdf:3").openInBookLocation().shouldBeNull()
            }
        }

        context("when the highlight has no location") {
            it("is absent") {
                sut(null).openInBookLocation().shouldBeNull()
            }
        }
    }
})
