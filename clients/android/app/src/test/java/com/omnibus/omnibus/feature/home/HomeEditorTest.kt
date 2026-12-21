package com.omnibus.omnibus.feature.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

private fun item(kind: WidgetKind, size: WidgetSize = WidgetSize.OneByOne, options: Map<String, String> = emptyMap()) =
    HomeItem(kind, size, options)

private fun layout(vararg items: HomeItem, seen: Set<WidgetKind> = emptySet(), lastSizes: Map<WidgetKind, WidgetSize> = emptyMap()) =
    HomeLayout(items.toList(), seen, lastSizes)

private fun HomeLayout.kinds() = items.map { it.kind }

class HomeEditorTest : DescribeSpec({

    describe("removing a widget") {
        // Scenario: home-layout-editing › Remove and restore
        it("takes it off Home and remembers the size it had") {
            val before = layout(item(WidgetKind.Clubs, WidgetSize.TwoByOne), item(WidgetKind.Stats, WidgetSize.TwoByOne), item(WidgetKind.Shelves))

            val after = before.remove(WidgetKind.Stats)

            after.kinds() shouldBe listOf(WidgetKind.Clubs, WidgetKind.Shelves)
            after.lastSizes shouldBe mapOf(WidgetKind.Stats to WidgetSize.TwoByOne)
        }

        it("leaves the layout alone for a widget that isn't on it") {
            val before = layout(item(WidgetKind.Clubs))

            before.remove(WidgetKind.Stats) shouldBe before
        }
    }

    describe("resizing a widget") {
        // Scenario: home-layout-editing › Resize
        it("changes its size and keeps its place and options") {
            val before = layout(
                item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
                item(WidgetKind.Library, WidgetSize.TwoByOne, mapOf("sort" to "title")),
            )

            val after = before.resize(WidgetKind.Library, WidgetSize.ThreeByOne)

            after.items shouldBe listOf(item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo), item(WidgetKind.Library, WidgetSize.ThreeByOne, mapOf("sort" to "title")))
        }

        it("ignores a size the widget doesn't allow") {
            val before = layout(item(WidgetKind.Scanner, WidgetSize.OneByOne))

            before.resize(WidgetKind.Scanner, WidgetSize.TwoByTwo) shouldBe before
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
        it("puts it last at the size picked, marks it seen and forgets its last size") {
            val before = layout(item(WidgetKind.Clubs), seen = setOf(WidgetKind.Clubs), lastSizes = mapOf(WidgetKind.Series to WidgetSize.ThreeByOne))

            val after = before.add(WidgetKind.Series, WidgetSize.TwoByOne)

            after.items shouldBe listOf(item(WidgetKind.Clubs), item(WidgetKind.Series, WidgetSize.TwoByOne))
            after.seen shouldBe setOf(WidgetKind.Clubs, WidgetKind.Series)
            after.lastSizes shouldBe emptyMap()
        }

        // Scenario: home-widgets › No duplicates
        it("ignores a widget that is already on Home") {
            val before = layout(item(WidgetKind.Clubs))

            before.add(WidgetKind.Clubs, WidgetSize.TwoByOne) shouldBe before
        }

        it("ignores a size the widget doesn't allow") {
            val before = layout(item(WidgetKind.Clubs))

            before.add(WidgetKind.Search, WidgetSize.ThreeByTwo) shouldBe before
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
        val clubs = item(WidgetKind.Clubs)
        val stats = item(WidgetKind.Stats)
        val hero = item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo)

        // Scenario: home-layout-editing › Move the hero down
        it("puts it at the index, so the widgets around it keep their order") {
            layout(hero, clubs, stats).move(WidgetKind.CurrentRead, toIndex = 1).items shouldBe listOf(clubs, hero, stats)
        }

        it("moves a widget up as well as down") {
            layout(hero, clubs, stats).move(WidgetKind.Stats, toIndex = 0).items shouldBe listOf(stats, hero, clubs)
        }

        it("clamps an index past either end") {
            layout(hero, clubs, stats).move(WidgetKind.CurrentRead, toIndex = 99).items shouldBe listOf(clubs, stats, hero)
            layout(hero, clubs, stats).move(WidgetKind.Stats, toIndex = -4).items shouldBe listOf(stats, hero, clubs)
        }
    }

    describe("marking kinds as seen") {
        it("adds them to the kinds the layout has met") {
            layout(seen = setOf(WidgetKind.Clubs)).markSeen(setOf(WidgetKind.Series)).seen shouldBe setOf(WidgetKind.Clubs, WidgetKind.Series)
        }
    }

    describe("where a drag lands") {
        val rects = listOf(Rect(0f, 0f, 100f, 100f), Rect(112f, 0f, 212f, 100f), Rect(0f, 112f, 212f, 212f))

        it("is the widget under the finger") {
            dropIndex(rects, Offset(150f, 50f)) shouldBe 1
            dropIndex(rects, Offset(10f, 150f)) shouldBe 2
        }

        it("is the nearest widget when the finger is in a gap") {
            dropIndex(rects, Offset(106f, 50f)) shouldBe 0
            dropIndex(rects, Offset(108f, 50f)) shouldBe 1
        }

        it("is the first slot when there are no widgets") {
            dropIndex(emptyList(), Offset(5f, 5f)) shouldBe 0
        }

        context("when Home shows two pages side by side") {
            // Scenario: home-layout-editing › Drag across to the other screen
            it("moves a widget dropped on the other page later in the order") {
                val items = listOf(
                    item(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
                    item(WidgetKind.Clubs, WidgetSize.TwoByOne),
                    item(WidgetKind.Requests),
                    item(WidgetKind.Wishlist),
                    item(WidgetKind.Stats, WidgetSize.TwoByOne),
                    item(WidgetKind.Shelves, WidgetSize.ThreeByTwo),
                    item(WidgetKind.Library, WidgetSize.ThreeByOne),
                )
                val spreads = homeArrangement(width = 851.dp, height = 560.dp, items = items)
                val shelves = spreads.itemRects(items)[5]

                val target = dropIndex(spreads.itemRects(items), shelves.center)
                val moved = layout(*items.toTypedArray()).move(WidgetKind.CurrentRead, target)

                target shouldBe 5
                moved.kinds().indexOf(WidgetKind.CurrentRead) shouldBe 5
            }
        }
    }

    describe("taking the widget under a lifted one") {
        val requests = item(WidgetKind.Requests)
        val clubs = item(WidgetKind.Clubs, WidgetSize.TwoByOne)

        fun rectsFor(order: List<HomeItem>) = homeArrangement(width = 412.dp, height = 800.dp, items = order).itemRects(order)

        fun dropOf(lifted: HomeItem, order: List<HomeItem>, finger: Offset) = dropTarget(lifted, order, finger, rectsFor(order), ::rectsFor)

        context("when the phone is 412dp wide") {
            context("when a 1x1 sits before a 2x1") {
                val clubsBox = rectsFor(listOf(requests, clubs))[1]
                val cell = rectsFor(listOf(requests, clubs))[0].width

                context("when the finger is in the left part of the 2x1") {
                    it("leaves the 1x1 where it is") {
                        dropOf(requests, listOf(requests, clubs), Offset(clubsBox.left + 10f, clubsBox.center.y)) shouldBe null
                    }
                }

                context("when the finger is at the right end of the 2x1") {
                    it("moves the 1x1 to the 2x1's place") {
                        dropOf(requests, listOf(requests, clubs), Offset(clubsBox.right - 20f, clubsBox.center.y)) shouldBe 1
                    }
                }

                context("when the finger is in the middle column, nearer its right edge") {
                    val finger = Offset(clubsBox.left + cell / 2 + 20f, clubsBox.center.y)

                    it("moves the 1x1 past the 2x1") {
                        dropOf(requests, listOf(requests, clubs), finger) shouldBe 1
                    }

                    context("when the 1x1 has already moved past the 2x1") {
                        it("leaves it where it is, so the two don't swap back and forth") {
                            dropOf(requests, listOf(clubs, requests), finger) shouldBe null
                        }
                    }
                }
            }

            context("when a 3x1 sits after three 1x1s") {
                val wishlist = item(WidgetKind.Wishlist)
                val stats = item(WidgetKind.Stats)
                val shelves = item(WidgetKind.Shelves, WidgetSize.ThreeByOne)
                val order = listOf(requests, wishlist, stats, shelves)

                context("when the finger is over the second 1x1") {
                    it("moves the 3x1 up to the first place, though taking the second's would leave it on its own row") {
                        dropOf(shelves, order, rectsFor(order)[1].center) shouldBe 0
                    }
                }
            }

            context("when a 2x1 sits before a 1x1 and a 3x1") {
                val shelves = item(WidgetKind.Shelves, WidgetSize.ThreeByOne)
                val order = listOf(clubs, requests, shelves)

                context("when the 2x1 is dropped on the centre of the 3x1") {
                    it("leaves the 2x1 where it is, since after the 3x1 it would fill the same cells beside the 1x1") {
                        dropOf(clubs, order, rectsFor(order)[2].center) shouldBe null
                    }
                }
            }
        }
    }
})
