package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.clubs.randomClub
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.data.library.randomResumePoint
import com.omnibus.omnibus.ui.theme.Oklch
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

private fun item(kind: WidgetKind) = HomeItem(kind, WidgetSize.ThreeByTwo)

class HomeWashTest : DescribeSpec({

    val points = listOf(randomResumePoint(), randomResumePoint())
    val currentRead = mapOf<WidgetKind, WidgetState<WidgetData>>(
        WidgetKind.CurrentRead to WidgetState.Loaded(WidgetData.CurrentRead(points)),
    )

    describe("the book that leads Home") {

        context("when Current Read is first and showing a book") {
            // Scenario: home-screen › Hero first
            it("is the book on the page it shows") {
                leadingWashBook(listOf(item(WidgetKind.CurrentRead)), currentRead, shownPage = 1) shouldBe points[1].book
            }
        }

        context("when the first widget isn't about one book") {
            // Scenario: home-screen › No book leads
            it("is none") {
                leadingWashBook(listOf(item(WidgetKind.Requests), item(WidgetKind.CurrentRead)), currentRead, shownPage = 0) shouldBe null
            }
        }

        context("when Current Read has not loaded or has nothing in progress") {
            it("is none") {
                val items = listOf(item(WidgetKind.CurrentRead))
                val empty = mapOf<WidgetKind, WidgetState<WidgetData>>(
                    WidgetKind.CurrentRead to WidgetState.Loaded(WidgetData.CurrentRead(emptyList())),
                )

                listOf(
                    leadingWashBook(items, mapOf(WidgetKind.CurrentRead to WidgetState.Loading), shownPage = 0),
                    leadingWashBook(items, mapOf(WidgetKind.CurrentRead to WidgetState.Failed), shownPage = 0),
                    leadingWashBook(items, empty, shownPage = 0),
                ) shouldBe listOf(null, null, null)
            }
        }

        context("when the widgets are reordered") {
            // Scenario: home-layout-editing › Move the hero down
            it("follows whichever widget is first") {
                val before = listOf(item(WidgetKind.CurrentRead), item(WidgetKind.Requests))
                val after = before.reversed()

                listOf(
                    leadingWashBook(before, currentRead, shownPage = 0),
                    leadingWashBook(after, currentRead, shownPage = 0),
                ) shouldBe listOf(points[0].book, null)
            }
        }

        context("when there are no widgets") {
            it("is none") {
                leadingWashBook(emptyList(), currentRead, shownPage = 0) shouldBe null
            }
        }
    }

    describe("the book that leads Home when Clubs is first") {
        val clubs = listOf(randomClub().copy(currentBook = randomBook()), randomClub().copy(currentBook = null))
        val loaded = mapOf<WidgetKind, WidgetState<WidgetData>>(WidgetKind.Clubs to WidgetState.Loaded(WidgetData.Clubs(clubs)))

        // Scenario: home-layout-editing › Move the hero down
        it("is the current book of the club shown") {
            leadingWashBook(listOf(item(WidgetKind.Clubs)), loaded, shownPage = 0) shouldBe clubs[0].currentBook
        }

        it("is none for a club between books") {
            leadingWashBook(listOf(item(WidgetKind.Clubs)), loaded, shownPage = 1) shouldBe null
        }
    }

    describe("the wash's colour") {
        val tone = Oklch(l = 0.5, c = 0.1, h = 250.0)

        // Scenario: home-screen › Hero first
        it("is the tone at lightness 0.24 on a dark ground, with its chroma scaled by 0.6") {
            homeWashColors(tone, lightGround = false) shouldBe Oklch(0.24, 0.06, 250.0).toColor()
        }

        // Scenario: home-screen › Light theme
        it("is the tone at lightness 0.93 on a light ground") {
            homeWashColors(tone, lightGround = true) shouldBe Oklch(0.93, 0.06, 250.0).toColor()
        }
    }
})
