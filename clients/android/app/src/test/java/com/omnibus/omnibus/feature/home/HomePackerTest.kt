package com.omnibus.omnibus.feature.home

import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.HOME_COLUMNS
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.data.home.randomHomeItem
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

private fun item(kind: WidgetKind, size: WidgetSize) = HomeItem(kind, size)

private fun at(kind: WidgetKind, size: WidgetSize, row: Int, column: Int) = Placement(item(kind, size), column, row)

private val OneByOne = WidgetSize.OneByOne
private val TwoByOne = WidgetSize.TwoByOne
private val ThreeByOne = WidgetSize.ThreeByOne
private val TwoByTwo = WidgetSize.TwoByTwo
private val ThreeByTwo = WidgetSize.ThreeByTwo

private val StartingSet = listOf(
    item(WidgetKind.CurrentRead, ThreeByTwo),
    item(WidgetKind.Clubs, TwoByOne),
    item(WidgetKind.Requests, OneByOne),
    item(WidgetKind.Wishlist, OneByOne),
    item(WidgetKind.Stats, TwoByOne),
    item(WidgetKind.Shelves, ThreeByOne),
)

/** A layout and where the A2 comps put each of its widgets on 3 columns. */
private class PackedLayout(val name: String, val items: List<HomeItem>, val placements: List<Placement>)

private val Table = listOf(
    PackedLayout(
        "the Starting Set",
        StartingSet,
        listOf(
            at(WidgetKind.CurrentRead, ThreeByTwo, row = 0, column = 0),
            at(WidgetKind.Clubs, TwoByOne, row = 2, column = 0),
            at(WidgetKind.Requests, OneByOne, row = 2, column = 2),
            at(WidgetKind.Wishlist, OneByOne, row = 3, column = 0),
            at(WidgetKind.Stats, TwoByOne, row = 3, column = 1),
            at(WidgetKind.Shelves, ThreeByOne, row = 4, column = 0),
        ),
    ),
    PackedLayout(
        "Club First",
        listOf(
            item(WidgetKind.Clubs, TwoByOne),
            item(WidgetKind.CurrentRead, ThreeByTwo),
            item(WidgetKind.Requests, OneByOne),
            item(WidgetKind.Wishlist, OneByOne),
            item(WidgetKind.Stats, TwoByOne),
            item(WidgetKind.Shelves, ThreeByOne),
        ),
        listOf(
            at(WidgetKind.Clubs, TwoByOne, row = 0, column = 0),
            at(WidgetKind.CurrentRead, ThreeByTwo, row = 1, column = 0),
            at(WidgetKind.Requests, OneByOne, row = 0, column = 2),
            at(WidgetKind.Wishlist, OneByOne, row = 3, column = 0),
            at(WidgetKind.Stats, TwoByOne, row = 3, column = 1),
            at(WidgetKind.Shelves, ThreeByOne, row = 4, column = 0),
        ),
    ),
    PackedLayout(
        "Requests First",
        listOf(
            item(WidgetKind.Requests, OneByOne),
            item(WidgetKind.CurrentRead, ThreeByTwo),
            item(WidgetKind.Clubs, TwoByOne),
            item(WidgetKind.Wishlist, OneByOne),
            item(WidgetKind.Stats, TwoByOne),
            item(WidgetKind.Shelves, ThreeByOne),
        ),
        listOf(
            at(WidgetKind.Requests, OneByOne, row = 0, column = 0),
            at(WidgetKind.CurrentRead, ThreeByTwo, row = 1, column = 0),
            at(WidgetKind.Clubs, TwoByOne, row = 0, column = 1),
            at(WidgetKind.Wishlist, OneByOne, row = 3, column = 0),
            at(WidgetKind.Stats, TwoByOne, row = 3, column = 1),
            at(WidgetKind.Shelves, ThreeByOne, row = 4, column = 0),
        ),
    ),
    PackedLayout(
        "All Small",
        WidgetKind.entries.map { item(it, OneByOne) },
        WidgetKind.entries.mapIndexed { index, kind -> at(kind, OneByOne, row = index / 3, column = index % 3) },
    ),
    PackedLayout(
        "Big Picture",
        listOf(
            item(WidgetKind.CurrentRead, ThreeByTwo),
            item(WidgetKind.Library, TwoByTwo),
            item(WidgetKind.Requests, OneByOne),
            item(WidgetKind.Wishlist, OneByOne),
            item(WidgetKind.Stats, ThreeByOne),
            item(WidgetKind.Series, ThreeByTwo),
            item(WidgetKind.Shelves, TwoByTwo),
            item(WidgetKind.Search, OneByOne),
            item(WidgetKind.Scanner, OneByOne),
        ),
        listOf(
            at(WidgetKind.CurrentRead, ThreeByTwo, row = 0, column = 0),
            at(WidgetKind.Library, TwoByTwo, row = 2, column = 0),
            at(WidgetKind.Requests, OneByOne, row = 2, column = 2),
            at(WidgetKind.Wishlist, OneByOne, row = 3, column = 2),
            at(WidgetKind.Stats, ThreeByOne, row = 4, column = 0),
            at(WidgetKind.Series, ThreeByTwo, row = 5, column = 0),
            at(WidgetKind.Shelves, TwoByTwo, row = 7, column = 0),
            at(WidgetKind.Search, OneByOne, row = 7, column = 2),
            at(WidgetKind.Scanner, OneByOne, row = 8, column = 2),
        ),
    ),
)

/** Four rows a page: two full pages, then Series 3×2 and Scanner 1×1 alone on a third. */
private val LongLayout = listOf(
    item(WidgetKind.CurrentRead, ThreeByTwo),
    item(WidgetKind.Clubs, TwoByOne),
    item(WidgetKind.Requests, OneByOne),
    item(WidgetKind.Wishlist, OneByOne),
    item(WidgetKind.Stats, TwoByOne),
    item(WidgetKind.Shelves, ThreeByTwo),
    item(WidgetKind.Library, ThreeByOne),
    item(WidgetKind.Search, ThreeByOne),
    item(WidgetKind.Series, ThreeByTwo),
    item(WidgetKind.Scanner, OneByOne),
)

private fun kindsOf(page: HomePage) = page.placements.map { it.item.kind }

class HomePackerTest : DescribeSpec({

    describe("packing widgets on 3 columns") {

        Table.forEach { layout ->
            it("places ${layout.name} at the first free position that fits each widget") {
                pack(layout.items) shouldBe layout.placements
            }
        }

        // Scenario: home-screen › A gap is backfilled
        it("puts a later 1×1 beside an earlier 2×1 and the 3×1 on the next row") {
            val items = listOf(
                item(WidgetKind.Clubs, TwoByOne),
                item(WidgetKind.Shelves, ThreeByOne),
                item(WidgetKind.Wishlist, OneByOne),
            )

            pack(items) shouldBe listOf(
                at(WidgetKind.Clubs, TwoByOne, row = 0, column = 0),
                at(WidgetKind.Shelves, ThreeByOne, row = 1, column = 0),
                at(WidgetKind.Wishlist, OneByOne, row = 0, column = 2),
            )
        }
    }

    describe("cutting widgets into pages") {

        context("when the Starting Set is alone on one page") {
            // Scenario: home-screen › A short Home
            it("splits three rows leading and two trailing") {
                val pages = paginate(StartingSet, rowsPerPage = 6)

                pages.map(::kindsOf) shouldBe listOf(
                    listOf(WidgetKind.CurrentRead, WidgetKind.Clubs, WidgetKind.Requests),
                    listOf(WidgetKind.Wishlist, WidgetKind.Stats, WidgetKind.Shelves),
                )
                pages.map { it.rows } shouldBe listOf(3, 2)
                pages[1].placements shouldBe listOf(
                    at(WidgetKind.Wishlist, OneByOne, row = 0, column = 0),
                    at(WidgetKind.Stats, TwoByOne, row = 0, column = 1),
                    at(WidgetKind.Shelves, ThreeByOne, row = 1, column = 0),
                )
            }
        }

        context("when the layout is longer than two pages") {
            // Scenario: home-screen › A widget can't be cut
            it("fills pages 1 and 2 and gives Series the leading page and Scanner the trailing one") {
                val pages = paginate(LongLayout, rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(4, 4, 2, 1)
                pages[2].placements shouldBe listOf(at(WidgetKind.Series, ThreeByTwo, row = 0, column = 0))
                pages[3].placements shouldBe listOf(at(WidgetKind.Scanner, OneByOne, row = 0, column = 0))
            }

            // Scenario: home-screen › Opening the phone
            it("lists pages in order, so the leading screen shows pages 1 and 3 and the trailing one 2 and 4") {
                val pages = paginate(LongLayout, rowsPerPage = 4)

                pages.map { kindsOf(it).first() } shouldBe
                    listOf(WidgetKind.CurrentRead, WidgetKind.Shelves, WidgetKind.Series, WidgetKind.Scanner)
            }
        }

        context("when a 3×2 comes next with one row left on the page") {
            // Scenario: home-screen › Pushed past a page break
            it("starts the next page, and a later 1×1 fills the row it left") {
                val items = listOf(
                    item(WidgetKind.CurrentRead, ThreeByTwo),
                    item(WidgetKind.Clubs, ThreeByOne),
                    item(WidgetKind.Library, ThreeByTwo),
                    item(WidgetKind.Wishlist, OneByOne),
                )

                val pages = paginate(items, rowsPerPage = 4)

                pages[0].placements.last() shouldBe at(WidgetKind.Wishlist, OneByOne, row = 3, column = 0)
                pages[1].placements shouldBe listOf(at(WidgetKind.Library, ThreeByTwo, row = 0, column = 0))
            }
        }

        context("when the last page is a single row") {
            it("stays whole") {
                val pages = paginate(listOf(item(WidgetKind.Search, ThreeByOne)), rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(1)
            }
        }

        context("when a widget crosses every row boundary of the last page") {
            it("stays whole") {
                val pages = paginate(listOf(item(WidgetKind.Series, ThreeByTwo)), rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(2)
            }
        }

        context("when any layout is cut into pages of 4 to 8 rows") {
            it("keeps every widget whole inside its page, in the 3 columns") {
                checkAll(seeded(), arbitrary { List(randomInt(0..14)) { randomHomeItem() } }, Exhaustive.of(4, 5, 6, 7, 8)) { items, rows ->
                    val pages = paginate(items, rows)

                    pages.forEach { page ->
                        page.placements.forEach {
                            (it.row + it.item.size.rows <= page.rows) shouldBe true
                            (it.column + it.item.size.columns <= HOME_COLUMNS) shouldBe true
                        }
                    }
                }
            }

            it("places every widget once") {
                checkAll(seeded(), arbitrary { List(randomInt(0..14)) { randomHomeItem() } }, Exhaustive.of(4, 5, 6, 7, 8)) { items, rows ->
                    paginate(items, rows).flatMap { it.placements }.map { it.item } shouldContainExactlyInAnyOrder items
                }
            }
        }
    }

    describe("the cell size") {
        it("fills the page's width between its margins and gutters") {
            cellSize(364.dp) shouldBe 100.dp
        }
    }

    describe("arranging Home for a window") {

        context("when Home is 402dp wide") {
            // Scenario: home-screen › Phone
            it("is one scroll with no page breaks") {
                val arrangement = homeArrangement(width = 402.dp, height = 800.dp, items = StartingSet)

                arrangement.shouldBeInstanceOf<HomeArrangement.Scroll>().placements shouldBe pack(StartingSet)
            }
        }

        context("when Home is wide but too short for four rows") {
            // Scenario: home-screen › Landscape phone
            it("is one scroll") {
                homeArrangement(width = 851.dp, height = 360.dp, items = StartingSet)
                    .shouldBeInstanceOf<HomeArrangement.Scroll>()
            }
        }

        context("when Home is 851dp wide") {
            // Scenario: home-screen › Open Pixel Fold
            it("shows two pages side by side") {
                val arrangement = homeArrangement(width = 851.dp, height = 800.dp, items = LongLayout)

                arrangement.shouldBeInstanceOf<HomeArrangement.Spreads>().pages.map { it.rows } shouldBe listOf(6, 5)
            }

            // Scenario: home-screen › Same layout, wider screen
            it("keeps the widgets' order and sizes when a layout made on a phone is shown open") {
                val spreads = homeArrangement(width = 851.dp, height = 800.dp, items = LongLayout)

                spreads.shouldBeInstanceOf<HomeArrangement.Spreads>().pages.flatMap { it.placements }.map { it.item } shouldBe LongLayout
            }

            // Scenario: home-screen › Closing the phone
            it("holds the same widgets as the scroll it becomes under 600dp") {
                val spreads = homeArrangement(width = 851.dp, height = 800.dp, items = LongLayout)
                val scroll = homeArrangement(width = 402.dp, height = 800.dp, items = LongLayout)

                spreads.shouldBeInstanceOf<HomeArrangement.Spreads>().pages.flatMap { it.placements }.map { it.item } shouldContainExactlyInAnyOrder LongLayout
                scroll.shouldBeInstanceOf<HomeArrangement.Scroll>().placements.map { it.item } shouldBe LongLayout
            }
        }

        context("when Home is 1024dp wide") {
            // Scenario: home-screen › Tablet
            it("shows two pages of 3 columns with cells larger than the phone's") {
                val arrangement = homeArrangement(width = 1024.dp, height = 768.dp, items = LongLayout)

                val spreads = arrangement.shouldBeInstanceOf<HomeArrangement.Spreads>()
                spreads.cell shouldBeGreaterThan 112.dp
                spreads.pages.flatMap { it.placements }.all { it.column + it.item.size.columns <= HOME_COLUMNS } shouldBe true
            }
        }

        context("when a page would be narrower than the narrowest phone") {
            it("is one scroll at 640dp, where each page is 320dp") {
                homeArrangement(width = 640.dp, height = 1000.dp, items = StartingSet).shouldBeInstanceOf<HomeArrangement.Scroll>()
            }
        }

        context("when Home is 719dp wide, a hair under two 360dp pages") {
            it("is one scroll") {
                homeArrangement(width = 719.dp, height = 1000.dp, items = StartingSet).shouldBeInstanceOf<HomeArrangement.Scroll>()
            }
        }

        context("when Home is 720dp wide, exactly two 360dp pages") {
            it("is two pages side by side") {
                homeArrangement(width = 720.dp, height = 1000.dp, items = StartingSet).shouldBeInstanceOf<HomeArrangement.Spreads>()
            }
        }

        context("when the height is either side of four rows a page") {
            it("is one scroll at three rows and two pages of four rows at four") {
                homeArrangement(width = 851.dp, height = 500.dp, items = StartingSet).shouldBeInstanceOf<HomeArrangement.Scroll>()
                homeArrangement(width = 851.dp, height = 540.dp, items = StartingSet)
                    .shouldBeInstanceOf<HomeArrangement.Spreads>().rowsPerPage shouldBe 4
            }
        }
    }

    describe("the hero's cell") {
        it("is as tall as its card and dots, and the next row starts under it") {
            val cells = homeArrangement(width = 412.dp, height = 800.dp, items = StartingSet).shouldBeInstanceOf<HomeArrangement.Scroll>().cells()

            cells[0].height shouldBe 192.dp
            cells[1].top shouldBe 192.dp + HomeGutter
        }

        it("leaves a Current Read of any other size as tall as its rows") {
            val cells = homeArrangement(width = 412.dp, height = 800.dp, items = listOf(item(WidgetKind.CurrentRead, TwoByTwo), item(WidgetKind.Clubs, OneByOne)))
                .shouldBeInstanceOf<HomeArrangement.Scroll>().cells()

            cells[0].height shouldBe 244.dp
        }

        it("moves up the rows under it on a page of two pages, as on one scroll") {
            val spread = homeArrangement(width = 851.dp, height = 800.dp, items = StartingSet).shouldBeInstanceOf<HomeArrangement.Spreads>()
            val cells = spread.cells()

            cells.first { it.item.isHero() }.height shouldBe 192.dp
            cells.first { it.item.kind == WidgetKind.Clubs }.top shouldBe 192.dp + HomeGutter
        }
    }
})
