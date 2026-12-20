package com.omnibus.omnibus.feature.shell

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.feature.bookdetail.ui.BookDetailRoute
import com.omnibus.omnibus.feature.series.SeriesDetailsRoute
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomOf
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

private data class Pushed(val id: Int) : NavKey

private fun randomPushed() = Pushed(randomInt())

private fun rootStacks(): Map<ShellTab, MutableList<NavKey>> = ShellTab.entries.associateWith { mutableStateListOf(it.root) }

private fun barTab(): ShellTab = randomOf(ShellTab.Bar)

private fun tabOtherThan(tab: ShellTab): ShellTab = randomOf(ShellTab.Bar - tab)

class ShellNavigatorTest : DescribeSpec({

    fun sut(
        stacks: Map<ShellTab, MutableList<NavKey>> = rootStacks(),
        selected: ShellTab = barTab(),
        bar: List<ShellTab> = ShellTab.Bar,
    ) = ShellNavigator(stacks, mutableStateOf(selected), bar)

    describe("selecting a tab") {
        it("switches to the tapped tab") {
            val tab = barTab()
            val navigator = sut(selected = tabOtherThan(tab))

            navigator.select(tab)

            navigator.selected shouldBe tab
        }

        it("keeps each tab's own history across a switch") {
            val stacks = rootStacks()
            val first = barTab()
            val second = tabOtherThan(first)
            val pushed = randomPushed()
            val navigator = sut(stacks, first)
            navigator.navigateTo(pushed)

            navigator.select(second)
            navigator.navigateTo(randomPushed())
            navigator.select(first)

            stacks.getValue(first).toList() shouldBe listOf(first.root, pushed)
        }

        it("#351 TC-17: switching tabs counts no re-selection") {
            val tab = barTab()
            val navigator = sut(selected = tab)

            navigator.select(tabOtherThan(tab))

            ShellTab.entries.map { navigator.reselections(it) } shouldBe ShellTab.entries.map { 0 }
        }

        context("when the tab is already selected") {
            it("pops it to its root") {
                val stacks = rootStacks()
                val tab = barTab()
                val navigator = sut(stacks, tab)
                navigator.navigateTo(randomPushed())
                navigator.navigateTo(randomPushed())

                navigator.select(tab)

                stacks.getValue(tab).toList() shouldBe listOf(tab.root)
            }

            it("#351 TC-17: counts each re-selection") {
                val tab = barTab()
                val navigator = sut(selected = tab)
                val before = navigator.reselections(tab)

                navigator.select(tab)
                val once = navigator.reselections(tab)
                navigator.select(tab)

                listOf(before, once, navigator.reselections(tab)) shouldBe listOf(0, 1, 2)
            }
        }
    }

    describe("opening a tab at its root") {
        it("selects it with nothing pushed on it, so a hand-off from Home lands on its root") {
            val stacks = rootStacks()
            val navigator = sut(stacks, ShellTab.Home)
            navigator.navigateTo(randomPushed(), ShellTab.Library)
            navigator.navigateTo(randomPushed(), ShellTab.Library)

            navigator.openAtRoot(ShellTab.Library)

            listOf(navigator.selected, stacks.getValue(ShellTab.Library).toList()) shouldBe listOf(ShellTab.Library, listOf(ShellTab.Library.root))
        }

        it("counts no re-selection, which would clear the tab's query") {
            val navigator = sut(selected = ShellTab.Search)

            navigator.openAtRoot(ShellTab.Search)

            navigator.reselections(ShellTab.Search) shouldBe 0
        }
    }

    describe("pushing a destination") {
        it("ignores a destination already on top, so a double tap stacks nothing") {
            val stacks = rootStacks()
            val tab = barTab()
            val pushed = randomPushed()
            val navigator = sut(stacks, tab)

            navigator.navigateTo(pushed)
            navigator.navigateTo(pushed)

            stacks.getValue(tab).toList() shouldBe listOf(tab.root, pushed)
        }

        it("lands on the tab that asked, whichever tab is selected by then") {
            val stacks = rootStacks()
            val asking = barTab()
            val selected = tabOtherThan(asking)
            val pushed = randomPushed()
            val navigator = sut(stacks, selected)

            navigator.navigateTo(pushed, asking)

            listOf(stacks.getValue(asking).toList(), stacks.getValue(selected).toList()) shouldBe
                listOf(listOf(asking.root, pushed), listOf(selected.root))
        }
    }

    describe("opening a book from the scanner") {

        context("when the Library tab is selected") {

            it("#317 TC-38: opens the book on top of the Library stack") {
                val stacks = rootStacks()
                val uuid = randomString()
                val navigator = sut(stacks, ShellTab.Library)

                navigator.openScannedBook(uuid)

                stacks.getValue(ShellTab.Library).toList() shouldBe listOf(ShellTab.Library.root, BookDetailRoute(uuid))
            }

            it("#317 TC-38: opening it twice pushes it once") {
                val stacks = rootStacks()
                val uuid = randomString()
                val navigator = sut(stacks, ShellTab.Library)

                navigator.openScannedBook(uuid)
                navigator.openScannedBook(uuid)

                stacks.getValue(ShellTab.Library).toList() shouldBe listOf(ShellTab.Library.root, BookDetailRoute(uuid))
            }

            it("#317 TC-38: one back returns to the Library root") {
                val stacks = rootStacks()
                val navigator = sut(stacks, ShellTab.Library)
                val uuid = randomString()
                navigator.openScannedBook(uuid)
                navigator.openScannedBook(uuid)

                navigator.back()

                stacks.getValue(ShellTab.Library).toList() shouldBe listOf(ShellTab.Library.root)
            }
        }

        context("when another tab is selected") {

            it("#317 TC-38: selects Library and opens the book on it") {
                val stacks = rootStacks()
                val uuid = randomString()
                val navigator = sut(stacks, tabOtherThan(ShellTab.Library))

                navigator.openScannedBook(uuid)

                navigator.selected shouldBe ShellTab.Library
                stacks.getValue(ShellTab.Library).toList() shouldBe listOf(ShellTab.Library.root, BookDetailRoute(uuid))
            }
        }
    }

    describe("opening a destination that may already be underneath") {
        it("goes back to it when it is just below the top") {
            val stacks = rootStacks()
            val tab = barTab()
            val below = randomPushed()
            val navigator = sut(stacks, tab)
            navigator.navigateTo(below)
            navigator.navigateTo(Pushed(below.id + 1))

            navigator.openOrPop(below, tab)

            stacks.getValue(tab).toList() shouldBe listOf(tab.root, below)
        }

        it("goes back on the tab that asked, whichever tab is selected by then") {
            val stacks = rootStacks()
            val asking = barTab()
            val below = randomPushed()
            val navigator = sut(stacks, tabOtherThan(asking))
            navigator.navigateTo(below, asking)
            navigator.navigateTo(Pushed(below.id + 1), asking)

            navigator.openOrPop(below, asking)

            stacks.getValue(asking).toList() shouldBe listOf(asking.root, below)
        }

        it("pushes it when it is not just below the top") {
            val stacks = rootStacks()
            val tab = barTab()
            val top = randomPushed()
            val wanted = Pushed(top.id + 1)
            val navigator = sut(stacks, tab)
            navigator.navigateTo(top)

            navigator.openOrPop(wanted, tab)

            stacks.getValue(tab).toList() shouldBe listOf(tab.root, top, wanted)
        }
    }

    describe("finding the tab a destination belongs to") {
        it("is the selected tab when both tabs have it on top") {
            val stacks = rootStacks()
            val selected = barTab()
            val other = tabOtherThan(selected)
            val shared = randomPushed()
            val navigator = sut(stacks, selected)
            navigator.navigateTo(shared, selected)
            navigator.navigateTo(shared, other)

            navigator.ownerOf(shared) shouldBe selected
        }

        it("is the other tab when only it has the destination on top, as it fades out") {
            val stacks = rootStacks()
            val selected = barTab()
            val other = tabOtherThan(selected)
            val pushed = randomPushed()
            val navigator = sut(stacks, selected)
            navigator.navigateTo(pushed, other)

            navigator.ownerOf(pushed) shouldBe other
        }

        it("is a tab in the bar, never a tab that only keeps its stack off the bar") {
            val stacks = rootStacks()
            val navigator = sut(stacks, selected = ShellTab.Library)
            navigator.navigateTo(StatsRoot, ShellTab.You)

            navigator.ownerOf(StatsRoot) shouldBe ShellTab.You
        }

        it("is the selected tab when no tab has the destination on top") {
            val selected = barTab()

            sut(selected = selected).ownerOf(randomPushed()) shouldBe selected
        }
    }

    describe("the flattened back stack") {
        it("ends with the selected tab's stack") {
            val tab = barTab()
            val pushed = randomPushed()
            val navigator = sut(selected = tab)

            navigator.navigateTo(pushed)

            navigator.backStack.takeLast(2) shouldBe listOf(tab.root, pushed)
        }

        it("contains every bar tab's entries so their state is kept") {
            val pushed = randomPushed()
            val navigator = sut()
            navigator.navigateTo(pushed)

            navigator.select(tabOtherThan(navigator.selected))

            navigator.backStack.toSet() shouldBe ShellTab.Bar.map { it.root }.toSet() + pushed
        }

        context("when a tab is off the bar") {
            it("holds nothing of that tab's own stack") {
                sut().backStack shouldNotContain StatsRoot
            }

            it("holds Stats once when it is pushed onto Home's stack") {
                val navigator = sut(selected = ShellTab.Home)
                navigator.navigateTo(StatsRoot)

                navigator.backStack.count { it == StatsRoot } shouldBe 1
                navigator.backStack.last() shouldBe StatsRoot
            }
        }

        context("when the bar changes so the tab that holds Stats leaves it") {
            it("still holds Stats once, from its own stack") {
                val stacks = rootStacks()
                sut(stacks, selected = ShellTab.Home).navigateTo(StatsRoot)

                val navigator = sut(stacks, selected = ShellTab.You, bar = ShellTab.LibraryFirstBar)

                navigator.backStack.count { it == StatsRoot } shouldBe 1
            }
        }
    }

    describe("going back") {
        context("when the selected tab has history") {
            it("pops the top destination") {
                val stacks = rootStacks()
                val tab = barTab()
                val navigator = sut(stacks, tab)
                navigator.navigateTo(randomPushed())

                navigator.back() shouldBe true

                stacks.getValue(tab).toList() shouldBe listOf(tab.root)
            }
        }

        context("when the asking tab is not the selected one") {
            it("pops that tab's top destination") {
                val stacks = rootStacks()
                val asking = barTab()
                val navigator = sut(stacks, tabOtherThan(asking))
                navigator.navigateTo(randomPushed(), asking)

                navigator.back(asking) shouldBe true

                stacks.getValue(asking).toList() shouldBe listOf(asking.root)
            }
        }

        context("when at the root of another tab") {
            it("returns to Home") {
                val navigator = sut(selected = tabOtherThan(ShellTab.Home))

                navigator.back() shouldBe true

                navigator.selected shouldBe ShellTab.Home
            }

            it("returns to Library when Library comes first in the bar") {
                val navigator = sut(selected = ShellTab.You, bar = ShellTab.LibraryFirstBar)

                navigator.back() shouldBe true

                navigator.selected shouldBe ShellTab.Library
            }
        }

        context("when at the start tab's root") {
            it("reports nowhere to go") {
                sut(selected = ShellTab.Home).back() shouldBe false
            }
        }
    }

    describe("opening a series page") {

        it("#349 TC-2: lands on the tab that opened it") {
            val stacks = rootStacks()
            val asking = barTab()
            val route = SeriesDetailsRoute(randomLong(), randomString())
            val navigator = sut(stacks, tabOtherThan(asking))

            navigator.navigateTo(route, asking)

            stacks.getValue(asking).toList() shouldBe listOf(asking.root, route)
        }

        it("#349 TC-2: leaves the other tabs' stacks alone") {
            val stacks = rootStacks()
            val asking = barTab()
            val navigator = sut(stacks, tabOtherThan(asking))

            navigator.navigateTo(SeriesDetailsRoute(randomLong(), randomString()), asking)

            ShellTab.entries.filter { it != asking }.map { stacks.getValue(it).toList() } shouldBe
                ShellTab.entries.filter { it != asking }.map { listOf(it.root) }
        }

        it("#349 TC-2: a double tap pushes nothing") {
            val stacks = rootStacks()
            val tab = barTab()
            val id = randomLong()
            val name = randomString()
            val navigator = sut(stacks, tab)

            navigator.navigateTo(SeriesDetailsRoute(id, name), tab)
            navigator.navigateTo(SeriesDetailsRoute(id, name), tab)

            stacks.getValue(tab).toList() shouldBe listOf(tab.root, SeriesDetailsRoute(id, name))
            stacks.getValue(tab).size shouldBe 2
        }

        context("when Book Details is on top of the series page") {

            it("#349 TC-2: pushes another series page for the same series") {
                val stacks = rootStacks()
                val tab = barTab()
                val id = randomLong()
                val name = randomString()
                val navigator = sut(stacks, tab)
                navigator.navigateTo(SeriesDetailsRoute(id, name), tab)
                navigator.navigateTo(BookDetailRoute(randomString()), tab)

                navigator.navigateTo(SeriesDetailsRoute(id, name), tab)

                stacks.getValue(tab).size shouldBe 4
                stacks.getValue(tab).last() shouldBe SeriesDetailsRoute(id, name)
            }

            it("#349 TC-2: gives the repeated page its own instance") {
                val stacks = rootStacks()
                val tab = barTab()
                val id = randomLong()
                val name = randomString()
                val navigator = sut(stacks, tab)
                navigator.navigateTo(SeriesDetailsRoute(id, name), tab)
                navigator.navigateTo(BookDetailRoute(randomString()), tab)

                navigator.navigateTo(SeriesDetailsRoute(id, name), tab)

                val pages = stacks.getValue(tab).filterIsInstance<SeriesDetailsRoute>()
                pages.size shouldBe 2
                pages[0].instance shouldNotBe pages[1].instance
            }

            it("#349 TC-2: one back returns to Book Details") {
                val stacks = rootStacks()
                val tab = barTab()
                val id = randomLong()
                val name = randomString()
                val book = BookDetailRoute(randomString())
                val navigator = sut(stacks, tab)
                navigator.navigateTo(SeriesDetailsRoute(id, name), tab)
                navigator.navigateTo(book, tab)
                navigator.navigateTo(SeriesDetailsRoute(id, name), tab)

                navigator.back(tab)

                stacks.getValue(tab).last() shouldBe book
            }
        }
    }
})
