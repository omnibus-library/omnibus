package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.auth.TestAuthRepository
import com.omnibus.omnibus.data.auth.randomCurrentUser
import com.omnibus.omnibus.data.clubs.ClubsError
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.clubs.TestClubsRepository
import com.omnibus.omnibus.data.home.AllAvailable
import com.omnibus.omnibus.data.home.DecodedLayout
import com.omnibus.omnibus.data.home.GapsBeforePlacements
import com.omnibus.omnibus.data.home.GapsPlacements
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.TestDeviceCamera
import com.omnibus.omnibus.data.home.TestHomeWidgetsRepository
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetResult
import com.omnibus.omnibus.data.library.BookAvailability
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.library.TestBookAvailability
import com.omnibus.omnibus.data.library.about
import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.data.library.randomResumePoint
import com.omnibus.omnibus.data.library.withRecord
import com.omnibus.omnibus.data.requests.toRequestViewer
import com.omnibus.omnibus.data.stats.randomReadingActivity
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.feature.library.ResumeTarget
import com.omnibus.omnibus.feature.library.cardId
import com.omnibus.omnibus.testing.TestTimeSource
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.decodeHomeLayout
import com.omnibus.omnibus.data.home.encodeHomeLayout
import com.omnibus.omnibus.data.home.homeLayoutOf
import com.omnibus.omnibus.data.home.local.TestHomePreferencesStore
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.data.home.startingSet
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

private fun authAs(bookRequests: Boolean) = TestAuthRepository().apply {
    currentUserState.value = randomCurrentUser().copy(bookRequests = bookRequests)
}

private fun HomeViewModel.kinds(): List<WidgetKind> = uiState.value.items.map { it.kind }

private fun savedLayout(store: TestHomePreferencesStore): HomeLayout =
    decodeHomeLayout(store.saves.single(), WidgetKind.entries.toSet()).shouldBeInstanceOf<DecodedLayout.Loaded>().layout

private fun layoutWith(vararg kinds: WidgetKind) = HomeLayout(
    placements = pack(kinds.map { HomeItem(it, WidgetSize.OneByOne) }),
    seen = WidgetKind.entries.toSet(),
    lastSizes = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest : DescribeSpec({

    val scheduler = TestCoroutineScheduler()

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher(scheduler)) }
    afterSpec { Dispatchers.resetMain() }

    fun sut(
        store: TestHomePreferencesStore = TestHomePreferencesStore(),
        auth: TestAuthRepository = TestAuthRepository(),
        camera: TestDeviceCamera = TestDeviceCamera(),
        widgets: TestHomeWidgetsRepository = TestHomeWidgetsRepository(),
        availability: BookAvailability = TestBookAvailability(),
        clubs: TestClubsRepository = TestClubsRepository(),
    ) = HomeViewModel(store, auth, camera, widgets, availability, TestTimeSource(), clubs)

    // A first launch waits for what it can't tell, so a test of one says that clubs answered.
    fun clubsKnown() = TestClubsRepository(ClubsResult.Success(emptyList()))

    describe("the widgets Home shows") {

        context("when the device has no saved layout") {
            // Scenario: home-screen › Signing in lands on Home
            it("is the Starting Set in order, saved to the device") {
                val store = TestHomePreferencesStore()

                val vm = sut(store, authAs(bookRequests = true), clubs = clubsKnown())

                vm.uiState.value.items shouldBe startingSet(AllAvailable).items
                savedLayout(store) shouldBe startingSet(AllAvailable)
            }

            it("shows no reset notice") {
                sut(auth = authAs(bookRequests = true), clubs = clubsKnown()).uiState.value.resetNotice shouldBe false
            }

            context("when the server has book requests off") {
                // Scenario: home-widgets › Requests off
                it("leaves Requests out of what is shown and what is saved") {
                    val store = TestHomePreferencesStore()

                    val vm = sut(store, authAs(bookRequests = false), clubs = clubsKnown())

                    vm.kinds() shouldNotContain WidgetKind.Requests
                    savedLayout(store).items.map { it.kind } shouldNotContain WidgetKind.Requests
                }
            }

            context("when the session isn't known yet") {
                it("waits for it, so a reader with book requests on gets Requests") {
                    val store = TestHomePreferencesStore()
                    val auth = TestAuthRepository()
                    val vm = sut(store, auth, clubs = clubsKnown())

                    auth.currentUserState.value = randomCurrentUser().copy(bookRequests = true)

                    vm.kinds() shouldBe startingSet(AllAvailable).items.map { it.kind }
                }

                it("gives up after a few seconds and starts without Requests") {
                    val store = TestHomePreferencesStore()
                    val vm = sut(store, TestAuthRepository())

                    scheduler.advanceTimeBy(10.seconds)
                    scheduler.runCurrent()

                    vm.kinds() shouldNotContain WidgetKind.Requests
                    vm.kinds().isNotEmpty() shouldBe true
                }
            }
        }

        context("when the device has a saved layout") {
            it("is its widgets in the saved order") {
                val saved = layoutWith(WidgetKind.Stats, WidgetKind.Library, WidgetKind.CurrentRead)
                val store = TestHomePreferencesStore(encodeHomeLayout(saved))

                sut(store, authAs(bookRequests = true)).uiState.value.items shouldBe saved.items
            }

            // Scenario: home-screen › Blank spaces
            it("is each widget at its saved cell, in reading order, and its items in that order") {
                val store = TestHomePreferencesStore(encodeHomeLayout(homeLayoutOf(GapsPlacements.reversed())))

                val state = sut(store, authAs(bookRequests = true)).uiState.value

                state.placements shouldBe GapsPlacements
                state.items shouldBe GapsPlacements.map { it.item }
            }

            it("saves nothing") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats)))

                sut(store, authAs(bookRequests = true))

                store.saves shouldBe emptyList()
            }
        }

        context("when the saved layout is an ordered list with no cells") {
            // Scenario: home-layout-editing › An ordered layout from before
            it("a version 1 layout shows as before and is saved back with its cells") {
                val before = """{"version":1,"items":[{"kind":"clubs","size":"2x1"},{"kind":"shelves","size":"3x1"},{"kind":"wishlist","size":"1x1"}],"seen":[],"last_sizes":{}}"""
                val store = TestHomePreferencesStore(before)

                val vm = sut(store, authAs(bookRequests = true), clubs = clubsKnown())

                vm.kinds() shouldBe listOf(WidgetKind.Clubs, WidgetKind.Wishlist, WidgetKind.Shelves)
                savedLayout(store).placements.map { Triple(it.item.kind, it.column, it.row) } shouldBe
                    listOf(Triple(WidgetKind.Clubs, 0, 0), Triple(WidgetKind.Shelves, 0, 1), Triple(WidgetKind.Wishlist, 2, 0))
                store.saves.single() shouldContain """"version":2"""
            }

            it("is not saved again by a second view model over what it saved") {
                val before = """{"version":1,"items":[{"kind":"clubs","size":"2x1"}],"seen":[],"last_sizes":{}}"""
                val store = TestHomePreferencesStore(before)
                sut(store, authAs(bookRequests = true), clubs = clubsKnown())

                sut(store, authAs(bookRequests = true), clubs = clubsKnown())

                store.saves.size shouldBe 1
            }
        }

        context("when the server has book requests off and the saved layout holds Requests") {
            // Scenario: home-widgets › Requests off
            it("hides Requests and keeps it in the saved layout") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats, WidgetKind.Requests)))

                val vm = sut(store, authAs(bookRequests = false))

                vm.kinds() shouldBe listOf(WidgetKind.Stats)
                store.saves shouldBe emptyList()
            }
        }

        context("when the device has no camera and the saved layout holds Scanner") {
            it("hides Scanner") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats, WidgetKind.Scanner)))

                val vm = sut(store, authAs(bookRequests = true), TestDeviceCamera(hasCamera = false))

                vm.kinds() shouldBe listOf(WidgetKind.Stats)
            }
        }
    }

    describe("clubs being turned off") {
        val withClubs = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats, WidgetKind.Clubs, WidgetKind.Shelves)))

        context("when the server says an admin turned clubs off") {
            // Scenario: home-widgets › Clubs turned off
            it("drops Clubs from what is shown but not from the saved layout") {
                val vm = sut(withClubs, authAs(true), clubs = TestClubsRepository(ClubsResult.Disabled))

                vm.kinds() shouldBe listOf(WidgetKind.Stats, WidgetKind.Shelves)
                withClubs.saves shouldBe emptyList()
            }

            // Scenario: home-widgets › Clubs turned off
            it("leaves Clubs out of a Starting Set saved for the first time") {
                val store = TestHomePreferencesStore()

                sut(store, authAs(true), clubs = TestClubsRepository(ClubsResult.Disabled))

                savedLayout(store).items.map { it.kind } shouldNotContain WidgetKind.Clubs
            }
        }

        context("when the clubs request fails for another reason") {
            // Scenario: home-widgets › Unknown is not off
            it("keeps Clubs, showing its error") {
                val widgets = TestHomeWidgetsRepository().apply { results[WidgetKind.Clubs] = WidgetResult.Failure }

                val vm = sut(withClubs, authAs(true), widgets = widgets, clubs = TestClubsRepository(ClubsResult.Failure(ClubsError.Unreachable)))

                vm.kinds() shouldBe listOf(WidgetKind.Stats, WidgetKind.Clubs, WidgetKind.Shelves)
                vm.uiState.value.states[WidgetKind.Clubs] shouldBe WidgetState.Failed
            }
        }

        context("when clubs are turned back on") {
            // Scenario: home-widgets › Clubs turned back on
            it("shows Clubs again at its saved place the next time Home is shown") {
                val clubs = TestClubsRepository(ClubsResult.Disabled)
                val vm = sut(withClubs, authAs(true), clubs = clubs)

                clubs.result = ClubsResult.Success(emptyList())
                vm.shown()

                vm.kinds() shouldBe listOf(WidgetKind.Stats, WidgetKind.Clubs, WidgetKind.Shelves)
            }
        }
    }

    describe("editing Home") {
        fun editing(vararg kinds: WidgetKind, seen: Set<WidgetKind> = WidgetKind.entries.toSet()): Pair<HomeViewModel, TestHomePreferencesStore> {
            val layout = layoutWith(*kinds).copy(seen = seen)
            val store = TestHomePreferencesStore(encodeHomeLayout(layout))
            return sut(store, authAs(true), clubs = clubsKnown()) to store
        }

        fun TestHomePreferencesStore.lastSaved(): HomeLayout =
            decodeHomeLayout(saves.last(), WidgetKind.entries.toSet()).shouldBeInstanceOf<DecodedLayout.Loaded>().layout

        it("starts not editing") {
            editing(WidgetKind.Stats).first.uiState.value.editing shouldBe false
        }

        context("when a reader edits and taps Done") {
            // Scenario: home-layout-editing › Offline edit
            it("writes the layout once, with every edit in it") {
                val (vm, store) = editing(WidgetKind.CurrentRead, WidgetKind.Stats, WidgetKind.Library)
                vm.startEditing()

                vm.remove(WidgetKind.Library)
                vm.resize(WidgetKind.Stats, WidgetSize.TwoByOne)
                vm.done()

                store.saves.size shouldBe 1
                store.lastSaved().items.map { it.kind to it.size } shouldBe
                    listOf(WidgetKind.CurrentRead to WidgetSize.OneByOne, WidgetKind.Stats to WidgetSize.TwoByOne)
                vm.uiState.value.editing shouldBe false
            }

            // Scenario: home-layout-editing › Offline edit
            it("is what a second view model over the store shows") {
                val (vm, store) = editing(WidgetKind.Stats, WidgetKind.Library)
                vm.startEditing()
                vm.remove(WidgetKind.Library)
                vm.done()

                sut(store, authAs(true), clubs = clubsKnown()).kinds() shouldBe listOf(WidgetKind.Stats)
            }
        }

        context("while the reader is still editing") {
            it("shows each edit at once but writes none of them") {
                val (vm, store) = editing(WidgetKind.Stats, WidgetKind.Library)
                vm.startEditing()

                vm.remove(WidgetKind.Stats)

                vm.kinds() shouldBe listOf(WidgetKind.Library)
                store.saves shouldBe emptyList()
            }
        }

        context("when a reader removes a widget") {
            // Scenario: home-layout-editing › Remove and restore
            it("lists it in Add a Widget, starting on the size it had") {
                val twoWide = HomeLayout(pack(listOf(HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne))), WidgetKind.entries.toSet(), emptyMap())
                val vm = sut(TestHomePreferencesStore(encodeHomeLayout(twoWide)), authAs(true), clubs = clubsKnown())
                vm.startEditing()

                vm.remove(WidgetKind.Stats)

                vm.uiState.value.addable.first { it.kind == WidgetKind.Stats }.startSize shouldBe WidgetSize.TwoByOne
                vm.add(WidgetKind.Stats, WidgetSize.TwoByOne)
                vm.uiState.value.items shouldBe listOf(HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne))
            }
        }

        context("when a reader adds a widget that was never placed") {
            // Scenario: home-layout-editing › Add from +
            it("starts on its smallest size and goes in the first gap it fits at the size picked") {
                val (vm, _) = editing(WidgetKind.Stats)
                vm.startEditing()

                vm.uiState.value.addable.first { it.kind == WidgetKind.Series }.startSize shouldBe WidgetSize.OneByOne
                vm.add(WidgetKind.Series, WidgetSize.TwoByOne)

                vm.uiState.value.placements.last() shouldBe Placement(HomeItem(WidgetKind.Series, WidgetSize.TwoByOne), column = 1, row = 0)
                vm.uiState.value.addable.map { it.kind } shouldNotContain WidgetKind.Series
            }

            // Scenario: home-layout-editing › Add from +
            it("adding fills the first gap it fits") {
                val store = TestHomePreferencesStore(encodeHomeLayout(homeLayoutOf(GapsPlacements)))
                val vm = sut(store, authAs(true), clubs = clubsKnown())
                vm.startEditing()

                vm.add(WidgetKind.Clubs, WidgetSize.OneByOne)

                vm.uiState.value.placements.first { it.item.kind == WidgetKind.Clubs } shouldBe
                    Placement(HomeItem(WidgetKind.Clubs, WidgetSize.OneByOne), column = 2, row = 1)
            }
        }

        context("when book requests are off") {
            // Scenario: home-widgets › Requests off
            it("doesn't offer Requests in Add a Widget") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats)))
                val vm = sut(store, authAs(bookRequests = false), clubs = clubsKnown())

                vm.uiState.value.addable.map { it.kind } shouldNotContain WidgetKind.Requests
            }
        }

        context("when a reader moves a widget") {
            // Scenario: home-layout-editing › Move the hero down
            it("a move puts the widget on the cells given, and the wash follows the new first widget") {
                val points = listOf(randomResumePoint())
                val widgets = TestHomeWidgetsRepository().apply {
                    results[WidgetKind.CurrentRead] = WidgetResult.Success(WidgetData.CurrentRead(points))
                }
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.CurrentRead, WidgetKind.Requests)))
                val vm = sut(store, authAs(true), widgets = widgets, clubs = clubsKnown())
                vm.startEditing()
                val before = vm.uiState.value.wash

                vm.move(WidgetKind.CurrentRead, column = 2, row = 0)

                vm.kinds() shouldBe listOf(WidgetKind.Requests, WidgetKind.CurrentRead)
                vm.uiState.value.placements.map { it.column to it.row } shouldBe listOf(1 to 0, 2 to 0)
                listOf(before, vm.uiState.value.wash) shouldBe listOf(points[0].book, null)
            }

            // Scenario: home-layout-editing › A drop over another widget
            it("a move it can't make leaves the layout") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats, WidgetKind.Library)))
                val vm = sut(store, authAs(true), clubs = clubsKnown())
                vm.startEditing()

                vm.move(WidgetKind.Stats, column = 1, row = 0)
                vm.done()

                vm.kinds() shouldBe listOf(WidgetKind.Stats, WidgetKind.Library)
                store.saves shouldBe emptyList()
            }

            it("a hidden widget keeps its saved cell through a move") {
                val store = TestHomePreferencesStore(
                    encodeHomeLayout(layoutWith(WidgetKind.CurrentRead, WidgetKind.Clubs, WidgetKind.Requests, WidgetKind.Stats)),
                )
                val vm = sut(store, authAs(true), clubs = TestClubsRepository(ClubsResult.Disabled))
                vm.startEditing()

                vm.move(WidgetKind.CurrentRead, column = 1, row = 0)
                vm.done()

                vm.kinds() shouldBe listOf(WidgetKind.CurrentRead, WidgetKind.Requests, WidgetKind.Stats)
                savedLayout(store).placements.first { it.item.kind == WidgetKind.Clubs } shouldBe
                    Placement(HomeItem(WidgetKind.Clubs, WidgetSize.OneByOne), column = 1, row = 0)
            }

            // Scenario: home-screen › A widget comes back to a filled cell
            it("a widget that comes back over cells another took shows at its first gap") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Clubs, WidgetKind.Requests)))
                val clubs = TestClubsRepository(ClubsResult.Disabled)
                val vm = sut(store, authAs(true), clubs = clubs)
                vm.startEditing()
                vm.move(WidgetKind.Requests, column = 0, row = 0)
                vm.done()

                clubs.result = ClubsResult.Success(emptyList())
                vm.shown()

                vm.uiState.value.placements.map { it.item.kind to (it.column to it.row) } shouldBe
                    listOf(WidgetKind.Requests to (0 to 0), WidgetKind.Clubs to (1 to 0))
            }

            // Scenario: home-screen › Blank spaces
            it("a layout with blank spaces is what a second view model over the store shows") {
                val store = TestHomePreferencesStore(encodeHomeLayout(homeLayoutOf(GapsPlacements)))
                val vm = sut(store, authAs(true), clubs = clubsKnown())
                vm.startEditing()
                vm.move(WidgetKind.Library, column = 1, row = 2)
                vm.done()

                sut(store, authAs(true), clubs = clubsKnown()).uiState.value.placements shouldBe GapsBeforePlacements
            }
        }

        context("when an update added a widget the layout has never seen") {
            // Scenario: home-layout-editing › New widget after an update
            it("shows the pencil's dot until edit mode opens, and writes the kind as seen then") {
                val (vm, store) = editing(WidgetKind.Stats, seen = setOf(WidgetKind.Stats))
                val dotBefore = vm.uiState.value.hasNewKinds

                vm.startEditing()

                listOf(dotBefore, vm.uiState.value.hasNewKinds) shouldBe listOf(true, false)
                store.lastSaved().seen shouldBe WidgetKind.entries.toSet()
            }

            it("leaves a new kind that is unavailable to be seen when it comes back") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats).copy(seen = setOf(WidgetKind.Stats))))
                val vm = sut(store, authAs(bookRequests = false), clubs = clubsKnown())

                vm.startEditing()

                store.lastSaved().seen shouldNotContain WidgetKind.Requests
            }
        }

        context("when the new widget is one that is unavailable") {
            it("shows no dot for it") {
                val store = TestHomePreferencesStore(
                    encodeHomeLayout(layoutWith(WidgetKind.Stats).copy(seen = WidgetKind.entries.toSet() - WidgetKind.Requests)),
                )

                sut(store, authAs(bookRequests = false), clubs = clubsKnown()).uiState.value.hasNewKinds shouldBe false
            }
        }

        context("when the reader leaves while editing") {
            it("ends edit mode the way Done does") {
                val (vm, store) = editing(WidgetKind.Stats, WidgetKind.Library)
                vm.startEditing()
                vm.remove(WidgetKind.Library)

                vm.done()

                store.lastSaved().items.map { it.kind } shouldBe listOf(WidgetKind.Stats)
            }
        }
    }

    describe("loading the widgets again when Home is shown") {
        it("asks only for the widgets as they are now, not for sizes they had before an edit") {
            val widgets = TestHomeWidgetsRepository().apply {
                results[WidgetKind.Library] = WidgetResult.Success(WidgetData.Library(total = 1, audiobooks = null, books = emptyList()))
            }
            val layout = HomeLayout(pack(listOf(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne))), WidgetKind.entries.toSet(), emptyMap())
            val vm = sut(TestHomePreferencesStore(encodeHomeLayout(layout)), authAs(true), widgets = widgets, clubs = clubsKnown())
            vm.startEditing()
            vm.resize(WidgetKind.Library, WidgetSize.ThreeByOne)
            vm.resize(WidgetKind.Library, WidgetSize.TwoByTwo)
            val before = widgets.loads.size

            vm.shown()

            widgets.loads.drop(before).map { it.size } shouldBe listOf(WidgetSize.TwoByTwo)
        }
    }

    describe("the shortcut widgets") {
        it("load nothing and have no state, since they have no feed") {
            val widgets = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Search, WidgetKind.Scanner, WidgetKind.Stats)))
            val repository = TestHomeWidgetsRepository()

            val vm = sut(widgets, authAs(true), widgets = repository)

            vm.kinds() shouldBe listOf(WidgetKind.Search, WidgetKind.Scanner, WidgetKind.Stats)
            repository.loads.map { it.kind } shouldBe listOf(WidgetKind.Stats)
            vm.uiState.value.states.keys shouldBe setOf(WidgetKind.Stats)
        }
    }

    describe("a first launch with a widget left out") {
        it("lists it as new once it becomes available") {
            val auth = authAs(bookRequests = false)
            val vm = sut(TestHomePreferencesStore(), auth, clubs = clubsKnown())
            val before = vm.uiState.value.hasNewKinds

            auth.currentUserState.value = randomCurrentUser().copy(bookRequests = true)

            listOf(before, vm.uiState.value.hasNewKinds) shouldBe listOf(false, true)
        }
    }

    describe("the reader's request permissions") {
        it("are the signed-in reader's, so Request a book shows only to one who can start requests") {
            val user = randomCurrentUser()
            val auth = TestAuthRepository().apply { currentUserState.value = user }

            sut(auth = auth).uiState.value.viewer shouldBe user.toRequestViewer()
        }
    }

    describe("each widget's own state") {
        val currentRead = layoutWith(WidgetKind.CurrentRead, WidgetKind.Stats)
        val saved = TestHomePreferencesStore(encodeHomeLayout(currentRead))

        context("when nothing has loaded") {
            it("is loading") {
                sut(saved, authAs(true)).uiState.value.states[WidgetKind.CurrentRead] shouldBe WidgetState.Loading
            }
        }

        context("when the widget has loaded") {
            it("holds what loaded") {
                val data = WidgetData.CurrentRead(listOf(randomResumePoint()))
                val widgets = TestHomeWidgetsRepository().apply { results[WidgetKind.CurrentRead] = WidgetResult.Success(data) }

                sut(saved, authAs(true), widgets = widgets).uiState.value.states[WidgetKind.CurrentRead] shouldBe
                    WidgetState.Loaded(data)
            }
        }

        context("when the widget fails and another is still loading") {
            // Scenario: home-screen › One widget fails
            it("fails that widget only") {
                val widgets = TestHomeWidgetsRepository().apply { results[WidgetKind.CurrentRead] = WidgetResult.Failure }

                val states = sut(saved, authAs(true), widgets = widgets).uiState.value.states

                listOf(states[WidgetKind.CurrentRead], states[WidgetKind.Stats]) shouldBe
                    listOf(WidgetState.Failed, WidgetState.Loading)
            }
        }

        context("when Home is shown again") {
            it("loads the widgets again, once more per showing") {
                val widgets = TestHomeWidgetsRepository().apply {
                    results[WidgetKind.CurrentRead] = WidgetResult.Success(WidgetData.CurrentRead(emptyList()))
                }
                val vm = sut(saved, authAs(true), widgets = widgets)

                vm.shown()

                widgets.loads.count { it.kind == WidgetKind.CurrentRead } shouldBe 2
            }
        }
    }

    describe("the size page's preview") {
        val stats = WidgetData.Stats(randomStatsSummary(), randomReadingActivity())
        val library = WidgetData.Library(total = 3, audiobooks = null, books = emptyList())

        fun previewing(layout: HomeLayout = layoutWith(WidgetKind.Stats)): Pair<HomeViewModel, TestHomeWidgetsRepository> {
            val widgets = TestHomeWidgetsRepository().apply {
                results[WidgetKind.Stats] = WidgetResult.Success(stats)
                results[WidgetKind.Library] = WidgetResult.Success(library)
            }
            return sut(TestHomePreferencesStore(encodeHomeLayout(layout)), authAs(true), widgets = widgets) to widgets
        }

        context("when the size page opens on a widget not on Home") {
            // Scenario: home-layout-editing › Preview on the size page
            it("loads it at the size picked with its default options") {
                val (vm, widgets) = previewing()

                vm.preview(WidgetKind.Library, WidgetSize.TwoByOne)

                widgets.loads.last() shouldBe HomeItem(WidgetKind.Library, WidgetSize.TwoByOne)
            }

            // Scenario: home-layout-editing › Preview on the size page
            it("shows what loaded beside Home's widgets") {
                val (vm, _) = previewing()

                vm.preview(WidgetKind.Library, WidgetSize.TwoByOne)

                val states = vm.uiState.value.states
                listOf(states[WidgetKind.Library], states[WidgetKind.Stats]) shouldBe
                    listOf(WidgetState.Loaded(library), WidgetState.Loaded(stats))
            }

        }

        context("when a widget removed earlier this session is previewed") {
            it("loads it again") {
                val (vm, widgets) = previewing(layoutWith(WidgetKind.Library))
                vm.remove(WidgetKind.Library)

                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)

                widgets.loads.count { it.kind == WidgetKind.Library } shouldBe 2
            }
        }

        context("when what it loads can't be read") {
            it("shows it as failed beside Home's widgets") {
                val (vm, widgets) = previewing()
                widgets.results[WidgetKind.Library] = WidgetResult.Failure

                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)

                val states = vm.uiState.value.states
                listOf(states[WidgetKind.Library], states[WidgetKind.Stats]) shouldBe
                    listOf(WidgetState.Failed, WidgetState.Loaded(stats))
            }
        }

        context("when the reader picks another size") {
            it("loads it at that size") {
                val (vm, widgets) = previewing()

                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)
                vm.preview(WidgetKind.Library, WidgetSize.TwoByOne)

                widgets.loads.filter { it.kind == WidgetKind.Library }.map { it.size } shouldBe
                    listOf(WidgetSize.OneByOne, WidgetSize.TwoByOne)
            }

            it("does not load a size again that it already showed") {
                val (vm, widgets) = previewing()

                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)
                vm.preview(WidgetKind.Library, WidgetSize.TwoByOne)
                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)

                widgets.loads.count { it.kind == WidgetKind.Library } shouldBe 2
            }
        }

        context("when the page closes without adding it") {
            it("takes it out of the widgets' states") {
                val (vm, _) = previewing()
                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)

                vm.endPreview(WidgetKind.Library)

                vm.uiState.value.states[WidgetKind.Library] shouldBe null
            }

            it("lets go of its loader, so opening it again starts from loading") {
                val (vm, widgets) = previewing()
                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)
                vm.endPreview(WidgetKind.Library)
                widgets.results.remove(WidgetKind.Library)

                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)

                vm.uiState.value.states[WidgetKind.Library] shouldBe WidgetState.Loading
            }

            it("leaves Home's widgets as they were") {
                val (vm, widgets) = previewing()
                vm.preview(WidgetKind.Library, WidgetSize.OneByOne)

                vm.endPreview(WidgetKind.Library)

                vm.uiState.value.states[WidgetKind.Stats] shouldBe WidgetState.Loaded(stats)
                widgets.loads.count { it.kind == WidgetKind.Stats } shouldBe 1
            }
        }

        context("when the reader adds it") {
            context("when the page closes") {
                it("keeps the loaded widget without loading it again") {
                    val (vm, widgets) = previewing()
                    vm.preview(WidgetKind.Library, WidgetSize.TwoByOne)
                    vm.add(WidgetKind.Library, WidgetSize.TwoByOne)

                    vm.endPreview(WidgetKind.Library)

                    vm.uiState.value.states[WidgetKind.Library] shouldBe WidgetState.Loaded(library)
                    widgets.loads.count { it.kind == WidgetKind.Library } shouldBe 1
                }
            }
        }
    }

    describe("the wash at the top of Home") {
        val points = listOf(randomResumePoint(), randomResumePoint())
        val loaded = TestHomeWidgetsRepository().apply {
            results[WidgetKind.CurrentRead] = WidgetResult.Success(WidgetData.CurrentRead(points))
        }
        val saved = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.CurrentRead, WidgetKind.Stats)))

        // Scenario: home-screen › Hero first
        it("is the book Current Read shows when it is first") {
            sut(saved, authAs(true), widgets = loaded).uiState.value.wash shouldBe points[0].book
        }

        // Scenario: home-screen › Hero first
        it("follows the page Current Read swipes to") {
            val vm = sut(saved, authAs(true), widgets = loaded)

            vm.pageShown(WidgetKind.CurrentRead, page = 1)

            vm.uiState.value.wash shouldBe points[1].book
        }

        it("keeps the first widget's page when a widget below it reports a page") {
            val clubsBelow = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.CurrentRead, WidgetKind.Clubs)))
            val vm = sut(clubsBelow, authAs(true), widgets = loaded, clubs = clubsKnown())

            vm.pageShown(WidgetKind.CurrentRead, page = 1)
            vm.pageShown(WidgetKind.Clubs, page = 0)

            vm.uiState.value.wash shouldBe points[1].book
        }

        // Scenario: home-screen › No book leads
        it("is none when another widget is first") {
            val requestsFirst = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Requests, WidgetKind.CurrentRead)))

            sut(requestsFirst, authAs(true), widgets = loaded).uiState.value.wash shouldBe null
        }
    }

    describe("resuming the book Current Read shows") {
        val saved = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.CurrentRead)))

        fun bookIn(vararg formats: String) = randomBook().copy(uniqueIdentifier = randomString(8..16), formats = formats.toList())

        fun resumingWith(point: ResumePoint, canOpen: Boolean): Pair<HomeViewModel, String> {
            val widgets = TestHomeWidgetsRepository().apply {
                results[WidgetKind.CurrentRead] = WidgetResult.Success(WidgetData.CurrentRead(listOf(point)))
            }
            val vm = sut(saved, authAs(true), widgets = widgets, availability = TestBookAvailability(canOpen))
            return vm to point.cardId
        }

        val reading = randomResumePoint().about(bookIn("epub")).withRecord { copy(format = ProgressFormat.Reading) }
        val listening = randomResumePoint().about(bookIn("m4b")).withRecord { copy(format = ProgressFormat.Listening) }

        context("when a reading book can be opened") {
            it("opens its reader") {
                val (vm, cardId) = resumingWith(reading, canOpen = true)

                vm.resume(cardId)

                vm.uiState.value.opening shouldBe HomeOpening.Resume(ResumeTarget.Reader(reading.book.uuid))
            }
        }

        context("when a listening book can be opened") {
            it("opens its player at the saved file") {
                val (vm, cardId) = resumingWith(listening, canOpen = true)

                vm.resume(cardId)

                vm.uiState.value.opening shouldBe
                    HomeOpening.Resume(ResumeTarget.Player(listening.book.uuid, listening.record.bookFileId))
            }
        }

        context("when the book can't be opened for its medium") {
            it("opens its Book Detail instead") {
                val (vm, cardId) = resumingWith(reading, canOpen = false)

                vm.resume(cardId)

                vm.uiState.value.opening shouldBe HomeOpening.BookDetail(reading.book.uuid)
            }
        }

        context("when the screen has opened it") {
            it("clears the one-shot") {
                val (vm, cardId) = resumingWith(reading, canOpen = true)
                vm.resume(cardId)

                vm.openingHandled()

                vm.uiState.value.opening shouldBe null
            }
        }
    }

    describe("a saved layout that can't be read") {

        // Scenario: home-layout-editing › Corrupt layout
        it("is replaced by the Starting Set in the store") {
            val store = TestHomePreferencesStore(randomString())

            val vm = sut(store, authAs(bookRequests = true), clubs = clubsKnown())

            vm.uiState.value.items shouldBe startingSet(AllAvailable).items
            savedLayout(store) shouldBe startingSet(AllAvailable)
        }

        // Scenario: home-layout-editing › Corrupt layout
        it("raises the reset notice, which is gone once shown") {
            val vm = sut(TestHomePreferencesStore(randomString()), authAs(bookRequests = true), clubs = clubsKnown())

            val raised = vm.uiState.value.resetNotice
            vm.resetNoticeShown()

            listOf(raised, vm.uiState.value.resetNotice) shouldBe listOf(true, false)
        }

        // Scenario: home-layout-editing › Corrupt layout
        it("raises no notice for a second view model over the layout it saved") {
            val store = TestHomePreferencesStore(randomString())
            sut(store, authAs(bookRequests = true), clubs = clubsKnown())

            sut(store, authAs(bookRequests = true)).uiState.value.resetNotice shouldBe false
        }
    }
})
