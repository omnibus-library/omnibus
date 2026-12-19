package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.auth.TestAuthRepository
import com.omnibus.omnibus.data.auth.randomCurrentUser
import com.omnibus.omnibus.data.home.AvailabilityContext
import com.omnibus.omnibus.data.home.DecodedLayout
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.TestDeviceCamera
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.decodeHomeLayout
import com.omnibus.omnibus.data.home.encodeHomeLayout
import com.omnibus.omnibus.data.home.local.TestHomePreferencesStore
import com.omnibus.omnibus.data.home.startingSet
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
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

private val ReadyForEverything = AvailabilityContext(clubsDisabled = false, bookRequests = true, hasCamera = true)

private fun HomeViewModel.kinds(): List<WidgetKind> = uiState.value.items.map { it.kind }

private fun savedLayout(store: TestHomePreferencesStore): HomeLayout =
    decodeHomeLayout(store.saves.single(), WidgetKind.entries.toSet()).shouldBeInstanceOf<DecodedLayout.Loaded>().layout

private fun layoutWith(vararg kinds: WidgetKind) = HomeLayout(
    items = kinds.map { HomeItem(it, WidgetSize.OneByOne) },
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
    ) = HomeViewModel(store, auth, camera)

    describe("the widgets Home shows") {

        context("when the device has no saved layout") {
            // Scenario: home-screen › Signing in lands on Home
            it("is the Starting Set in order, saved to the device") {
                val store = TestHomePreferencesStore()

                val vm = sut(store, authAs(bookRequests = true))

                vm.uiState.value.items shouldBe startingSet(ReadyForEverything).items
                savedLayout(store) shouldBe startingSet(ReadyForEverything)
            }

            it("shows no reset notice") {
                sut(auth = authAs(bookRequests = true)).uiState.value.resetNotice shouldBe false
            }

            context("when the server has book requests off") {
                // Scenario: home-widgets › Requests off
                it("leaves Requests out of what is shown and what is saved") {
                    val store = TestHomePreferencesStore()

                    val vm = sut(store, authAs(bookRequests = false))

                    vm.kinds() shouldNotContain WidgetKind.Requests
                    savedLayout(store).items.map { it.kind } shouldNotContain WidgetKind.Requests
                }
            }

            context("when the session isn't known yet") {
                it("waits for it, so a reader with book requests on gets Requests") {
                    val store = TestHomePreferencesStore()
                    val auth = TestAuthRepository()
                    val vm = sut(store, auth)

                    auth.currentUserState.value = randomCurrentUser().copy(bookRequests = true)

                    vm.kinds() shouldBe startingSet(ReadyForEverything).items.map { it.kind }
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

            it("saves nothing") {
                val store = TestHomePreferencesStore(encodeHomeLayout(layoutWith(WidgetKind.Stats)))

                sut(store, authAs(bookRequests = true))

                store.saves shouldBe emptyList()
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

    describe("a saved layout that can't be read") {

        // Scenario: home-layout-editing › Corrupt layout
        it("is replaced by the Starting Set in the store") {
            val store = TestHomePreferencesStore(randomString())

            val vm = sut(store, authAs(bookRequests = true))

            vm.uiState.value.items shouldBe startingSet(ReadyForEverything).items
            savedLayout(store) shouldBe startingSet(ReadyForEverything)
        }

        // Scenario: home-layout-editing › Corrupt layout
        it("raises the reset notice, which is gone once shown") {
            val vm = sut(TestHomePreferencesStore(randomString()), authAs(bookRequests = true))

            val raised = vm.uiState.value.resetNotice
            vm.resetNoticeShown()

            listOf(raised, vm.uiState.value.resetNotice) shouldBe listOf(true, false)
        }

        // Scenario: home-layout-editing › Corrupt layout
        it("raises no notice for a second view model over the layout it saved") {
            val store = TestHomePreferencesStore(randomString())
            sut(store, authAs(bookRequests = true))

            sut(store, authAs(bookRequests = true)).uiState.value.resetNotice shouldBe false
        }
    }
})
