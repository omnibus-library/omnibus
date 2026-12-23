package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.enum
import io.kotest.property.exhaustive.of

class HomeLayoutTest : DescribeSpec({

    val everyKind = WidgetKind.entries.toSet()
    val everyKey = WidgetKind.entries.joinToString(",") { "\"${it.key}\"" }

    // The default is an ordered list with no cells, which every older layout on a device is.
    fun stored(items: String, seen: String = everyKey, version: String = "\"version\":1") =
        """{$version,"items":[$items],"seen":[$seen],"last_sizes":{}}"""

    fun storedWithCells(items: String) = stored(items, version = "\"version\":2")

    fun loaded(json: String, offered: Set<WidgetKind> = everyKind): DecodedLayout.Loaded =
        decodeHomeLayout(json, offered).shouldBeInstanceOf<DecodedLayout.Loaded>()

    describe("decoding a stored layout") {

        context("when the stored text can't be read") {
            // Scenario: home-layout-editing › Corrupt layout
            it("resets for text that isn't a layout object") {
                checkAll(Exhaustive.of("", "{", "not json", "[]", "null", "\"clubs\"", """{"version":1}""")) { text ->
                    decodeHomeLayout(text, everyKind) shouldBe DecodedLayout.Reset
                }
            }
        }

        context("when the version is missing or newer than the app knows") {
            it("resets for a missing version, one above the current, or one that isn't a number") {
                checkAll(
                    Exhaustive.of(
                        """{"items":[],"seen":[]}""",
                        """{"version":${HOME_LAYOUT_VERSION + 1},"items":[],"seen":[]}""",
                        """{"version":"1","items":[],"seen":[]}""",
                    ),
                ) { text -> decodeHomeLayout(text, everyKind) shouldBe DecodedLayout.Reset }
            }
        }

        context("when an item names an unknown kind") {
            it("drops it and loads the rest") {
                val json = stored("""{"kind":"authors","size":"1x1"},{"kind":"clubs","size":"2x1"}""")

                loaded(json).layout.items shouldBe listOf(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne))
            }
        }

        context("when an item has a size its kind doesn't allow") {
            it("drops it and loads the rest") {
                checkAll(Exhaustive.of("""{"kind":"scanner","size":"2x2"}""", """{"kind":"search","size":"3x2"}""", """{"kind":"clubs","size":"4x4"}""")) { bad ->
                    val json = stored("""$bad,{"kind":"stats","size":"1x1"}""")

                    loaded(json).layout.items shouldBe listOf(HomeItem(WidgetKind.Stats, WidgetSize.OneByOne))
                }
            }
        }

        context("when a kind is listed twice") {
            it("keeps the first and drops the second") {
                val json = stored("""{"kind":"clubs","size":"2x1"},{"kind":"clubs","size":"3x1"}""")

                loaded(json).layout.items shouldBe listOf(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne))
            }
        }

        context("when an item holds an option value its kind doesn't know") {
            it("keeps the item and reads the option's default") {
                val json = stored("""{"kind":"requests","size":"2x1","options":{"scope":"household"}}""")

                val item = loaded(json).layout.items.single()

                item.kind shouldBe WidgetKind.Requests
                item.optionValue() shouldBe "mine"
            }
        }

        context("when every item was removed") {
            it("loads an empty layout rather than resetting") {
                loaded(stored(items = "")).layout.items shouldBe emptyList()
            }
        }

        context("when the layout is an ordered list with no cells") {
            // Scenario: home-layout-editing › An ordered layout from before
            it("reads a version 1 layout first-fit in its order and marks it upgraded") {
                val json = stored("""{"kind":"clubs","size":"2x1"},{"kind":"shelves","size":"3x1"},{"kind":"wishlist","size":"1x1"}""")

                val result = loaded(json)

                result.layout.placements shouldBe listOf(
                    Placement(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne), column = 0, row = 0),
                    Placement(HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne), column = 0, row = 1),
                    Placement(HomeItem(WidgetKind.Wishlist, WidgetSize.OneByOne), column = 2, row = 0),
                )
                result.upgraded shouldBe true
            }
        }

        context("when the layout carries each item's cell") {
            // Scenario: home-screen › Blank spaces
            it("reads a version 2 layout's cells as saved and does not mark it upgraded") {
                val json = storedWithCells(
                    """{"kind":"shelves","size":"3x1","column":0,"row":0},{"kind":"stats","size":"2x1","column":0,"row":1},""" +
                        """{"kind":"library","size":"1x1","column":0,"row":2},{"kind":"requests","size":"1x1","column":2,"row":2},""" +
                        """{"kind":"current_read","size":"3x2","column":0,"row":4}""",
                )

                val result = loaded(json)

                result.layout.placements shouldBe GapsPlacements
                result.upgraded shouldBe false
            }

            it("drops an item whose column or row is missing, a string, a boolean, not a whole number or off the grid, and loads the rest") {
                checkAll(
                    Exhaustive.of(
                        """{"kind":"clubs","size":"2x1","column":"1","row":0}""",
                        """{"kind":"clubs","size":"2x1","column":0,"row":1.5}""",
                        """{"kind":"clubs","size":"2x1","column":0}""",
                        """{"kind":"clubs","size":"2x1","column":0,"row":true}""",
                        """{"kind":"clubs","size":"2x1","column":0,"row":100000}""",
                        """{"kind":"clubs","size":"2x1","column":3,"row":0}""",
                        """{"kind":"clubs","size":"2x1","column":0,"row":-1}""",
                    ),
                ) { bad ->
                    val json = storedWithCells("""$bad,{"kind":"stats","size":"1x1","column":1,"row":2}""")

                    loaded(json).layout.placements shouldBe listOf(Placement(HomeItem(WidgetKind.Stats, WidgetSize.OneByOne), column = 1, row = 2))
                }
            }

            it("reads a column or row written with a fraction of zero as that whole number") {
                val json = storedWithCells("""{"kind":"stats","size":"1x1","column":1.0,"row":2.0}""")

                loaded(json).layout.placements shouldBe listOf(Placement(HomeItem(WidgetKind.Stats, WidgetSize.OneByOne), column = 1, row = 2))
            }

            it("drops an item naming an unknown kind and loads the rest") {
                val json = storedWithCells("""{"kind":"authors","size":"1x1","column":0,"row":0},{"kind":"clubs","size":"2x1","column":0,"row":0}""")

                loaded(json).layout.items shouldBe listOf(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne))
            }

            it("drops an item with a size its kind doesn't allow and loads the rest") {
                checkAll(
                    Exhaustive.of(
                        """{"kind":"scanner","size":"2x2","column":0,"row":0}""",
                        """{"kind":"search","size":"3x2","column":0,"row":0}""",
                        """{"kind":"clubs","size":"4x4","column":0,"row":0}""",
                    ),
                ) { bad ->
                    val json = storedWithCells("""$bad,{"kind":"stats","size":"1x1","column":1,"row":0}""")

                    loaded(json).layout.items shouldBe listOf(HomeItem(WidgetKind.Stats, WidgetSize.OneByOne))
                }
            }

            it("keeps the first of a kind listed twice and drops the second") {
                val json = storedWithCells("""{"kind":"clubs","size":"2x1","column":0,"row":0},{"kind":"clubs","size":"3x1","column":0,"row":1}""")

                loaded(json).layout.placements shouldBe listOf(Placement(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne), column = 0, row = 0))
            }

            // Scenario: home-layout-editing › An entry in a taken cell
            it("keeps an item whose cells overlap another's or run past the 3 columns") {
                val json = storedWithCells(
                    """{"kind":"clubs","size":"2x1","column":2,"row":0},""" +
                        """{"kind":"stats","size":"1x1","column":0,"row":0},{"kind":"library","size":"1x1","column":0,"row":0}""",
                )

                loaded(json).layout.placements shouldBe listOf(
                    Placement(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne), column = 2, row = 0),
                    Placement(HomeItem(WidgetKind.Stats, WidgetSize.OneByOne), column = 0, row = 0),
                    Placement(HomeItem(WidgetKind.Library, WidgetSize.OneByOne), column = 0, row = 0),
                )
            }
        }

        context("when a kind is offered that the layout has never seen") {
            // Scenario: home-layout-editing › New widget after an update
            it("leaves the layout as it was and returns the kind as new") {
                val json = stored("""{"kind":"clubs","size":"2x1"}""", seen = """"clubs"""")

                val result = loaded(json, offered = setOf(WidgetKind.Clubs, WidgetKind.Series))

                result.layout.items shouldBe listOf(HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne))
                result.newKinds shouldBe setOf(WidgetKind.Series)
            }

            // Scenario: home-layout-editing › New widget after an update
            it("offers the new kind in Add a Widget") {
                val json = stored("""{"kind":"clubs","size":"2x1"}""", seen = """"clubs"""")

                val layout = loaded(json).layout

                addable(layout, AllAvailable) shouldContain WidgetKind.Series
            }
        }

        context("when a kind the layout has never seen isn't offered") {
            it("returns no new kind") {
                val json = stored("""{"kind":"clubs","size":"2x1"}""", seen = """"clubs"""")

                loaded(json, offered = setOf(WidgetKind.Clubs)).newKinds shouldBe emptySet()
            }
        }
    }

    describe("encoding a layout") {
        it("decodes back to the same layout for any layout") {
            checkAll(seeded(), arbitrary { randomHomeLayout() }) { layout ->
                loaded(encodeHomeLayout(layout)).layout shouldBe layout
            }
        }

        it("decodes a widget back at the same cell for any cell on the grid") {
            checkAll(seeded(), arbitrary { randomPlacement() }) { placement ->
                loaded(encodeHomeLayout(homeLayoutOf(listOf(placement)))).layout.placements shouldBe listOf(placement)
            }
        }

        // Scenario: home-screen › Blank spaces
        it("keeps a layout's empty cells, as the version it writes with each item's column and row") {
            val gaps = homeLayoutOf(GapsPlacements)

            val json = encodeHomeLayout(gaps)

            loaded(json).layout shouldBe gaps
            json shouldContain """"version":2"""
            json shouldContain """"kind":"requests""""
            json shouldContain """"column":2,"row":2"""
        }
    }

    describe("a widget's setting") {
        it("reads Stats as minutes today until another figure is stored") {
            HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne).optionValue() shouldBe "minutes_today"
        }
    }

    describe("the sizes a kind allows") {
        // Scenario: home-widgets › Size picker for Scanner
        it("is 1×1, 2×1 and 3×1 for Search and Scanner") {
            checkAll(Exhaustive.of(WidgetKind.Search, WidgetKind.Scanner)) { kind ->
                kind.sizes shouldBe listOf(WidgetSize.OneByOne, WidgetSize.TwoByOne, WidgetSize.ThreeByOne)
            }
        }

        it("is all five for every other kind") {
            checkAll(Exhaustive.enum<WidgetKind>()) { kind ->
                if (kind != WidgetKind.Search && kind != WidgetKind.Scanner) kind.sizes shouldBe WidgetSize.entries
            }
        }
    }

    describe("what Home shows") {

        context("when every widget is available") {
            // Scenario: home-screen › Blank spaces
            it("shows each widget at its saved cell, in reading order") {
                val savedBackwards = homeLayoutOf(GapsPlacements.reversed())

                visiblePlacements(savedBackwards, AllAvailable) shouldBe GapsPlacements
            }

            // Scenario: home-screen › A widget comes back to a filled cell
            it("shows a widget whose cells an earlier-listed one took at its first gap") {
                val layout = homeLayoutOf(
                    listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Library, WidgetSize.OneByOne, 0, 0)),
                )

                visiblePlacements(layout, AllAvailable) shouldBe
                    listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Library, WidgetSize.OneByOne, 1, 0))
            }

            // Scenario: home-screen › A gap stays empty
            it("leaves the cell beside a 2×1 empty when a later 1×1 sits under it") {
                val layout = homeLayoutOf(
                    listOf(at(WidgetKind.Clubs, WidgetSize.TwoByOne, 0, 0), at(WidgetKind.Wishlist, WidgetSize.OneByOne, 0, 1)),
                )

                visiblePlacements(layout, AllAvailable) shouldBe
                    listOf(at(WidgetKind.Clubs, WidgetSize.TwoByOne, 0, 0), at(WidgetKind.Wishlist, WidgetSize.OneByOne, 0, 1))
            }

            it("shows a widget saved past the 3 columns at its first gap") {
                val layout = homeLayoutOf(
                    listOf(at(WidgetKind.Clubs, WidgetSize.TwoByOne, 2, 0), at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0)),
                )

                visiblePlacements(layout, AllAvailable) shouldBe
                    listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0))
            }
        }

        context("when clubs are turned off") {
            val clubsInTheMiddle = homeLayoutOf(
                listOf(
                    at(WidgetKind.Stats, WidgetSize.TwoByOne, 0, 0),
                    at(WidgetKind.Clubs, WidgetSize.ThreeByOne, 0, 1),
                    at(WidgetKind.Shelves, WidgetSize.ThreeByOne, 0, 2),
                ),
            )
            val ClubsOff = AllAvailable.copy(clubsDisabled = true)

            // Scenario: home-widgets › Clubs turned off
            it("leaves a hidden widget's cells empty, while the saved layout keeps it at its size and cell") {
                visiblePlacements(clubsInTheMiddle, ClubsOff) shouldBe listOf(
                    at(WidgetKind.Stats, WidgetSize.TwoByOne, 0, 0),
                    at(WidgetKind.Shelves, WidgetSize.ThreeByOne, 0, 2),
                )
                clubsInTheMiddle.placements[1] shouldBe at(WidgetKind.Clubs, WidgetSize.ThreeByOne, 0, 1)
            }

            // Scenario: home-widgets › Clubs turned back on
            it("shows Clubs again at its saved size and cell once they are back") {
                visiblePlacements(clubsInTheMiddle, AllAvailable)[1] shouldBe at(WidgetKind.Clubs, WidgetSize.ThreeByOne, 0, 1)
            }

            // Scenario: home-widgets › Clubs turned back on
            it("shows Clubs at its first gap when another widget took its cells while it was off") {
                val taken = homeLayoutOf(
                    listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Clubs, WidgetSize.TwoByOne, 0, 0)),
                )

                visiblePlacements(taken, AllAvailable) shouldBe
                    listOf(at(WidgetKind.Stats, WidgetSize.OneByOne, 0, 0), at(WidgetKind.Clubs, WidgetSize.TwoByOne, 1, 0))
            }

            it("doesn't offer Clubs in Add a Widget") {
                val layout = loaded(stored(items = "")).layout

                addable(layout, AllAvailable.copy(clubsDisabled = true)) shouldNotContain WidgetKind.Clubs
            }
        }

        context("when the device has no camera") {
            val scannerOnHome = stored("""{"kind":"scanner","size":"1x1"}""")
            val noCamera = AllAvailable.copy(hasCamera = false)

            it("hides Scanner from Home") {
                visiblePlacements(loaded(scannerOnHome).layout, noCamera) shouldBe emptyList()
            }

            it("doesn't offer Scanner in Add a Widget") {
                addable(loaded(stored(items = "")).layout, noCamera) shouldNotContain WidgetKind.Scanner
            }
        }
    }

    describe("Add a Widget") {
        // Scenario: home-widgets › No duplicates
        it("never lists a kind already on Home") {
            checkAll(seeded(), arbitrary { randomHomeLayout() }, arbitrary { randomAvailabilityContext() }) { layout, context ->
                addable(layout, context).filter { kind -> layout.items.any { it.kind == kind } } shouldBe emptyList()
            }
        }

        it("lists every available kind that isn't on Home, removed ones included") {
            checkAll(seeded(), arbitrary { randomHomeLayout() }, arbitrary { randomAvailabilityContext() }) { layout, context ->
                val listed = addable(layout, context).toSet()
                val placed = layout.items.map { it.kind }.toSet()

                (listed + placed).containsAll(WidgetKind.entries.filter { available(it, context) }) shouldBe true
            }
        }
    }

    describe("the Starting Set") {

        context("when everything is available") {
            // Scenario: home-widgets › First launch
            it("is Current Read 3×2, Clubs 2×1, Requests 1×1, Wishlist 1×1, Stats 2×1 and Shelves 3×1") {
                startingSet(AllAvailable).items shouldBe listOf(
                    HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
                    HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
                    HomeItem(WidgetKind.Requests, WidgetSize.OneByOne),
                    HomeItem(WidgetKind.Wishlist, WidgetSize.OneByOne),
                    HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne),
                    HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne),
                )
            }

            // Scenario: home-widgets › First launch
            it("sits at the cells the A2 comp draws it at") {
                startingSet(AllAvailable).placements.map { Triple(it.item.kind, it.column, it.row) } shouldBe listOf(
                    Triple(WidgetKind.CurrentRead, 0, 0),
                    Triple(WidgetKind.Clubs, 0, 2),
                    Triple(WidgetKind.Requests, 2, 2),
                    Triple(WidgetKind.Wishlist, 0, 3),
                    Triple(WidgetKind.Stats, 1, 3),
                    Triple(WidgetKind.Shelves, 0, 4),
                )
            }

            // Scenario: home-widgets › First launch
            it("leaves Library, Series, Search and Scanner waiting in Add a Widget, with no new kind") {
                val layout = startingSet(AllAvailable)

                addable(layout, AllAvailable) shouldBe
                    listOf(WidgetKind.Library, WidgetKind.Series, WidgetKind.Search, WidgetKind.Scanner)
                loaded(encodeHomeLayout(layout)).newKinds shouldBe emptySet()
            }
        }

        context("when book requests are off") {
            val noRequests = AllAvailable.copy(bookRequests = false)

            // Scenario: home-widgets › Requests off
            it("has no Requests widget") {
                visiblePlacements(startingSet(noRequests), noRequests).map { it.item.kind } shouldNotContain WidgetKind.Requests
                startingSet(noRequests).items.map { it.kind } shouldNotContain WidgetKind.Requests
            }

            // Scenario: home-widgets › Requests off
            it("doesn't offer Requests in Add a Widget") {
                addable(startingSet(noRequests), noRequests) shouldNotContain WidgetKind.Requests
            }

            it("waits in Add a Widget as a new kind once book requests come on") {
                val saved = encodeHomeLayout(startingSet(noRequests))

                loaded(saved).newKinds shouldBe setOf(WidgetKind.Requests)
                addable(loaded(saved).layout, AllAvailable) shouldContain WidgetKind.Requests
            }
        }

        context("when clubs are off") {
            it("has no Clubs widget") {
                startingSet(AllAvailable.copy(clubsDisabled = true)).items.map { it.kind } shouldNotContain WidgetKind.Clubs
            }

            it("packs the widgets that are left, so no cell is held back for Clubs") {
                startingSet(AllAvailable.copy(clubsDisabled = true)).placements.map { Triple(it.item.kind, it.column, it.row) } shouldBe listOf(
                    Triple(WidgetKind.CurrentRead, 0, 0),
                    Triple(WidgetKind.Requests, 0, 2),
                    Triple(WidgetKind.Wishlist, 1, 2),
                    Triple(WidgetKind.Stats, 0, 3),
                    Triple(WidgetKind.Shelves, 0, 4),
                )
            }
        }
    }
})
