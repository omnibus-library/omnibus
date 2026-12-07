package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

class StatsGridColumnsTest : DescribeSpec({

    describe("the grid's columns") {

        it("are as many tiles as fit at 160dp, 12dp apart") {
            checkAll(Exhaustive.of(331.dp to 1, 332.dp to 2, 503.dp to 2, 504.dp to 3)) { (width, columns) ->
                statsGridColumns(width, TILE_MIN_WIDTH, GRID_GAP) shouldBe columns
            }
        }

        it("are as many cards as fit at 320dp, 12dp apart") {
            checkAll(Exhaustive.of(651.dp to 1, 652.dp to 2, 983.dp to 2, 984.dp to 3)) { (width, columns) ->
                statsGridColumns(width, CARD_MIN_WIDTH, GRID_GAP) shouldBe columns
            }
        }

        it("are never fewer than one, however narrow the window or wide the item") {
            checkAll(Exhaustive.of(0.dp to TILE_MIN_WIDTH, 159.dp to TILE_MIN_WIDTH, 0.dp to CARD_MIN_WIDTH, 319.dp to CARD_MIN_WIDTH)) {
                (width, minWidth) ->
                statsGridColumns(width, minWidth, GRID_GAP) shouldBe 1
            }
        }

        context("when the window has room for one card but two tiles") {

            it("holds one card to a row") {
                statsGridColumns(332.dp, CARD_MIN_WIDTH, GRID_GAP) shouldBe 1
            }

            it("holds two tiles to a row") {
                statsGridColumns(332.dp, TILE_MIN_WIDTH, GRID_GAP) shouldBe 2
            }
        }
    }
})
