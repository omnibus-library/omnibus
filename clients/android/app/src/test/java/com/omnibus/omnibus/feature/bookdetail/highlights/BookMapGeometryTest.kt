package com.omnibus.omnibus.feature.bookdetail.highlights

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

/** Float sums of hundreds of widths drift by a few thousandths of a pixel. */
private const val FLOAT_SLACK = 0.01f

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

        context("when the minimums can't all fit in the map") {
            // 150 columns on a 945 px map, each held to a 5.25 px minimum, with 2.625 px gaps: 150 chapters of a long book.
            val manyNarrow = columnWidths(List(130) { 0.1 } + listOf(43.5, 43.5), total = 945f, gap = 2.625f, min = 5.25f)
            val equalColumns = columnWidths(List(200) { 0.5 }, total = 945f, gap = 2.625f, min = 5.25f)

            it("never gives a column a negative width") {
                manyNarrow.all { it >= 0f } shouldBe true
            }

            it("keeps the widths within the map's width, so the book's tail isn't clipped") {
                (manyNarrow.sum() <= 945f + FLOAT_SLACK) shouldBe true
            }

            it("keeps 200 equal columns within the map's width") {
                (equalColumns.sum() <= 945f + FLOAT_SLACK) shouldBe true
            }
        }
    }

    describe("placing a column") {
        it("starts each column after the widths and gaps before it") {
            columnStarts(listOf(10f, 20f, 5f), total = 39f) shouldBe listOf(0f, 12f, 34f)
        }

        context("when the gap had to shrink to fit the minimums") {
            it("starts the last column so it ends at the map's edge") {
                val widths = columnWidths(List(200) { 0.5 }, total = 945f, gap = 2.625f, min = 5.25f)

                val last = columnStarts(widths, total = 945f).last() + widths.last()

                (last in 944.99f..945.01f) shouldBe true
            }
        }
    }

    describe("laying out a column's dots") {
        val plate = 64f

        /** How far the dots reach across and down, from the first dot's edge to the last's. */
        fun DotLayout.reach(count: Int): Pair<Float, Float> {
            val across = minOf(perRow, count)
            val rows = (count + perRow - 1) / perRow
            return (across * dot + (across - 1) * gap) to (rows * dot + (rows - 1) * gap)
        }

        it("fits the most dots a column holds, in a column as narrow as 10") {
            val (across, down) = dotLayout(count = DOT_LIMIT, width = 10f, height = plate, maxDot = 5f, minDot = 1.5f).reach(DOT_LIMIT)

            (across <= 10f + FLOAT_SLACK) shouldBe true
            (down <= plate + FLOAT_SLACK) shouldBe true
        }

        it("fits the most dots a column holds, however narrow the column") {
            checkAll(Exhaustive.of(2f, 4f, 6f, 10f, 24f, 60f, 200f)) { width ->
                val (across, down) = dotLayout(DOT_LIMIT, width, plate, maxDot = 5f, minDot = 1.5f).reach(DOT_LIMIT)

                (across <= width + FLOAT_SLACK) shouldBe true
                (down <= plate + FLOAT_SLACK) shouldBe true
            }
        }

        it("keeps the full dot size in a wide column") {
            dotLayout(count = 3, width = 200f, height = plate, maxDot = 5f, minDot = 1.5f).dot shouldBe 5f
        }

        it("lays a few dots side by side in a wide column") {
            dotLayout(count = 3, width = 200f, height = plate, maxDot = 5f, minDot = 1.5f).perRow shouldBe 3
        }

        it("shrinks the dots in a narrow column") {
            val wide = dotLayout(DOT_LIMIT, 200f, plate, maxDot = 5f, minDot = 1.5f)
            val narrow = dotLayout(DOT_LIMIT, 10f, plate, maxDot = 5f, minDot = 1.5f)

            (narrow.dot < wide.dot) shouldBe true
        }
    }
})
