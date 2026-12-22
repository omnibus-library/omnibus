package com.omnibus.omnibus.feature.home

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.GapsBeforePlacements
import com.omnibus.omnibus.data.home.GapsPlacements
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
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.nulls.shouldNotBeNull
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

/** Whether this box is [other] to within a hundredth of a dp, since a box is summed from its cells in a different order. */
private fun DpRect.isNear(other: DpRect): Boolean =
    listOf(left to other.left, top to other.top, right to other.right, bottom to other.bottom).all { (a, b) -> kotlin.math.abs(a.value - b.value) < 0.01f }

/** The box from the slot at ([firstColumn], [row]) to the one at ([lastColumn], [row]). */
private fun HomeArrangement.slotsBox(firstColumn: Int, lastColumn: Int, row: Int): DpRect {
    val slots = slots().filter { it.row == row }
    val first = slots.first { it.column == firstColumn }.box
    val last = slots.first { it.column == lastColumn }.box
    return DpRect(first.left, first.top, last.right, last.bottom)
}

class HomePackerTest : DescribeSpec({

    describe("packing widgets on 3 columns") {

        Table.forEach { layout ->
            it("places ${layout.name} at the first free position that fits each widget") {
                pack(layout.items) shouldBe layout.placements
            }
        }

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
                val pages = paginate(pack(StartingSet), rowsPerPage = 6)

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
                val pages = paginate(pack(LongLayout), rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(4, 4, 2, 1)
                pages[2].placements shouldBe listOf(at(WidgetKind.Series, ThreeByTwo, row = 0, column = 0))
                pages[3].placements shouldBe listOf(at(WidgetKind.Scanner, OneByOne, row = 0, column = 0))
            }

            // Scenario: home-screen › Opening the phone
            it("lists pages in order, so the leading screen shows pages 1 and 3 and the trailing one 2 and 4") {
                val pages = paginate(pack(LongLayout), rowsPerPage = 4)

                pages.map { kindsOf(it).first() } shouldBe
                    listOf(WidgetKind.CurrentRead, WidgetKind.Shelves, WidgetKind.Series, WidgetKind.Scanner)
            }
        }

        context("when a 3×2 comes next with one row left on the page") {
            val items = listOf(
                item(WidgetKind.CurrentRead, ThreeByTwo),
                item(WidgetKind.Clubs, ThreeByOne),
                item(WidgetKind.Library, ThreeByTwo),
                item(WidgetKind.Wishlist, OneByOne),
            )

            // Scenario: home-screen › Pushed past a page break
            it("starts the next page with its row, and the row it leaves stays empty") {
                val pages = paginate(pack(items), rowsPerPage = 4)

                pages[0].rows shouldBe 3
                pages[1].firstRow shouldBe 3
                pages[1].placements shouldBe listOf(
                    at(WidgetKind.Library, ThreeByTwo, row = 0, column = 0),
                    at(WidgetKind.Wishlist, OneByOne, row = 2, column = 0),
                )
            }

            // Scenario: home-screen › Pushed past a page break
            it("leaves the 1×1 under it, as the saved layout puts it") {
                val pages = paginate(pack(items), rowsPerPage = 4)

                pages.flatMap { page -> page.placements.map { it.copy(row = it.row + page.firstRow) } } shouldBe pack(items)
            }
        }

        context("when a row has no widget in it") {
            // Scenario: home-screen › An empty row counts toward its page
            it("takes a row of its page") {
                val placements = listOf(at(WidgetKind.Stats, TwoByOne, row = 0, column = 0), at(WidgetKind.CurrentRead, ThreeByTwo, row = 2, column = 0))

                val pages = paginate(placements, rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(2, 2)
                pages.map { it.firstRow } shouldBe listOf(0, 2)
                pages[1].placements shouldBe listOf(at(WidgetKind.CurrentRead, ThreeByTwo, row = 0, column = 0))
            }
        }

        context("when edit mode adds rows under the last widget") {
            it("gives them to the last page") {
                val placements = pack(listOf(item(WidgetKind.Shelves, ThreeByOne)))

                val pages = paginate(placements, rowsPerPage = 4, rows = 3)

                pages.map { it.rows } shouldBe listOf(2, 1)
                pages.map { it.firstRow } shouldBe listOf(0, 2)
            }

            it("starts a page for them when the last page is full") {
                val placements = pack(listOf(item(WidgetKind.Shelves, ThreeByOne), item(WidgetKind.Stats, ThreeByOne), item(WidgetKind.Wishlist, ThreeByOne), item(WidgetKind.Series, ThreeByOne)))

                paginate(placements, rowsPerPage = 4, rows = 6).map { it.rows } shouldBe listOf(4, 2)
            }
        }

        context("when the last page is split in two") {
            it("starts each half at its own layout row") {
                val pages = paginate(pack(StartingSet), rowsPerPage = 6)

                pages.map { it.firstRow } shouldBe listOf(0, 3)
            }
        }

        context("when the last page is a single row") {
            it("stays whole") {
                val pages = paginate(pack(listOf(item(WidgetKind.Search, ThreeByOne))), rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(1)
            }
        }

        context("when a widget crosses every row boundary of the last page") {
            it("stays whole") {
                val pages = paginate(pack(listOf(item(WidgetKind.Series, ThreeByTwo))), rowsPerPage = 4)

                pages.map { it.rows } shouldBe listOf(2)
            }
        }

        context("when any layout is cut into pages of 4 to 8 rows") {
            it("keeps every widget whole inside its page, in the 3 columns") {
                checkAll(seeded(), arbitrary { List(randomInt(0..14)) { randomHomeItem() } }, Exhaustive.of(4, 5, 6, 7, 8)) { items, rows ->
                    val pages = paginate(pack(items), rows)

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
                    paginate(pack(items), rows).flatMap { it.placements }.map { it.item } shouldContainExactlyInAnyOrder items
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
                val arrangement = homeArrangement(width = 402.dp, height = 800.dp, placements = pack(StartingSet))

                arrangement.shouldBeInstanceOf<HomeArrangement.Scroll>().placements shouldBe pack(StartingSet)
            }
        }

        context("when Home is wide but too short for four rows") {
            // Scenario: home-screen › Landscape phone
            it("is one scroll") {
                homeArrangement(width = 851.dp, height = 360.dp, placements = pack(StartingSet))
                    .shouldBeInstanceOf<HomeArrangement.Scroll>()
            }
        }

        context("when Home is 851dp wide") {
            // Scenario: home-screen › Open Pixel Fold
            it("shows two pages side by side") {
                val arrangement = homeArrangement(width = 851.dp, height = 800.dp, placements = pack(LongLayout))

                arrangement.shouldBeInstanceOf<HomeArrangement.Spreads>().pages.map { it.rows } shouldBe listOf(6, 5)
            }

            // Scenario: home-screen › Same layout, wider screen
            it("keeps each widget's cell when a layout made on a phone is shown open") {
                val spreads = homeArrangement(width = 851.dp, height = 800.dp, placements = pack(LongLayout))

                spreads.shouldBeInstanceOf<HomeArrangement.Spreads>().pages
                    .flatMap { page -> page.placements.map { it.copy(row = it.row + page.firstRow) } } shouldBe pack(LongLayout)
            }

            // Scenario: home-screen › Closing the phone
            it("holds every widget at the same cell as the scroll it becomes under 600dp") {
                val spreads = homeArrangement(width = 851.dp, height = 800.dp, placements = pack(LongLayout))
                val scroll = homeArrangement(width = 402.dp, height = 800.dp, placements = pack(LongLayout))

                spreads.shouldBeInstanceOf<HomeArrangement.Spreads>().pages
                    .flatMap { page -> page.placements.map { it.copy(row = it.row + page.firstRow) } } shouldContainExactlyInAnyOrder pack(LongLayout)
                scroll.shouldBeInstanceOf<HomeArrangement.Scroll>().placements shouldBe pack(LongLayout)
            }
        }

        context("when Home is 1024dp wide") {
            // Scenario: home-screen › Tablet
            it("shows two pages of 3 columns with cells larger than the phone's") {
                val arrangement = homeArrangement(width = 1024.dp, height = 768.dp, placements = pack(LongLayout))

                val spreads = arrangement.shouldBeInstanceOf<HomeArrangement.Spreads>()
                spreads.cell shouldBeGreaterThan 112.dp
                spreads.pages.flatMap { it.placements }.all { it.column + it.item.size.columns <= HOME_COLUMNS } shouldBe true
            }
        }

        context("when a page would be narrower than the narrowest phone") {
            it("is one scroll at 640dp, where each page is 320dp") {
                homeArrangement(width = 640.dp, height = 1000.dp, placements = pack(StartingSet)).shouldBeInstanceOf<HomeArrangement.Scroll>()
            }
        }

        context("when Home is 719dp wide, a hair under two 360dp pages") {
            it("is one scroll") {
                homeArrangement(width = 719.dp, height = 1000.dp, placements = pack(StartingSet)).shouldBeInstanceOf<HomeArrangement.Scroll>()
            }
        }

        context("when Home is 720dp wide, exactly two 360dp pages") {
            it("is two pages side by side") {
                homeArrangement(width = 720.dp, height = 1000.dp, placements = pack(StartingSet)).shouldBeInstanceOf<HomeArrangement.Spreads>()
            }
        }

        context("when the height is either side of four rows a page") {
            it("is one scroll at three rows and two pages of four rows at four") {
                homeArrangement(width = 851.dp, height = 500.dp, placements = pack(StartingSet)).shouldBeInstanceOf<HomeArrangement.Scroll>()
                homeArrangement(width = 851.dp, height = 540.dp, placements = pack(StartingSet))
                    .shouldBeInstanceOf<HomeArrangement.Spreads>().rowsPerPage shouldBe 4
            }
        }
    }

    describe("the cells an arrangement shows") {

        context("when Home is one scroll") {
            it("lists every cell of every row, empty ones too, in reading order") {
                val scroll = homeArrangement(width = 412.dp, height = 800.dp, placements = GapsPlacements)

                scroll.slots().map { it.column to it.row } shouldBe (0 until 6).flatMap { row -> (0 until HOME_COLUMNS).map { column -> column to row } }
            }

            it("lists the rows edit mode adds under the last widget") {
                val scroll = homeArrangement(width = 412.dp, height = 800.dp, placements = GapsPlacements, rows = 8)

                scroll.slots().maxOf { it.row } shouldBe 7
            }

            it("tops each cell at its row, with the rows under the hero moved up beneath it") {
                val slots = homeArrangement(width = 412.dp, height = 800.dp, placements = pack(StartingSet)).slots()

                slots.first { it.row == 2 && it.column == 0 }.box.top shouldBe 192.dp + HomeGutter
            }
        }

        context("when Home shows pages") {
            it("counts each cell's row in layout rows and names its page") {
                val spreads = homeArrangement(width = 851.dp, height = 800.dp, placements = pack(LongLayout)).shouldBeInstanceOf<HomeArrangement.Spreads>()

                val onSecondPage = spreads.slots().filter { it.page == 1 }

                onSecondPage.minOf { it.row } shouldBe spreads.pages[1].firstRow
                onSecondPage.maxOf { it.row } shouldBe spreads.pages[1].firstRow + spreads.pages[1].rows - 1
            }
        }

        it("takes the box a widget would fill at a cell, across its columns") {
            val scroll = homeArrangement(width = 412.dp, height = 800.dp, placements = GapsPlacements, rows = 8)
            val slots = scroll.slots()

            val box = scroll.boxOf(Placement(item(WidgetKind.Stats, TwoByOne), column = 1, row = 6)).shouldNotBeNull()

            box.left shouldBe slots.first { it.column == 1 && it.row == 6 }.box.left
            box.top shouldBe slots.first { it.column == 1 && it.row == 6 }.box.top
            box.right.value shouldBe (slots.first { it.column == 2 && it.row == 6 }.box.right.value plusOrMinus 0.01f)
        }

        it("takes no box for a widget whose rows run past the last") {
            val scroll = homeArrangement(width = 412.dp, height = 800.dp, placements = GapsPlacements, rows = 8)

            scroll.boxOf(Placement(item(WidgetKind.Series, ThreeByTwo), column = 0, row = 7)) shouldBe null
        }
    }

    describe("the grid's height") {
        it("runs to the bottom of its last row, empty rows included") {
            val scroll = homeArrangement(width = 412.dp, height = 800.dp, placements = GapsPlacements, rows = 8)

            scroll.contentHeight().value shouldBe (scroll.slots().last().box.bottom.value plusOrMinus 0.01f)
        }

        it("is as tall as the hero when the layout ends with it") {
            homeArrangement(width = 412.dp, height = 800.dp, placements = pack(listOf(item(WidgetKind.CurrentRead, ThreeByTwo))))
                .contentHeight() shouldBe 192.dp
        }

        it("is nothing for a layout with no rows") {
            homeArrangement(width = 412.dp, height = 800.dp, placements = emptyList()).contentHeight() shouldBe 0.dp
        }
    }

    describe("where the + outline sits") {
        val outline = item(WidgetKind.Scanner, OneByOne)

        it("is beside the last widget when its row has room") {
            placeAfter(outline, listOf(at(WidgetKind.Clubs, TwoByOne, row = 0, column = 0))) shouldBe Placement(outline, column = 2, row = 0)
        }

        it("is at the start of the next row when the last widget's row is full") {
            placeAfter(outline, pack(StartingSet)) shouldBe Placement(outline, column = 0, row = 5)
        }

        it("is under a last widget that is two rows tall, which covers its row to the last column") {
            placeAfter(outline, GapsPlacements) shouldBe Placement(outline, column = 0, row = 6)
        }

        it("is the first cell on an empty Home") {
            placeAfter(outline, emptyList()) shouldBe Placement(outline, column = 0, row = 0)
        }
    }

    describe("the empty cells edit mode draws") {
        val phone = { placements: List<Placement>, rows: Int -> homeArrangement(width = 412.dp, height = 800.dp, placements = placements, rows = rows) }

        // Scenario: home-layout-editing › Gaps in edit mode
        it("each run of empty cells in a row is one slot") {
            val scroll = phone(GapsPlacements, 6)

            val gaps = scroll.gapBoxes()

            gaps.size shouldBe 3
            gaps[0].isNear(scroll.slotsBox(2, 2, 1)) shouldBe true
            gaps[1].isNear(scroll.slotsBox(1, 1, 2)) shouldBe true
            gaps[2].isNear(scroll.slotsBox(0, 2, 3)) shouldBe true
        }

        // Scenario: home-layout-editing › Gaps in edit mode
        it("while a widget is lifted, its cells are slots and the drop target's are not") {
            val scroll = phone(GapsBeforePlacements, 6)
            val library = item(WidgetKind.Library, OneByOne)

            val gaps = scroll.gapBoxes(lifted = library, target = Placement(library, column = 0, row = 2))

            gaps.size shouldBe 3
            gaps[0].isNear(scroll.slotsBox(2, 2, 1)) shouldBe true
            gaps[1].isNear(scroll.slotsBox(1, 1, 2)) shouldBe true
            gaps[2].isNear(scroll.slotsBox(0, 2, 3)) shouldBe true
        }

        // Scenario: home-layout-editing › Room below the last widget
        it("the + outline's cell is not a slot") {
            val outline = item(WidgetKind.Scanner, OneByOne)
            val scroll = phone(GapsPlacements + placeAfter(outline, GapsPlacements), 8)

            val inTheOutlinesRow = scroll.gapBoxes().filter { box -> box.top == scroll.slotsBox(0, 0, 6).top }

            inTheOutlinesRow.size shouldBe 1
            inTheOutlinesRow.single().isNear(scroll.slotsBox(1, 2, 6)) shouldBe true
        }

        // Scenario: home-layout-editing › Room below the last widget
        it("the rows edit mode adds are slots") {
            val scroll = phone(GapsPlacements, 8)

            val gaps = scroll.gapBoxes()

            gaps.takeLast(2).forEachIndexed { index, box -> box.isNear(scroll.slotsBox(0, 2, 6 + index)) shouldBe true }
        }

        it("a page's room left by a pushed widget is not a slot") {
            val pushed = pack(
                listOf(
                    item(WidgetKind.CurrentRead, ThreeByTwo),
                    item(WidgetKind.Clubs, ThreeByOne),
                    item(WidgetKind.Library, ThreeByTwo),
                    item(WidgetKind.Wishlist, OneByOne),
                ),
            )
            val spreads = homeArrangement(width = 851.dp, height = 560.dp, placements = pushed)

            val gaps = spreads.gapBoxes()

            gaps.size shouldBe 1
            gaps.single().isNear(spreads.slotsBox(1, 2, 5)) shouldBe true
        }
    }

    describe("the hero's cell") {
        it("is as tall as its card and dots, and the next row starts under it") {
            val cells = homeArrangement(width = 412.dp, height = 800.dp, placements = pack(StartingSet)).shouldBeInstanceOf<HomeArrangement.Scroll>().cells()

            cells[0].height shouldBe 192.dp
            cells[1].top shouldBe 192.dp + HomeGutter
        }

        it("leaves a Current Read of any other size as tall as its rows") {
            val cells = homeArrangement(width = 412.dp, height = 800.dp, placements = pack(listOf(item(WidgetKind.CurrentRead, TwoByTwo), item(WidgetKind.Clubs, OneByOne))))
                .shouldBeInstanceOf<HomeArrangement.Scroll>().cells()

            cells[0].height shouldBe 244.dp
        }

        it("moves up the rows under it on a page of two pages, as on one scroll") {
            val spread = homeArrangement(width = 851.dp, height = 800.dp, placements = pack(StartingSet)).shouldBeInstanceOf<HomeArrangement.Spreads>()
            val cells = spread.cells()

            cells.first { it.item.isHero() }.height shouldBe 192.dp
            cells.first { it.item.kind == WidgetKind.Clubs }.top shouldBe 192.dp + HomeGutter
        }
    }
})
