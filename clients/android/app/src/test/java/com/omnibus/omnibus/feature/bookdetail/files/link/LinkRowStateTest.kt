package com.omnibus.omnibus.feature.bookdetail.files.link

import com.omnibus.omnibus.data.audiobook.formatlink.randomFormatLink
import com.omnibus.omnibus.data.library.randomBook
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class LinkRowStateTest : DescribeSpec({

    describe("the row") {
        it("offers to link without a link, or while it isn't known") {
            linkRowState(null) shouldBe LinkRowState.Offer
        }

        it("says the formats are linked, or that the link needs checking once the files change") {
            linkRowState(randomFormatLink(stale = false)) shouldBe LinkRowState.Linked
            linkRowState(randomFormatLink(stale = true)) shouldBe LinkRowState.Check
        }
    }

    describe("the books that get one") {
        fun offers(vararg formats: String) =
            offersLink(randomBook().copy(formats = formats.toList(), bookFiles = emptyList()))

        it("hold an EPUB and an audiobook") {
            offers("epub", "m4b") shouldBe true
        }

        it("are not those with only one, or with a PDF for an ebook") {
            offers("epub") shouldBe false
            offers("m4b") shouldBe false
            offers("pdf", "m4b") shouldBe false
        }
    }
})
