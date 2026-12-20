package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.data.library.randomShelfPreview
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

private fun shelf(favorite: Boolean): ShelfPreview = randomShelfPreview().let { it.copy(shelf = it.shelf.copy(favorite = favorite)) }

class ShelvesWidgetTest : DescribeSpec({

    describe("the shelves a widget shows") {

        context("when the reader has one favorite and Shelves is 3×1") {
            // Scenario: home-widgets › One favorite
            it("is the favorite first, then the next two shelves") {
                val plain = List(4) { shelf(favorite = false) }
                val favorite = shelf(favorite = true)
                val listed = listOf(plain[0], plain[1], favorite, plain[2], plain[3])

                shelvesPick(listed, WidgetSize.ThreeByOne) shouldBe listOf(favorite, plain[0], plain[1])
            }
        }

        context("when the reader has several favorites") {
            it("lists them first, in the server's order, before any other shelf") {
                val plain = shelf(favorite = false)
                val first = shelf(favorite = true)
                val second = shelf(favorite = true)

                shelvesPick(listOf(plain, first, second), WidgetSize.ThreeByTwo) shouldBe listOf(first, second, plain)
            }
        }

        context("when there are no favorites") {
            it("is the shelves in the server's order") {
                val shelves = List(5) { shelf(favorite = false) }

                shelvesPick(shelves, WidgetSize.ThreeByTwo) shouldBe shelves.take(4)
            }
        }

        it("is one at 2×1, three at 3×1, two at 2×2 and four at 3×2, and none at 1×1") {
            val shelves = List(6) { shelf(favorite = false) }

            WidgetSize.entries.associateWith { shelvesPick(shelves, it).size } shouldBe mapOf(
                WidgetSize.OneByOne to 0,
                WidgetSize.TwoByOne to 1,
                WidgetSize.ThreeByOne to 3,
                WidgetSize.TwoByTwo to 2,
                WidgetSize.ThreeByTwo to 4,
            )
        }

        it("is every shelf when there are fewer than the widget has room for") {
            val shelves = List(2) { shelf(favorite = false) }

            shelvesPick(shelves, WidgetSize.ThreeByTwo) shouldBe shelves
        }
    }
})
