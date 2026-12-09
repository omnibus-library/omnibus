package com.omnibus.omnibus.feature.bookdetail.highlights

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

class BookMapGeometryTest : DescribeSpec({

    describe("sizing the map's columns") {
        it("gives each column its share of the width left after the gaps") {
            columnWidths(listOf(50.0, 25.0, 25.0), total = 106f, gap = 3f, min = 2f) shouldBe listOf(50f, 25f, 25f)
        }

        context("when a column is narrower than the minimum") {
            val widths = columnWidths(listOf(0.1, 49.9, 50.0), total = 102f, gap = 1f, min = 2f)

            it("is drawn at the minimum") {
                widths[0] shouldBe 2f
            }

            it("takes the width it needs from the other columns, so the map keeps its width") {
                (widths.sum() + 2f) shouldBe (102f plusOrMinus 0.001f)
            }
        }

        context("when the weights are all zero") {
            it("splits the width evenly") {
                columnWidths(listOf(0.0, 0.0), total = 11f, gap = 1f, min = 2f) shouldBe listOf(5f, 5f)
            }
        }
    }

    describe("placing a column") {
        it("starts each column after the widths and gaps before it") {
            columnStarts(listOf(10f, 20f, 5f), gap = 2f) shouldBe listOf(0f, 12f, 34f)
        }
    }
})
