package com.omnibus.omnibus.data.libraries

import com.omnibus.omnibus.data.audiobook.playback.AudiobookController
import com.omnibus.omnibus.data.audiobook.playback.TestAudiobookController
import com.omnibus.omnibus.data.libraries.local.LibraryTokenStore
import com.omnibus.omnibus.data.libraries.local.PendingOpeningStore
import com.omnibus.omnibus.data.libraries.local.TestLibraryTokenStore
import com.omnibus.omnibus.data.libraries.local.TestPendingOpeningStore
import com.omnibus.omnibus.di.AppRestarter
import com.omnibus.omnibus.di.TestAppRestarter
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.randomString
import com.omnibus.omnibus.testing.unmockAndroidLog
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class DefaultLibrarySwitchRemoveActiveTest : DescribeSpec({

    fun sut(
        libraries: LibrariesRepository = TestLibrariesRepository(),
        activeLibrary: ActiveLibrary = TestActiveLibrary(),
        pendingOpening: PendingOpeningStore = TestPendingOpeningStore(),
        audiobook: AudiobookController = TestAudiobookController(),
        restarter: AppRestarter = TestAppRestarter(),
        tokens: LibraryTokenStore = TestLibraryTokenStore(),
    ): DefaultLibrarySwitch = DefaultLibrarySwitch(
        libraries = libraries,
        activeLibrary = activeLibrary,
        pendingOpening = pendingOpening,
        audiobook = audiobook,
        restarter = restarter,
        tokens = tokens,
    )

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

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
    }

    // #3296
    describe("committing the removal of the active library whose account was deleted") {

        context("when another library remains") {

            it("saves the marker, then clears the removed library's token, then makes the target active, then restarts") {
                runTest {
                    val log = mutableListOf<String>()
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val pending = TestPendingOpeningStore()
                    val tokens = TestLibraryTokenStore(mapOf(active.id to randomString(), next.id to randomString()))
                    val libraries = TestLibrariesRepository(listOf(active, next))
                    val switch = sut(
                        libraries = object : LibrariesRepository by libraries {
                            override suspend fun setActive(libraryId: String) {
                                log += "setActive"
                                libraries.setActive(libraryId)
                            }
                        },
                        activeLibrary = TestActiveLibrary(active.id),
                        pendingOpening = object : PendingOpeningStore by pending {
                            override suspend fun save(opening: PendingOpening) {
                                log += "save"
                                pending.save(opening)
                            }
                        },
                        restarter = AppRestarter { log += "restart" },
                        tokens = object : LibraryTokenStore by tokens {
                            override suspend fun clear(libraryId: String) {
                                log += "clearToken"
                                tokens.clear(libraryId)
                            }
                        },
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive, accountDeleted = true)

                    log shouldBe listOf("save", "clearToken", "setActive", "restart")
                }
            }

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

            it("clears the removed library's token") {
                runTest {
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val tokens = TestLibraryTokenStore(mapOf(active.id to randomString(), next.id to randomString()))
                    val switch = sut(
                        libraries = TestLibrariesRepository(listOf(active, next)),
                        activeLibrary = TestActiveLibrary(active.id),
                        tokens = tokens,
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive, accountDeleted = true)

                    tokens.getTokenFlow(active.id).first().shouldBeNull()
                }
            }

            it("keeps the other library's token") {
                runTest {
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val nextToken = randomString()
                    val tokens = TestLibraryTokenStore(mapOf(active.id to randomString(), next.id to nextToken))
                    val switch = sut(
                        libraries = TestLibrariesRepository(listOf(active, next)),
                        activeLibrary = TestActiveLibrary(active.id),
                        tokens = tokens,
                    )

                    switch.commit(next.id, SwitchKind.RemoveActive, accountDeleted = true)

                    tokens.getTokenFlow(next.id).first() shouldBe nextToken
                }
            }

            context("when clearing the token fails") {

                it("still makes the target active, then restarts") {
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
                            },
                            activeLibrary = TestActiveLibrary(active.id),
                            restarter = AppRestarter { log += "restart" },
                            tokens = TestLibraryTokenStore(mapOf(active.id to randomString())).also {
                                it.clearFailure = IOException("disk full")
                            },
                        )

                        switch.commit(next.id, SwitchKind.RemoveActive, accountDeleted = true)

                        log shouldBe listOf("setActive", "restart")
                    }
                }
            }
        }

        context("when no library remains") {

            it("clears the removed library's token before it deactivates every library, then restarts") {
                runTest {
                    val log = mutableListOf<String>()
                    val active = randomLibrary().copy(isActive = true)
                    val tokens = TestLibraryTokenStore(mapOf(active.id to randomString()))
                    val libraries = TestLibrariesRepository(listOf(active))
                    val switch = sut(
                        libraries = object : LibrariesRepository by libraries {
                            override suspend fun deactivateAll() {
                                log += "deactivateAll"
                                libraries.deactivateAll()
                            }
                        },
                        activeLibrary = TestActiveLibrary(active.id),
                        restarter = AppRestarter { log += "restart" },
                        tokens = object : LibraryTokenStore by tokens {
                            override suspend fun clear(libraryId: String) {
                                log += "clearToken"
                                tokens.clear(libraryId)
                            }
                        },
                    )

                    switch.commit(active.id, SwitchKind.RemoveActive, accountDeleted = true)

                    log shouldBe listOf("clearToken", "deactivateAll", "restart")
                }
            }
        }
    }

    // #3296
    describe("committing the removal of the active library whose account was not deleted") {

        it("keeps the removed library's token") {
            runTest {
                val active = randomLibrary().copy(isActive = true)
                val next = randomLibrary().copy(isActive = false)
                val activeToken = randomString()
                val tokens = TestLibraryTokenStore(mapOf(active.id to activeToken))
                val switch = sut(
                    libraries = TestLibrariesRepository(listOf(active, next)),
                    activeLibrary = TestActiveLibrary(active.id),
                    tokens = tokens,
                )

                switch.commit(next.id, SwitchKind.RemoveActive)

                tokens.getTokenFlow(active.id).first() shouldBe activeToken
            }
        }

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

    // #3296
    describe("committing a switch or an add with the account-deleted flag") {

        it("keeps the active library's token") {
            runTest {
                checkAll(Exhaustive.of(SwitchKind.Switch, SwitchKind.Add)) { kind ->
                    val active = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val activeToken = randomString()
                    val tokens = TestLibraryTokenStore(mapOf(active.id to activeToken))
                    val switch = sut(
                        libraries = TestLibrariesRepository(listOf(active, next)),
                        activeLibrary = TestActiveLibrary(active.id),
                        tokens = tokens,
                    )

                    switch.commit(next.id, kind, accountDeleted = true)

                    tokens.getTokenFlow(active.id).first() shouldBe activeToken
                }
            }
        }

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
})
