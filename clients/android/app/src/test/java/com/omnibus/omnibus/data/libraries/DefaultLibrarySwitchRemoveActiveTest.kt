package com.omnibus.omnibus.data.libraries

import com.omnibus.omnibus.data.audiobook.playback.AudiobookController
import com.omnibus.omnibus.data.audiobook.playback.TestAudiobookController
import com.omnibus.omnibus.data.libraries.local.PendingOpeningStore
import com.omnibus.omnibus.data.libraries.local.TestPendingOpeningStore
import com.omnibus.omnibus.di.AppRestarter
import com.omnibus.omnibus.di.TestAppRestarter
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.test.runTest

class DefaultLibrarySwitchRemoveActiveTest : DescribeSpec({

    fun sut(
        libraries: LibrariesRepository = TestLibrariesRepository(),
        activeLibrary: ActiveLibrary = TestActiveLibrary(),
        pendingOpening: PendingOpeningStore = TestPendingOpeningStore(),
        audiobook: AudiobookController = TestAudiobookController(),
        restarter: AppRestarter = TestAppRestarter(),
    ): DefaultLibrarySwitch = DefaultLibrarySwitch(
        libraries = libraries,
        activeLibrary = activeLibrary,
        pendingOpening = pendingOpening,
        audiobook = audiobook,
        restarter = restarter,
    )

    describe("committing the removal of the active library") {

        context("when another library remains") {

            it("#374 RA-TC-20: stops playback, saves the pending opening, makes the target active, then restarts, in that order") {
                runTest {
                    val log = mutableListOf<String>()
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val libraries = TestLibrariesRepository(listOf(active, next))
                    val switch = sut(
                        libraries = object : LibrariesRepository by libraries {
                            override suspend fun setActive(libraryId: String) {
                                log += "setActive"
                                libraries.setActive(libraryId)
                            }

                            override suspend fun deactivateAll() {
                                log += "deactivateAll"
                                libraries.deactivateAll()
                            }
                        },
                        activeLibrary = object : ActiveLibrary {
                            override suspend fun id(): String? {
                                log += "activeId"
                                return active.id
                            }
                        },
                        pendingOpening = object : PendingOpeningStore by TestPendingOpeningStore() {
                            override suspend fun save(opening: PendingOpening) {
                                log += "save"
                            }
                        },
                        audiobook = object : AudiobookController by TestAudiobookController() {
                            override fun stop() {
                                log += "stop"
                            }
                        },
                        restarter = AppRestarter { log += "restart" },
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive)

                    log shouldBe listOf("activeId", "stop", "save", "setActive", "restart")
                }
            }

            it("#374 RA-TC-21: saves the pending opening for the target, naming the active library as removed") {
                runTest {
                    val pending = TestPendingOpeningStore()
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val switch = sut(
                        libraries = TestLibrariesRepository(listOf(active, next)),
                        activeLibrary = TestActiveLibrary(active.id),
                        pendingOpening = pending,
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive)

                    pending.saves shouldBe listOf(PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = active.id))
                }
            }

            it("#374 RA-TC-21: removes no library in the old process") {
                runTest {
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val libraries = TestLibrariesRepository(listOf(active, next))
                    val switch = sut(
                        libraries = libraries,
                        activeLibrary = TestActiveLibrary(active.id),
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive)

                    libraries.removedIds.shouldBeEmpty()
                }
            }
        }

        context("when no library remains") {

            it("#374 RA-TC-22: stops playback, saves the pending opening, deactivates every library, then restarts, in that order") {
                runTest {
                    val log = mutableListOf<String>()
                    val active = randomLibrary().copy(isActive = true)
                    val libraries = TestLibrariesRepository(listOf(active))
                    val switch = sut(
                        libraries = object : LibrariesRepository by libraries {
                            override suspend fun setActive(libraryId: String) {
                                log += "setActive"
                                libraries.setActive(libraryId)
                            }

                            override suspend fun deactivateAll() {
                                log += "deactivateAll"
                                libraries.deactivateAll()
                            }
                        },
                        activeLibrary = object : ActiveLibrary {
                            override suspend fun id(): String? {
                                log += "activeId"
                                return active.id
                            }
                        },
                        pendingOpening = object : PendingOpeningStore by TestPendingOpeningStore() {
                            override suspend fun save(opening: PendingOpening) {
                                log += "save"
                            }
                        },
                        audiobook = object : AudiobookController by TestAudiobookController() {
                            override fun stop() {
                                log += "stop"
                            }
                        },
                        restarter = AppRestarter { log += "restart" },
                    )

                    switch.commit(active.id, SwitchKind.RemoveActive)

                    log shouldBe listOf("activeId", "stop", "save", "deactivateAll", "restart")
                }
            }
        }

        // #3296
        context("when its account was deleted") {

            context("when another library remains") {
                it("saves the pending opening with the flag, naming the removed library") {
                    runTest {
                        val active = randomLibrary().copy(isActive = true)
                        val next = randomLibrary().copy(isActive = false)
                        val pending = TestPendingOpeningStore()
                        val switch = sut(
                            libraries = TestLibrariesRepository(listOf(active, next)),
                            activeLibrary = TestActiveLibrary(active.id),
                            pendingOpening = pending,
                        )

                        switch.commit(next.id, SwitchKind.RemoveActive, accountDeleted = true)

                        pending.saves shouldBe listOf(
                            PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = active.id, accountDeleted = true),
                        )
                    }
                }
            }

            context("when no library remains") {
                it("saves the pending opening with the flag, naming the only library as both target and removed") {
                    runTest {
                        val active = randomLibrary().copy(isActive = true)
                        val pending = TestPendingOpeningStore()
                        val switch = sut(
                            libraries = TestLibrariesRepository(listOf(active)),
                            activeLibrary = TestActiveLibrary(active.id),
                            pendingOpening = pending,
                        )

                        switch.commit(active.id, SwitchKind.RemoveActive, accountDeleted = true)

                        pending.saves shouldBe listOf(
                            PendingOpening(active.id, SwitchKind.RemoveActive, removedLibraryId = active.id, accountDeleted = true),
                        )
                    }
                }
            }
        }

        // #3296
        context("when its account was not deleted") {
            it("saves the pending opening without the flag") {
                runTest {
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val pending = TestPendingOpeningStore()
                    val switch = sut(
                        libraries = TestLibrariesRepository(listOf(active, next)),
                        activeLibrary = TestActiveLibrary(active.id),
                        pendingOpening = pending,
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive)

                    pending.saves.single().accountDeleted shouldBe false
                }
            }
        }
    }

    // #3296
    describe("committing a switch or an add") {

        context("when the account-deleted flag is set") {
            it("saves the pending opening without the flag") {
                runTest {
                    checkAll(Exhaustive.of(SwitchKind.Switch, SwitchKind.Add)) { kind ->
                        val active = randomLibrary().copy(isActive = true)
                        val next = randomLibrary().copy(isActive = false)
                        val pending = TestPendingOpeningStore()
                        val switch = sut(
                            libraries = TestLibrariesRepository(listOf(active, next)),
                            activeLibrary = TestActiveLibrary(active.id),
                            pendingOpening = pending,
                        )

                        switch.commit(next.id, kind, accountDeleted = true)

                        pending.saves shouldBe listOf(PendingOpening(next.id, kind))
                    }
                }
            }
        }
    }
})
