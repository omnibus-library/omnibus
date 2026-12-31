package com.omnibus.omnibus.feature.stats.ui

import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll

/** Pixels at density 1, so these match the dp the spec talks about. */
private const val TILE = 160
private const val CARD = 320
private const val GAP = 12

/** The recap's items in their order: four totals, the reading clock, the time split and eight standouts. */
private val RECAP = List(4) { TILE } + listOf(CARD, CARD) + List(8) { TILE }

/** The rows greedy filling gives: the fewest the items fit in. */
private fun greedyRows(minWidths: List<Int>, width: Int): Int {
    var rows = 0
    var used = -1
    minWidths.forEach { min ->
        if (used < 0 || used + GAP + min > width) {
            rows++
            used = min
        } else {
            used += GAP + min
        }
    }
    return rows
}

private fun rowWidth(minWidths: List<Int>): Int = minWidths.sum() + GAP * (minWidths.size - 1)

class StatsGridRowsTest : DescribeSpec({

    describe("the grid's rows") {

        // Scenario: stats-page › Recap at 600dp
        it("splits the recap at 600dp into rows of 3, 2, 2, 3, 2 and 2") {
            statsGridRows(RECAP, 560, GAP) shouldBe listOf(3, 2, 2, 3, 2, 2)
        }

        it("splits the recap at 1200dp into rows of 5, 4 and 5") {
            statsGridRows(RECAP, 1160, GAP) shouldBe listOf(5, 4, 5)
        }

        it("keeps a phone's rows: tiles two to a row, cards one") {
            statsGridRows(RECAP, 371, GAP) shouldBe listOf(2, 2, 1, 1, 2, 2, 2, 2)
        }

        it("puts the lone card on the last row when two cards fit in a row") {
            statsGridRows(List(3) { CARD }, 760, GAP) shouldBe listOf(2, 1)
        }

        it("puts three cards in one row when three fit") {
            statsGridRows(List(3) { CARD }, 1160, GAP) shouldBe listOf(3)
        }

        it("gives a card wider than the grid a row of its own") {
            statsGridRows(listOf(CARD, CARD), 300, GAP) shouldBe listOf(1, 1)
        }

        it("has no rows with no items") {
            statsGridRows(emptyList(), 560, GAP).shouldBeEmpty()
        }

        it("places every item once, in the fewest rows, with each shared row fitting") {
            checkAll(seeded(), Arb.list(Arb.element(TILE, CARD), 0..14), Arb.int(100..1600)) { minWidths, width ->
                val rows = statsGridRows(minWidths, width, GAP)

                rows.sum() shouldBe minWidths.size
                rows.size shouldBe greedyRows(minWidths, width)
                var start = 0
                rows.forEach { size ->
                    val row = minWidths.subList(start, start + size)
                    if (size > 1) rowWidth(row) shouldBeLessThanOrEqual width
                    start += size
                }
            }
        }

        it("puts the fuller row first when two splits are as even") {
            checkAll(seeded(), Arb.int(2..14), Arb.int(100..1600)) { count, width ->
                val rows = statsGridRows(List(count) { TILE }, width, GAP)

                rows.zipWithNext().forEach { (a, b) -> b shouldBeLessThanOrEqual a }
            }
        }
    }
})
