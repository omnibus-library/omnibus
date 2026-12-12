package com.omnibus.omnibus.feature.libraries.switching

import com.omnibus.omnibus.data.auth.TestAuthRepository
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.libraries.LibrarySwitch
import com.omnibus.omnibus.data.libraries.LibrarySync
import com.omnibus.omnibus.data.libraries.LibrarySyncResult
import com.omnibus.omnibus.data.libraries.SwitchKind
import com.omnibus.omnibus.data.libraries.TestLibrariesRepository
import com.omnibus.omnibus.data.libraries.TestLibrarySwitch
import com.omnibus.omnibus.data.libraries.TestLibrarySync
import com.omnibus.omnibus.data.libraries.randomLibrary
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** The switching screen's removal of the active library (#374). */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingViewModelRemoveActiveTest : DescribeSpec({

    // The removal waits on the main dispatcher's virtual time, so the tests drive it through this scheduler.
    val mainDispatcher = UnconfinedTestDispatcher()

    beforeSpec { Dispatchers.setMain(mainDispatcher) }

    afterSpec { Dispatchers.resetMain() }

    fun sut(
        route: SwitchingRoute = SwitchingRoute(toLibraryId = randomString()),
        libraries: LibrariesRepository = TestLibrariesRepository(),
        sync: LibrarySync = TestLibrarySync(),
        librarySwitch: LibrarySwitch = TestLibrarySwitch(),
        auth: TestAuthRepository = TestAuthRepository(),
        persistScope: CoroutineScope = CoroutineScope(UnconfinedTestDispatcher()),
    ): SwitchingViewModel = SwitchingViewModel(route, libraries, sync, librarySwitch, auth, persistScope)

    /** The active library, which is being removed. */
    fun home() = randomLibrary().copy(id = "home", name = "Home", isActive = true)

    /** A library that is not active. */
    fun work() = randomLibrary().copy(id = "work", name = "Work", isActive = false)

    /** A sync that has unsent changes and fails. */
    fun failedSync() = TestLibrarySync().apply {
        hasUnsynced = true
        result = LibrarySyncResult.Failed
    }

    describe("#374 removing the active library") {

        context("when the library has unsynced changes") {

            it("#374 RA-TC-7: shows the syncing stage while the sync runs") {
                val gate = CompletableDeferred<LibrarySyncResult>()
                val sync = TestLibrarySync().apply {
                    hasUnsynced = true
                    this.gate = gate
                }

                val viewModel = sut(
                    route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                    libraries = TestLibrariesRepository(listOf(home(), work())),
                    sync = sync,
                )

                viewModel.uiState.value.stage shouldBe SwitchingStage.Syncing
            }

            it("#374 RA-TC-7: runs as a removal") {
                val gate = CompletableDeferred<LibrarySyncResult>()
                val sync = TestLibrarySync().apply {
                    hasUnsynced = true
                    this.gate = gate
                }

                val viewModel = sut(
                    route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                    libraries = TestLibrariesRepository(listOf(home(), work())),
                    sync = sync,
                )

                viewModel.uiState.value.kind shouldBe SwitchKind.RemoveActive
            }

            it("#374 RA-TC-7: names the active library as the current one") {
                val gate = CompletableDeferred<LibrarySyncResult>()
                val sync = TestLibrarySync().apply {
                    hasUnsynced = true
                    this.gate = gate
                }

                val viewModel = sut(
                    route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                    libraries = TestLibrariesRepository(listOf(home(), work())),
                    sync = sync,
                )

                viewModel.uiState.value.current?.id shouldBe "home"
            }

            context("when the sync fails") {

                it("#374 RA-TC-9: shows the sync failure") {
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = failedSync(),
                    )

                    viewModel.uiState.value.stage shouldBe SwitchingStage.SyncFailed
                }

                it("#374 RA-TC-9: commits nothing") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = failedSync(),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commits shouldBe emptyList()
                }

                it("#374 RA-TC-10: closes the screen when the reader stays") {
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = failedSync(),
                    )

                    viewModel.onStay()

                    viewModel.uiState.value.left shouldBe true
                }

                it("#374 RA-TC-10: commits nothing when the reader stays") {
                    val switch = TestLibrarySwitch()
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = failedSync(),
                        librarySwitch = switch,
                    )

                    viewModel.onStay()
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commits shouldBe emptyList()
                }

                it("#374 RA-TC-11: commits the removal once when the reader removes anyway") {
                    val switch = TestLibrarySwitch()
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = failedSync(),
                        librarySwitch = switch,
                    )

                    viewModel.onSwitchAnyway()
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commits shouldBe listOf("work" to SwitchKind.RemoveActive)
                }

                it("#374 RA-TC-11: does not sync again when the reader removes anyway") {
                    val sync = failedSync()
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = sync,
                    )

                    viewModel.onSwitchAnyway()
                    mainDispatcher.scheduler.advanceUntilIdle()

                    sync.syncCalls shouldBe 1
                }
            }
        }

        context("when nothing is unsynced") {

            it("#374 RA-TC-8: does not sync the current library") {
                val sync = TestLibrarySync()

                sut(
                    route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                    libraries = TestLibrariesRepository(listOf(home(), work())),
                    sync = sync,
                )
                mainDispatcher.scheduler.advanceUntilIdle()

                sync.syncCalls shouldBe 0
            }

            context("when a library remains") {

                it("#374 RA-TC-12: fades the removed spine first, while it is still on its shelf") {
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                    )

                    val bookcase = viewModel.uiState.value.bookcase
                    bookcase.transition shouldBe BookcaseTransition.FadeOut("home")
                    bookcase.spines.map { it.libraryId } shouldContain "home"
                }

                it("#374 RA-TC-12: then lifts to the next library, with the removed spine gone") {
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                    )

                    mainDispatcher.scheduler.advanceTimeBy(BOOKCASE_FADE_OUT.inWholeMilliseconds)
                    mainDispatcher.scheduler.runCurrent()

                    val bookcase = viewModel.uiState.value.bookcase
                    bookcase.transition shouldBe BookcaseTransition.Lift("home", "work")
                    bookcase.spines.map { it.libraryId } shouldNotContain "home"
                }

                it("#374 RA-TC-13: commits the removal to the most recently used of the others") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(
                            listOf(
                                home(),
                                work().copy(lastUsedAt = 20),
                                randomLibrary().copy(id = "reading", name = "Reading", isActive = false, lastUsedAt = 30),
                            ),
                        ),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commits shouldBe listOf("reading" to SwitchKind.RemoveActive)
                }
            }

            context("when no library remains") {

                it("#374 RA-TC-16: commits the removal of the only library") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home())),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commits shouldBe listOf("home" to SwitchKind.RemoveActive)
                }

                it("#374 RA-TC-16: stays on the removing stage and never lifts") {
                    val viewModel = sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home())),
                    )
                    mainDispatcher.scheduler.advanceTimeBy(BOOKCASE_FADE_OUT.inWholeMilliseconds)
                    mainDispatcher.scheduler.runCurrent()
                    viewModel.uiState.value.stage shouldBe SwitchingStage.Removing

                    mainDispatcher.scheduler.advanceUntilIdle()

                    viewModel.uiState.value.stage shouldBe SwitchingStage.Removing
                }
            }
        }

        // #3296
        context("when its account was deleted") {

            /** The route of a removal after the server deleted the active library's account. */
            fun deleted() = SwitchingRoute("home", kind = SwitchKind.RemoveActive, accountDeleted = true)

            /** A sync that has unsent changes, and would be seen if it ran. */
            fun unsynced() = TestLibrarySync().apply { hasUnsynced = true }

            context("when another library remains") {

                // Scenario: account-deletion › Deleting from the active library with another library left
                // Scenario: account-deletion › Successful deletion on a phone
                it("never syncs, though the library has unsent changes") {
                    val sync = unsynced()

                    sut(
                        route = deleted(),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = sync,
                    )

                    sync.syncCalls shouldBe 0
                }

                // Scenario: account-deletion › Deleting from the active library with another library left
                it("goes straight to the fade, though the library has unsent changes") {
                    val viewModel = sut(
                        route = deleted(),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        sync = unsynced(),
                    )

                    viewModel.uiState.value.bookcase.transition shouldBe BookcaseTransition.FadeOut("home")
                }

                // Scenario: account-deletion › Deleting from the active library with another library left
                it("commits the removal with the flag to the most recently used of the others") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = deleted(),
                        libraries = TestLibrariesRepository(
                            listOf(
                                home(),
                                work().copy(lastUsedAt = 20),
                                randomLibrary().copy(id = "reading", name = "Reading", isActive = false, lastUsedAt = 30),
                            ),
                        ),
                        sync = unsynced(),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commitCalls shouldBe listOf(
                        TestLibrarySwitch.Commit("reading", SwitchKind.RemoveActive, accountDeleted = true),
                    )
                }
            }

            context("when no library remains") {

                // Scenario: account-deletion › Deleting from the only library
                it("commits the removal of the only library with the flag") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = deleted(),
                        libraries = TestLibrariesRepository(listOf(home())),
                        sync = unsynced(),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commitCalls shouldBe listOf(
                        TestLibrarySwitch.Commit("home", SwitchKind.RemoveActive, accountDeleted = true),
                    )
                }

                // Scenario: account-deletion › Deleting from the only library
                it("never syncs, though the library has unsent changes") {
                    val sync = unsynced()

                    sut(route = deleted(), libraries = TestLibrariesRepository(listOf(home())), sync = sync)
                    mainDispatcher.scheduler.advanceUntilIdle()

                    sync.syncCalls shouldBe 0
                }

                // Scenario: account-deletion › Deleting from the only library
                it("stays on the removing stage and never lifts") {
                    val viewModel = sut(route = deleted(), libraries = TestLibrariesRepository(listOf(home())))
                    mainDispatcher.scheduler.advanceUntilIdle()

                    viewModel.uiState.value.stage shouldBe SwitchingStage.Removing
                }
            }
        }

        // #3296
        context("when its account was not deleted") {

            context("when another library remains") {

                context("when the library has unsent changes") {
                    it("syncs first") {
                        val sync = TestLibrarySync().apply { hasUnsynced = true }

                        sut(
                            route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                            libraries = TestLibrariesRepository(listOf(home(), work())),
                            sync = sync,
                        )
                        mainDispatcher.scheduler.advanceUntilIdle()

                        sync.syncCalls shouldBe 1
                    }
                }

                it("commits the removal without the flag") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home(), work())),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commitCalls.map { it.accountDeleted } shouldBe listOf(false)
                }
            }

            context("when no library remains") {

                it("commits the removal without the flag") {
                    val switch = TestLibrarySwitch()
                    sut(
                        route = SwitchingRoute("home", kind = SwitchKind.RemoveActive),
                        libraries = TestLibrariesRepository(listOf(home())),
                        librarySwitch = switch,
                    )
                    mainDispatcher.scheduler.advanceUntilIdle()

                    switch.commitCalls.map { it.accountDeleted } shouldBe listOf(false)
                }
            }
        }
    }

    describe("#374 other kinds still commit the route's library") {

        it("#374 RA-TC-18: a switch commits the library it was asked for, not the most recently used one") {
            val switch = TestLibrarySwitch()
            sut(
                route = SwitchingRoute("work"),
                libraries = TestLibrariesRepository(
                    listOf(
                        home(),
                        work().copy(lastUsedAt = 10),
                        randomLibrary().copy(id = "reading", name = "Reading", isActive = false, lastUsedAt = 30),
                    ),
                ),
                librarySwitch = switch,
            )
            mainDispatcher.scheduler.advanceUntilIdle()

            switch.commits shouldBe listOf("work" to SwitchKind.Switch)
        }

        it("#374 RA-TC-18: an add commits the library it was asked for, not the most recently used one") {
            val switch = TestLibrarySwitch()
            sut(
                route = SwitchingRoute("added", kind = SwitchKind.Add),
                libraries = TestLibrariesRepository(
                    listOf(
                        home(),
                        randomLibrary().copy(id = "added", name = "Added", isActive = false, lastUsedAt = 5),
                        randomLibrary().copy(id = "reading", name = "Reading", isActive = false, lastUsedAt = 30),
                    ),
                ),
                librarySwitch = switch,
            )
            mainDispatcher.scheduler.advanceUntilIdle()

            switch.commits shouldBe listOf("added" to SwitchKind.Add)
        }

        // #3296
        it("a switch commits no flag") {
            val switch = TestLibrarySwitch()
            sut(
                route = SwitchingRoute("work"),
                libraries = TestLibrariesRepository(listOf(home(), work())),
                librarySwitch = switch,
            )
            mainDispatcher.scheduler.advanceUntilIdle()

            switch.commitCalls.map { it.accountDeleted } shouldBe listOf(false)
        }
    }
})
