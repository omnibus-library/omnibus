package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class ChapterRowsColorBarTest : DescribeSpec({

    describe("a chapter header's colour bar") {
        context("when the window is 720dp wide") {
            it("is hidden") {
                headerShowsColorBar(720.dp) shouldBe false
            }
        }

        context("when the window is 721dp wide") {
            it("shows") {
                headerShowsColorBar(721.dp) shouldBe true
            }
        }
    }
})
