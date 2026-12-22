package com.omnibus.omnibus.feature.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.AllAvailable
import com.omnibus.omnibus.data.home.ClubsOff
import com.omnibus.omnibus.data.home.GapsBeforePlacements
import com.omnibus.omnibus.data.home.GapsPlacements
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.StepsPlacements
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.at
import com.omnibus.omnibus.data.home.homeLayoutOf
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.data.home.startingSet
import com.omnibus.omnibus.data.home.usedRows
import com.omnibus.omnibus.data.home.visiblePlacements
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

private fun item(kind: WidgetKind, size: WidgetSize = WidgetSize.OneByOne, options: Map<String, String> = emptyMap()) =
    HomeItem(kind, size, options)

private fun layout(vararg items: HomeItem, seen: Set<WidgetKind> = emptySet(), lastSizes: Map<WidgetKind, WidgetSize> = emptyMap()) =
    HomeLayout(pack(items.toList()), seen, lastSizes)

private fun HomeLayout.kinds() = items.map { it.kind }

private fun HomeLayout.without(kind: WidgetKind) = placements.filter { it.item.kind != kind }

/** [placements] on a phone with the rows edit mode adds, which is what a drag runs over. */
private fun phone(placements: List<Placement>, extra: List<Placement> = emptyList()) =
    homeArrangement(width = 412.dp, height = 800.dp, placements = placements + extra, rows = usedRows(placements) + HOME_EDIT_ROWS)

/** Where the cell at [column] and [row] starts, in the pixels a drag reports, so a test names a cell instead of a pixel. */
private fun HomeArrangement.topLeftOf(column: Int, row: Int): Offset =
    slots().first { it.column == column && it.row == row }.box.let { Offset(it.left.value, it.top.value) }

class HomeEditorTest : DescribeSpec({

    describe("removing a widget") {
        // Scenario: home-layout-editing › Remove and restore
        it("takes it off Home and remembers the size it had") {
            val before = layout(item(WidgetKind.Clubs, WidgetSize.TwoByOne), item(WidgetKind.Stats, WidgetSize.TwoByOne), item(WidgetKind.Shelves))

            val after = before.remove(WidgetKind.Stats, AllAvailable)

            after.kinds() shouldBe listOf(WidgetKind.Clubs, WidgetKind.Shelves)
            after.lastSizes shouldBe mapOf(WidgetKind.Stats to WidgetSize.TwoByOne)
        }

        // Scenario: home-layout-editing › Removing leaves a gap
        it("leaves its cells empty and moves nothing else") {
            val before = homeLayoutOf(GapsPlacements)

            val after = before.remove(WidgetKind.Stats, AllAvailable)

            after.placements shouldBe before.without(WidgetKind.Stats)
        }

        // Scenario: home-layout-editing › Removing leaves a gap
        it("doesn't move a widget shown at its first gap into the cells that were freed") {
            val before = homeLayoutOf(
                listOf(
                    at(WidgetKind.Requests, WidgetSize.OneByOne, 0, 0),
                    at(WidgetKind.Shelves, WidgetSize.ThreeByOne, 0, 1),
                    at(WidgetKind.Clubs, WidgetSize.TwoByOne, 0, 0),
                ),
            )

            val after = before.remove(WidgetKind.Requests, AllAvailable)

            visiblePlacements(after, AllAvailable) shouldBe
                listOf(at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0), at(WidgetKind.Shelves, WidgetSize.ThreeByOne, 0, 1))
        }

        it("takes a hidden widget off Home too, leaving the others as they were saved") {
            val before = homeLayoutOf(GapsPlacements + at(WidgetKind.Clubs, WidgetSize.TwoByOne, 0, 3))

            val after = before.remove(WidgetKind.Clubs, ClubsOff)

            after.kinds() shouldBe GapsPlacements.map { it.item.kind }
        }

        it("leaves the layout alone for a widget that isn't on it") {
            val before = layout(item(WidgetKind.Clubs))

            before.remove(WidgetKind.Stats, AllAvailable) shouldBe before
        }
    }

    describe("resizing a widget") {
        // Scenario: home-layout-editing › Resize
        it("keeps its cell when the new size fits") {
            val before = startingSet(AllAvailable)

            val after = before.resize(WidgetKind.Shelves, WidgetSize.ThreeByTwo, AllAvailable)

            after.placements shouldBe before.placements.map { if (it.item.kind == WidgetKind.Shelves) it.copy(item = item(WidgetKind.Shelves, WidgetSize.ThreeByTwo)) else it }
        }

        it("keeps its options") {
            val before = layout(
                item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
                item(WidgetKind.Library, WidgetSize.TwoByOne, mapOf("sort" to "title")),
            )

            val after = before.resize(WidgetKind.Library, WidgetSize.ThreeByOne, AllAvailable)

            after.items shouldBe listOf(item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo), item(WidgetKind.Library, WidgetSize.ThreeByOne, mapOf("sort" to "title")))
        }

        // Scenario: home-layout-editing › A size that doesn't fit
        it("is refused when it would cover another widget") {
            val before = startingSet(AllAvailable)

            before.resize(WidgetKind.Clubs, WidgetSize.ThreeByOne, AllAvailable) shouldBe before
        }

        it("is refused when it would run past the 3 columns") {
            val before = startingSet(AllAvailable)

            before.resize(WidgetKind.Requests, WidgetSize.TwoByOne, AllAvailable) shouldBe before
        }

        it("ignores a size the widget doesn't allow") {
            val before = layout(item(WidgetKind.Scanner, WidgetSize.OneByOne))

            before.resize(WidgetKind.Scanner, WidgetSize.TwoByTwo, AllAvailable) shouldBe before
        }
    }

    describe("setting a widget's option") {
        // Scenario: home-layout-editing › Options
        it("stores a value its kind offers") {
            val before = layout(item(WidgetKind.Library, WidgetSize.TwoByOne))

            before.setOption(WidgetKind.Library, "sort", "title").items.single().options shouldBe mapOf("sort" to "title")
        }

        it("ignores a value its kind doesn't offer, and a key it doesn't have") {
            val before = layout(item(WidgetKind.Library, WidgetSize.TwoByOne))

            before.setOption(WidgetKind.Library, "sort", "shoe_size") shouldBe before
            before.setOption(WidgetKind.Library, "scope", "everyone") shouldBe before
            before.setOption(WidgetKind.Clubs, "scope", "everyone") shouldBe before
        }
    }

    describe("adding a widget") {
        // Scenario: home-layout-editing › Add from +
        it("puts it in the first gap it fits, marks it seen and forgets its last size") {
            val before = homeLayoutOf(
                listOf(at(WidgetKind.Clubs, WidgetSize.OneByOne, 0, 0)),
                seen = setOf(WidgetKind.Clubs),
                lastSizes = mapOf(WidgetKind.Series to WidgetSize.ThreeByOne),
            )

            val after = before.add(WidgetKind.Series, WidgetSize.TwoByOne, AllAvailable)

            after.placements shouldBe listOf(at(WidgetKind.Clubs, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Series, WidgetSize.TwoByOne, 1, 0))
            after.seen shouldBe setOf(WidgetKind.Clubs, WidgetKind.Series)
            after.lastSizes shouldBe emptyMap()
        }

        // Scenario: home-layout-editing › Add from +
        it("puts it in the first empty cell it fits, in reading order") {
            val after = homeLayoutOf(GapsPlacements).add(WidgetKind.Clubs, WidgetSize.OneByOne, AllAvailable)

            after.placements.first { it.item.kind == WidgetKind.Clubs } shouldBe at(WidgetKind.Clubs, WidgetSize.OneByOne, 2, 1)
        }

        // Scenario: home-layout-editing › Add from +
        it("puts it below the last row when no gap fits") {
            val after = homeLayoutOf(GapsPlacements).add(WidgetKind.Series, WidgetSize.ThreeByTwo, AllAvailable)

            after.placements.first { it.item.kind == WidgetKind.Series } shouldBe at(WidgetKind.Series, WidgetSize.ThreeByTwo, 0, 6)
        }

        it("counts a hidden widget's saved cells as empty") {
            val before = homeLayoutOf(listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0)))

            val after = before.add(WidgetKind.Library, WidgetSize.OneByOne, ClubsOff)

            after.placements.first { it.item.kind == WidgetKind.Library } shouldBe at(WidgetKind.Library, WidgetSize.OneByOne, 1, 0)
            after.placements.first { it.item.kind == WidgetKind.Clubs } shouldBe at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0)
        }

        // Scenario: home-layout-editing › Remove and restore
        it("puts a removed widget back in its old cells while nothing else covers them") {
            val removed = homeLayoutOf(GapsPlacements).remove(WidgetKind.Stats, AllAvailable)

            val restored = removed.add(WidgetKind.Stats, WidgetSize.TwoByOne, AllAvailable)

            restored.placements.first { it.item.kind == WidgetKind.Stats } shouldBe at(WidgetKind.Stats, WidgetSize.TwoByOne, 0, 1)
        }

        // Scenario: home-widgets › No duplicates
        it("ignores a widget that is already on Home") {
            val before = layout(item(WidgetKind.Clubs))

            before.add(WidgetKind.Clubs, WidgetSize.TwoByOne, AllAvailable) shouldBe before
        }

        it("ignores a size the widget doesn't allow") {
            val before = layout(item(WidgetKind.Clubs))

            before.add(WidgetKind.Search, WidgetSize.ThreeByTwo, AllAvailable) shouldBe before
        }
    }

    describe("the size an added widget starts on") {
        // Scenario: home-layout-editing › Remove and restore
        it("is the size it was removed at") {
            layout(lastSizes = mapOf(WidgetKind.Stats to WidgetSize.TwoByOne)).addSizeStart(WidgetKind.Stats) shouldBe WidgetSize.TwoByOne
        }

        // Scenario: home-layout-editing › Add from +
        it("is its smallest size when it has never been placed") {
            layout().addSizeStart(WidgetKind.Library) shouldBe WidgetSize.OneByOne
        }
    }

    describe("moving a widget") {
        // Scenario: home-layout-editing › Move into a gap
        it("puts only that widget on the cells given") {
            val before = homeLayoutOf(GapsPlacements)

            before.move(WidgetKind.Library, column = 1, row = 2, AllAvailable).placements shouldBe GapsBeforePlacements
        }

        // Scenario: home-layout-editing › A drop over another widget
        it("onto another widget is refused") {
            val before = homeLayoutOf(GapsPlacements)

            before.move(WidgetKind.Library, column = 2, row = 2, AllAvailable) shouldBe before
        }

        it("may take cells the widget already covers") {
            val before = homeLayoutOf(GapsPlacements)

            before.move(WidgetKind.Stats, column = 1, row = 1, AllAvailable).placements.first { it.item.kind == WidgetKind.Stats } shouldBe
                at(WidgetKind.Stats, WidgetSize.TwoByOne, 1, 1)
        }

        // Scenario: home-layout-editing › Move the hero down
        it("puts a widget on the empty rows below the last one, leaving the rows it left empty") {
            val before = homeLayoutOf(GapsPlacements)

            val after = before.move(WidgetKind.CurrentRead, column = 0, row = 6, AllAvailable)

            after.placements shouldBe GapsPlacements.map { if (it.item.kind == WidgetKind.CurrentRead) it.copy(row = 6) else it }
        }

        it("keeps a hidden widget at its saved cell") {
            val before = homeLayoutOf(
                listOf(
                    at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0),
                    at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0),
                    at(WidgetKind.Requests, WidgetSize.OneByOne, 0, 1),
                ),
            )

            val after = before.move(WidgetKind.Requests, column = 2, row = 1, ClubsOff)

            after.placements.first { it.item.kind == WidgetKind.Clubs } shouldBe at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0)
        }

        it("ignores a widget that isn't on Home") {
            val before = homeLayoutOf(GapsPlacements)

            before.move(WidgetKind.Series, column = 0, row = 3, AllAvailable) shouldBe before
        }
    }

    describe("saving an edit") {
        it("stores each shown widget at the cell it is shown at, shown widgets first") {
            val before = homeLayoutOf(
                listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Library, WidgetSize.OneByOne, 0, 0)),
            )

            val after = before.add(WidgetKind.Series, WidgetSize.OneByOne, AllAvailable)

            after.placements shouldBe listOf(
                at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0),
                at(WidgetKind.Library, WidgetSize.OneByOne, 1, 0),
                at(WidgetKind.Series, WidgetSize.OneByOne, 2, 0),
            )
        }

        // Scenario: home-screen › A widget comes back to a filled cell
        it("puts a widget that comes back from hidden behind the ones the reader arranged") {
            val before = homeLayoutOf(listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Clubs, WidgetSize.OneByOne, 1, 0)))

            val after = before.move(WidgetKind.Stats, column = 1, row = 0, ClubsOff)

            after.placements shouldBe listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 1, 0), at(WidgetKind.Clubs, WidgetSize.OneByOne, 1, 0))
            visiblePlacements(after, AllAvailable) shouldBe
                listOf(at(WidgetKind.Clubs, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Stats, WidgetSize.OneByOne, 1, 0))
        }
    }

    describe("marking kinds as seen") {
        it("adds them to the kinds the layout has met") {
            layout(seen = setOf(WidgetKind.Clubs)).markSeen(setOf(WidgetKind.Series)).seen shouldBe setOf(WidgetKind.Clubs, WidgetKind.Series)
        }
    }

    describe("the cell a widget moves to without dragging") {
        fun steps(kind: WidgetKind, later: Boolean) = nearestFit(StepsPlacements, kind, later)

        // Scenario: home-layout-editing › Move without dragging
        it("is the next cell it fits for Move later, its own cells counting as empty") {
            steps(WidgetKind.Clubs, later = true) shouldBe at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0)
        }

        // Scenario: home-layout-editing › Move without dragging
        it("is the nearest cell before it that it fits for Move earlier") {
            steps(WidgetKind.Requests, later = false) shouldBe at(WidgetKind.Requests, WidgetSize.OneByOne, 0, 1)
        }

        // Scenario: home-layout-editing › Move without dragging
        it("is none for Move earlier when nothing fits before it") {
            steps(WidgetKind.Clubs, later = false).shouldBeNull()
            steps(WidgetKind.Shelves, later = false).shouldBeNull()
        }

        // Scenario: home-layout-editing › Move without dragging
        it("reaches the empty rows under the last widget for Move later") {
            steps(WidgetKind.Shelves, later = true) shouldBe at(WidgetKind.Shelves, WidgetSize.ThreeByOne, 0, 3)
        }


        it("is none for a widget that isn't on Home") {
            steps(WidgetKind.Series, later = true).shouldBeNull()
        }
    }

    describe("where a lifted widget lands") {
        val library = item(WidgetKind.Library)

        context("when Home is one scroll on a 412dp phone") {
            // Scenario: home-layout-editing › Move into a gap
            it("is the empty cell nearest the widget's top left") {
                val grid = phone(GapsBeforePlacements)
                val nearTheEmptyCell = grid.topLeftOf(column = 0, row = 2) + Offset(6f, 6f)

                grid.dropTarget(library, nearTheEmptyCell) shouldBe Placement(library, column = 0, row = 2)
            }

            // Scenario: home-layout-editing › A drop over another widget
            it("is none over another widget") {
                val grid = phone(GapsPlacements)

                grid.dropTarget(library, grid.topLeftOf(column = 2, row = 2)).shouldBeNull()
            }

            it("may cover the widget's own cells") {
                val stats = item(WidgetKind.Stats, WidgetSize.TwoByOne)
                val grid = phone(GapsPlacements)

                grid.dropTarget(stats, grid.topLeftOf(column = 1, row = 1)) shouldBe Placement(stats, column = 1, row = 1)
            }

            it("keeps a wide widget inside the 3 columns") {
                val stats = item(WidgetKind.Stats, WidgetSize.TwoByOne)
                val grid = phone(GapsPlacements)

                grid.dropTarget(stats, grid.topLeftOf(column = 2, row = 3)) shouldBe Placement(stats, column = 1, row = 3)
            }

            it("is none when the widget would run past the last row") {
                val hero = item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo)
                val grid = phone(GapsPlacements)

                grid.dropTarget(hero, grid.topLeftOf(column = 0, row = 7)).shouldBeNull()
            }

            it("takes the + outline's cell") {
                val grid = phone(GapsPlacements, extra = listOf(placeAfter(AddSlot, GapsPlacements)))

                grid.dropTarget(library, grid.topLeftOf(column = 0, row = 6), ignoring = AddSlot) shouldBe Placement(library, column = 0, row = 6)
            }

            it("scales the widget's corner by the density, as a drag reports it in pixels") {
                val grid = phone(GapsBeforePlacements)
                val cell = grid.topLeftOf(column = 0, row = 2)

                grid.dropTarget(library, Offset(cell.x * 2f + 3f, cell.y * 2f + 3f), density = 2f) shouldBe Placement(library, column = 0, row = 2)
            }
        }

        context("when Home shows two pages of four rows") {
            val clubs = item(WidgetKind.Clubs, WidgetSize.TwoByTwo)
            val fullPage = pack(listOf(item(WidgetKind.Shelves, WidgetSize.ThreeByOne), item(WidgetKind.Stats, WidgetSize.ThreeByOne), item(WidgetKind.Wishlist, WidgetSize.ThreeByOne)))
            val placements = fullPage + Placement(clubs, column = 0, row = 4)
            fun pages() = homeArrangement(width = 851.dp, height = 560.dp, placements = placements, rows = usedRows(placements) + HOME_EDIT_ROWS)
                .let { it as HomeArrangement.Spreads }

            // Scenario: home-layout-editing › A drop across a page cut
            it("is none across a page cut") {
                val grid = pages()

                grid.dropTarget(clubs, grid.topLeftOf(column = 0, row = 3)).shouldBeNull()
            }

            // Scenario: home-layout-editing › Drag across to the other screen
            it("on the other page is that page's cells, counted in layout rows") {
                val grid = pages()

                val target = grid.dropTarget(clubs, grid.topLeftOf(column = 0, row = 6))

                target shouldBe Placement(clubs, column = 0, row = grid.pages[1].firstRow + 2)
            }
        }
    }
})
