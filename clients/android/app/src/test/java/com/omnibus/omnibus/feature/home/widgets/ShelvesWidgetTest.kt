package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.data.library.randomShelfPreview
import com.omnibus.omnibus.ui.theme.Oklch
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

private fun shelf(favorite: Boolean): ShelfPreview = randomShelfPreview().let { it.copy(shelf = it.shelf.copy(favorite = favorite)) }

class ShelvesWidgetTest : DescribeSpec({

    describe("the colour of a shelf's spine") {

        it("is a different colour for each shelf whose first book is different") {
            val firstBooks = listOf("0b1c2d3e-4f50-4a61-8b72-93a4b5c6d7e8", "6f7a8b9c-0d1e-4f2a-9b3c-4d5e6f708192", "a1b2c3d4-e5f6-4789-a0b1-c2d3e4f50617", "f0e1d2c3-b4a5-4968-8776-65544332211f")

            firstBooks.map { spineColor(randomShelfPreview().copy(coverUuids = listOf(it))) }.distinct() shouldHaveSize 4
        }

        context("when the shelf has no covers") {
            it("is the shelf's own tone") {
                val empty = randomShelfPreview().let { it.copy(shelf = it.shelf.copy(accent = "oklch(0.7 0.1 200)"), coverUuids = emptyList()) }

                spineColor(empty) shouldBe Oklch(0.7, 0.09, 200.0).toColor()
            }
        }
    }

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
