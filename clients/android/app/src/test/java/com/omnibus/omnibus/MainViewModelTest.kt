package com.omnibus.omnibus

import com.omnibus.omnibus.data.auth.AuthSessionResult
import com.omnibus.omnibus.data.auth.SignOutHold
import com.omnibus.omnibus.data.auth.TestAuthRepository
import com.omnibus.omnibus.data.configuration.TestServerConfigurationRepository
import com.omnibus.omnibus.data.configuration.randomServerAddress
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.data.libraries.LibraryRemoval
import com.omnibus.omnibus.data.libraries.PendingOpening
import com.omnibus.omnibus.data.libraries.SwitchKind
import com.omnibus.omnibus.data.libraries.TestLibrariesRepository
import com.omnibus.omnibus.data.libraries.TestLibraryRemoval
import com.omnibus.omnibus.data.libraries.TestLibrarySessions
import com.omnibus.omnibus.data.libraries.TestLibrarySwitch
import com.omnibus.omnibus.data.libraries.randomLibrary
import com.omnibus.omnibus.feature.libraries.displayName
import com.omnibus.omnibus.di.AppRestarter
import com.omnibus.omnibus.di.TestAppRestarter
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.unmockAndroidLog
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.enum
import io.kotest.property.exhaustive.of
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest : DescribeSpec({

    fun sut(
        serverRepository: TestServerConfigurationRepository = TestServerConfigurationRepository(),
        authRepository: TestAuthRepository = TestAuthRepository(),
        librarySwitch: TestLibrarySwitch = TestLibrarySwitch(),
        libraries: LibrariesRepository = TestLibrariesRepository(),
        sessions: TestLibrarySessions = TestLibrarySessions(), // #372
        libraryRemoval: LibraryRemoval = TestLibraryRemoval(), // #374
        signOutHold: SignOutHold = SignOutHold(),
        restarter: AppRestarter = TestAppRestarter(),
    ) = MainViewModel(serverRepository, authRepository, librarySwitch, libraries, sessions, libraryRemoval, signOutHold, restarter)

    /** Ways a saved marker can be stale at launch. */
    fun staleMarkerKinds() = Exhaustive.enum<StaleMarker>()

    beforeSpec {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockAndroidLog() // #374: a removal that throws is logged
    }
    afterSpec {
        Dispatchers.resetMain()
        unmockAndroidLog()
    }

    describe("the start destination") {
        context("when no server is saved") {
            it("TC-32: opens server configuration") {
                val viewModel = sut(TestServerConfigurationRepository(initialAddress = null))

                viewModel.startDestination.value shouldBe StartDestination.ServerConfiguration
            }

            context("when a token is stored") {
                it("TC-32: opens server configuration") {
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = true

                    val viewModel = sut(TestServerConfigurationRepository(initialAddress = null), authRepository)

                    viewModel.startDestination.value shouldBe StartDestination.ServerConfiguration
                }
            }
        }

        context("when the saved server is blank") {
            it("TC-32: opens server configuration") {
                val viewModel = sut(TestServerConfigurationRepository(initialAddress = "  "))

                viewModel.startDestination.value shouldBe StartDestination.ServerConfiguration
            }
        }

        context("when a server is saved") {
            context("when no token is stored") {
                it("TC-33: opens login") {
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = false

                    val viewModel =
                        sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                    viewModel.startDestination.value shouldBe StartDestination.Login
                }
            }

            context("when a token is stored") {
                it("TC-34: opens the signed-in shell") {
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = true

                    val viewModel =
                        sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                    viewModel.startDestination.value shouldBe StartDestination.SignedIn
                }
            }
        }

        context("when the saved config can't be read") {
            it("TC-35: opens server configuration") {
                val repository = TestServerConfigurationRepository(initialAddress = randomServerAddress())
                    .apply { readFailure = IOException("corrupt") }

                sut(repository).startDestination.value shouldBe StartDestination.ServerConfiguration
            }

            context("when a token is stored") {
                it("TC-35: opens server configuration") {
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = true
                    val repository = TestServerConfigurationRepository(initialAddress = randomServerAddress())
                        .apply { readFailure = IOException("corrupt") }

                    sut(repository, authRepository).startDestination.value shouldBe StartDestination.ServerConfiguration
                }
            }
        }

        context("when the config is edited after launch") {
            it("TC-37: does not change") {
                val repository = TestServerConfigurationRepository(initialAddress = null)
                val viewModel = sut(repository)

                repository.saveServerConfig(randomServerAddress())

                viewModel.startDestination.value shouldBe StartDestination.ServerConfiguration
            }
        }

        context("when a session is saved after launch") {
            it("TC-37: stays on login") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false
                val viewModel =
                    sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                authRepository.signedIn.value = true

                viewModel.startDestination.value shouldBe StartDestination.Login
            }
        }

        context("when the session ends after launch") {
            it("TC-37: stays on the signed-in shell") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true
                val viewModel =
                    sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                authRepository.signedIn.value = false

                viewModel.startDestination.value shouldBe StartDestination.SignedIn
            }
        }

        it("TC-37: stays Loading until the session state has been read") {
            val authRepository = TestAuthRepository()
            val gate = CompletableDeferred<Unit>()
            authRepository.isSignedInGate = gate
            authRepository.signedIn.value = true
            val viewModel =
                sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

            viewModel.startDestination.value shouldBe StartDestination.Loading

            gate.complete(Unit)

            viewModel.startDestination.value shouldBe StartDestination.SignedIn
        }
    }

    describe("session verification") {

        context("when launching into the signed-in shell") {
            it("TC-38: verifies the session exactly once") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true

                sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                authRepository.verifySessionCalls shouldBe 1
            }

            context("when the session state changes afterwards") {
                it("TC-38: doesn't verify again") {
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = true
                    sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                    authRepository.signedIn.value = false
                    authRepository.signedIn.value = true

                    authRepository.verifySessionCalls shouldBe 1
                }
            }

            context("when verification can't reach the server") {
                it("TC-38: still opens the signed-in shell") {
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = true
                    authRepository.verifySessionResult = AuthSessionResult.Unreachable

                    val viewModel =
                        sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                    viewModel.startDestination.value shouldBe StartDestination.SignedIn
                    authRepository.verifySessionCalls shouldBe 1
                }
            }
        }

        context("when launching into login") {
            it("TC-38: doesn't verify") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false

                sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                authRepository.verifySessionCalls shouldBe 0
            }
        }

        context("when launching into server configuration") {
            it("TC-38: doesn't verify") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true

                sut(TestServerConfigurationRepository(initialAddress = null), authRepository)

                authRepository.verifySessionCalls shouldBe 0
            }
        }
    }

    describe("the signed-in state") {

        it("TC-39: is null until the session state has been read") {
            val authRepository = TestAuthRepository()
            authRepository.isSignedInGate = CompletableDeferred()

            val viewModel =
                sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

            viewModel.isSignedIn.value shouldBe null
        }

        context("when the session ends") {
            it("TC-39: follows the repository from true to false") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true
                val viewModel =
                    sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)
                viewModel.isSignedIn.value shouldBe true

                authRepository.signedIn.value = false

                viewModel.isSignedIn.value shouldBe false
            }
        }

        context("when no session is stored") {
            it("TC-39: is false") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false

                val viewModel =
                    sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                viewModel.isSignedIn.value shouldBe false
            }
        }

        context("when a session is saved after launch") {
            it("TC-39: becomes true") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false
                val viewModel =
                    sut(TestServerConfigurationRepository(initialAddress = randomServerAddress()), authRepository)

                authRepository.signedIn.value = true

                viewModel.isSignedIn.value shouldBe true
            }
        }
    }

    describe("switching libraries") {

        context("when a marker names the active library and a session is saved") {
            it("#369 TC-12: opens the switching screen's Opening stage for it") {
                val library = randomLibrary().copy(isActive = true)
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(library.id, SwitchKind.Switch)

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    librarySwitch,
                    TestLibrariesRepository(listOf(library)),
                )

                viewModel.startDestination.value shouldBe
                    StartDestination.SwitchOpening(PendingOpening(library.id, SwitchKind.Switch))
            }

            it("#369 TC-12: verifies the session exactly once") {
                val library = randomLibrary().copy(isActive = true)
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(library.id, SwitchKind.Switch)

                sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    librarySwitch,
                    TestLibrariesRepository(listOf(library)),
                )

                authRepository.verifySessionCalls shouldBe 1
            }

            it("#369 TC-12: leaves the marker for the opening to clear") {
                val library = randomLibrary().copy(isActive = true)
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(library.id, SwitchKind.Switch)

                sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    librarySwitch,
                    TestLibrariesRepository(listOf(library)),
                )

                librarySwitch.clears shouldBe 0
            }
        }

        context("when a marker is stale and a session is saved") {
            it("#369 TC-13: clears the marker once and opens the signed-in shell") {
                checkAll(staleMarkerKinds()) { kind ->
                    val target = randomLibrary().copy(isActive = false)
                    val other = randomLibrary().copy(isActive = true)
                    val libraries = when (kind) {
                        StaleMarker.NotActive -> listOf(target, other)
                        StaleMarker.Missing -> listOf(other)
                    }
                    val authRepository = TestAuthRepository()
                    authRepository.signedIn.value = true
                    val librarySwitch = TestLibrarySwitch()
                    librarySwitch.pending.value = PendingOpening(target.id, SwitchKind.Switch)

                    val viewModel = sut(
                        TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                        authRepository,
                        librarySwitch,
                        TestLibrariesRepository(libraries),
                    )

                    librarySwitch.clears shouldBe 1
                    viewModel.startDestination.value shouldBe StartDestination.SignedIn
                }
            }
        }

        context("when a marker names the active library and no session is saved") {
            it("#369 TC-14: clears the marker once and opens login") {
                val library = randomLibrary().copy(isActive = true)
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(library.id, SwitchKind.Switch)

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    librarySwitch,
                    TestLibrariesRepository(listOf(library)),
                )

                librarySwitch.clears shouldBe 1
                viewModel.startDestination.value shouldBe StartDestination.Login
            }

            it("#369 TC-14: does not verify a session") {
                val library = randomLibrary().copy(isActive = true)
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(library.id, SwitchKind.Switch)

                sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    librarySwitch,
                    TestLibrariesRepository(listOf(library)),
                )

                authRepository.verifySessionCalls shouldBe 0
            }
        }
    }

    describe("re-sign-in") {

        // #372 TC-5
        context("when no session is stored") {
            it("#372 TC-5: opens re-sign-in when the active library is signed out") {
                val library = randomLibrary().copy(isActive = true, username = "hoon")
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    libraries = TestLibrariesRepository(listOf(library)),
                    sessions = TestLibrarySessions(setOf(library.id)),
                )

                viewModel.startDestination.value shouldBe StartDestination.ReSignIn(library.id)
            }
        }

        context("when a session is stored and only another library is signed out") {
            it("#372 TC-5: opens the signed-in shell, as only the active library decides") {
                val library = randomLibrary().copy(isActive = true, username = "hoon")
                val other = randomLibrary().copy(isActive = false, username = "mum")
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = true

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    libraries = TestLibrariesRepository(listOf(library, other)),
                    sessions = TestLibrarySessions(setOf(other.id)),
                )

                viewModel.startDestination.value shouldBe StartDestination.SignedIn
            }
        }

        // #372 TC-6
        context("when the active library has no username") {
            it("#372 TC-6: opens login, as before") {
                val library = randomLibrary().copy(isActive = true, username = null)
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    libraries = TestLibrariesRepository(listOf(library)),
                )

                viewModel.startDestination.value shouldBe StartDestination.Login
            }
        }

        context("when no library is active") {
            it("#372 TC-6: opens login, as before") {
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    libraries = TestLibrariesRepository(listOf(randomLibrary().copy(isActive = false))),
                )

                viewModel.startDestination.value shouldBe StartDestination.Login
            }
        }

        // #372 TC-7
        context("when a switch to the signed-out active library is pending") {
            it("#372 TC-7: opens the switching screen's Opening stage for it, and leaves the marker alone") {
                val library = randomLibrary().copy(isActive = true, username = "hoon")
                val authRepository = TestAuthRepository()
                authRepository.signedIn.value = false
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(library.id, SwitchKind.Switch)

                val viewModel = sut(
                    TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository,
                    librarySwitch,
                    TestLibrariesRepository(listOf(library)),
                    TestLibrarySessions(setOf(library.id)),
                )

                viewModel.startDestination.value shouldBe
                    StartDestination.SwitchOpening(PendingOpening(library.id, SwitchKind.Switch))
                librarySwitch.clears shouldBe 0
            }
        }

        // #372 TC-8
        context("when the session ends while the app is in use") {
            it("#372 TC-8: names the active library when it has a username") {
                checkAll(Exhaustive.of("hoon", "  hoon  ")) { username ->
                    val library = randomLibrary().copy(isActive = true, username = username)
                    val viewModel = sut(libraries = TestLibrariesRepository(listOf(library)))

                    viewModel.reSignInLibraryId.value shouldBe library.id
                }
            }

            it("#372 TC-8: names nothing when the active library's username is null or blank") {
                checkAll(Exhaustive.of<String?>(null, "", " ")) { username ->
                    val library = randomLibrary().copy(isActive = true, username = username)
                    val viewModel = sut(libraries = TestLibrariesRepository(listOf(library)))

                    viewModel.reSignInLibraryId.value.shouldBeNull()
                }
            }

            it("#372 TC-8: names nothing when no library is active") {
                val viewModel = sut(libraries = TestLibrariesRepository(listOf(randomLibrary().copy(isActive = false))))

                viewModel.reSignInLibraryId.value.shouldBeNull()
            }
        }
    }

    // #374
    describe("#374 removing the library a removal left behind") {

        context("when the pending opening names a library that is no longer active") {
            it("#374 RA-TC-30: removes that library") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val removal = TestLibraryRemoval(libraries)
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)

                sut(
                    serverRepository = TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    librarySwitch = librarySwitch,
                    libraries = libraries,
                    libraryRemoval = removal,
                )

                removal.removeCalls shouldBe listOf(removed.id)
            }

            it("#374 RA-TC-31: holds the start destination at loading until the removal finishes") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val removal = TestLibraryRemoval(libraries).apply { removeGate = CompletableDeferred() }
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)
                val viewModel = sut(
                    serverRepository = TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    librarySwitch = librarySwitch,
                    libraries = libraries,
                    libraryRemoval = removal,
                )

                viewModel.startDestination.value shouldBe StartDestination.Loading

                removal.removeGate?.complete(Unit)

                viewModel.startDestination.value shouldBe StartDestination.Login
            }
        }

        context("when the removed library is still the active one") {
            it("#374 RA-TC-32: removes nothing") {
                val removed = randomLibrary().copy(isActive = true)
                val next = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val removal = TestLibraryRemoval(libraries)
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)

                sut(
                    serverRepository = TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    librarySwitch = librarySwitch,
                    libraries = libraries,
                    libraryRemoval = removal,
                )

                removal.removeCalls shouldBe emptyList()
            }
        }

        context("when the removal throws") {
            it("#374 RA-TC-33: still opens the switch the pending opening asks for") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val pending = PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)
                val librarySwitch = TestLibrarySwitch()
                librarySwitch.pending.value = pending
                val authRepository = TestAuthRepository().apply { signedIn.value = true }
                val throwing = object : LibraryRemoval by TestLibraryRemoval(libraries) {
                    override suspend fun remove(libraryId: String) {
                        throw IllegalStateException("the removal failed")
                    }
                }

                val viewModel = sut(
                    serverRepository = TestServerConfigurationRepository(initialAddress = randomServerAddress()),
                    authRepository = authRepository,
                    librarySwitch = librarySwitch,
                    libraries = libraries,
                    libraryRemoval = throwing,
                )

                viewModel.startDestination.value shouldBe StartDestination.SwitchOpening(pending)
            }
        }
    }

    // #3296
    describe("the deleted-account notice") {

        /** The pending opening a deleted account leaves behind, for [removed] and the library it switched to. */
        fun deletedOpening(removed: Library, target: Library) =
            PendingOpening(target.id, SwitchKind.RemoveActive, removedLibraryId = removed.id, accountDeleted = true)

        /** A launch after a deletion: [opening] pending, [libraries] stored, and a session on the library made active unless [signedIn] is false. */
        fun launching(
            opening: PendingOpening,
            libraries: TestLibrariesRepository,
            librariesSeenByTheApp: LibrariesRepository = libraries,
            removal: LibraryRemoval = TestLibraryRemoval(libraries),
            server: TestServerConfigurationRepository = TestServerConfigurationRepository(initialAddress = randomServerAddress()),
            librarySwitch: TestLibrarySwitch = TestLibrarySwitch(),
            signedIn: Boolean = true,
            restarter: AppRestarter = TestAppRestarter(),
        ): MainViewModel {
            librarySwitch.pending.value = opening
            return sut(
                serverRepository = server,
                authRepository = TestAuthRepository().apply { this.signedIn.value = signedIn },
                librarySwitch = librarySwitch,
                libraries = librariesSeenByTheApp,
                libraryRemoval = removal,
                restarter = restarter,
            )
        }

        context("when another library was made active") {
            // Scenario: account-deletion › Deleting from the active library with another library left
            it("names the deleted library, read before its removal") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))

                launching(deletedOpening(removed, next), libraries).deletedAccountNotice.value shouldBe removed.displayName()
            }

            // Scenario: account-deletion › Deleting from the active library with another library left
            it("removes the deleted library") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val removal = TestLibraryRemoval(libraries)

                launching(deletedOpening(removed, next), libraries, removal = removal)

                removal.removeCalls shouldBe listOf(removed.id)
            }

            // Scenario: account-deletion › Deleting from the active library with another library left
            it("keeps the next library") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))

                launching(deletedOpening(removed, next), libraries)

                libraries.libraries.value shouldBe listOf(next)
            }

            it("leaves the start destination to the switch the pending opening asks for") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val opening = deletedOpening(removed, next)

                launching(opening, libraries).startDestination.value shouldBe StartDestination.SwitchOpening(opening)
            }
        }

        context("when the removal was an ordinary one") {
            it("shows no notice") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val opening = PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)

                launching(opening, libraries).deletedAccountNotice.value.shouldBeNull()
            }

            context("when it removed the only library") {
                it("opens server configuration") {
                    val removed = randomLibrary().copy(isActive = false)
                    val opening = PendingOpening(removed.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)
                    val libraries = TestLibrariesRepository(listOf(removed))
                    val server = TestServerConfigurationRepository(initialAddress = null)

                    launching(opening, libraries, server = server).startDestination.value shouldBe
                        StartDestination.ServerConfiguration
                }

                it("saves no address") {
                    val removed = randomLibrary().copy(isActive = false)
                    val opening = PendingOpening(removed.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)
                    val libraries = TestLibrariesRepository(listOf(removed))
                    val server = TestServerConfigurationRepository(initialAddress = null)

                    launching(opening, libraries, server = server)

                    server.savedAddress.value.shouldBeNull()
                }
            }
        }

        context("when the removed library is still the active one") {
            context("when the deleted account's removal was interrupted") {
                context("when another library was the target") {

                    it("makes the target active") {
                        val removed = randomLibrary().copy(isActive = true)
                        val next = randomLibrary().copy(isActive = false)
                        val libraries = TestLibrariesRepository(listOf(removed, next))

                        launching(deletedOpening(removed, next), libraries)

                        libraries.activations shouldBe listOf(next.id)
                    }

                    it("restarts, so the next launch can remove the deleted library") {
                        val removed = randomLibrary().copy(isActive = true)
                        val next = randomLibrary().copy(isActive = false)
                        val restarter = TestAppRestarter()

                        launching(deletedOpening(removed, next), TestLibrariesRepository(listOf(removed, next)), restarter = restarter)

                        restarter.restarts shouldBe 1
                    }

                    it("removes nothing in this process") {
                        val removed = randomLibrary().copy(isActive = true)
                        val next = randomLibrary().copy(isActive = false)
                        val libraries = TestLibrariesRepository(listOf(removed, next))
                        val removal = TestLibraryRemoval(libraries)

                        launching(deletedOpening(removed, next), libraries, removal = removal)

                        removal.removeCalls.shouldBeEmpty()
                    }

                    context("when the next launch follows") {
                        /** A removal that, like the real one, refuses a library that is still active. */
                        fun guarded(libraries: TestLibrariesRepository) = object : LibraryRemoval by TestLibraryRemoval(libraries) {
                            override suspend fun remove(libraryId: String) {
                                check(libraries.libraries.value.none { it.id == libraryId && it.isActive }) { "the library is active" }
                                libraries.remove(libraryId)
                            }
                        }

                        it("removes the deleted library") {
                            val removed = randomLibrary().copy(isActive = true)
                            val next = randomLibrary().copy(isActive = false)
                            val libraries = TestLibrariesRepository(listOf(removed, next))
                            val librarySwitch = TestLibrarySwitch()
                            launching(deletedOpening(removed, next), libraries, removal = guarded(libraries), librarySwitch = librarySwitch)

                            launching(deletedOpening(removed, next), libraries, removal = guarded(libraries), librarySwitch = librarySwitch)

                            libraries.libraries.value.map { it.id } shouldBe listOf(next.id)
                        }

                        it("names the deleted library in the notice") {
                            val removed = randomLibrary().copy(isActive = true)
                            val next = randomLibrary().copy(isActive = false)
                            val libraries = TestLibrariesRepository(listOf(removed, next))
                            val librarySwitch = TestLibrarySwitch()
                            launching(deletedOpening(removed, next), libraries, removal = guarded(libraries), librarySwitch = librarySwitch)

                            val second = launching(
                                deletedOpening(removed, next),
                                libraries,
                                removal = guarded(libraries),
                                librarySwitch = librarySwitch,
                            )

                            second.deletedAccountNotice.value shouldBe removed.displayName()
                        }
                    }

                    context("when the target can't be made active") {
                        it("doesn't restart") {
                            val removed = randomLibrary().copy(isActive = true)
                            val next = randomLibrary().copy(isActive = false)
                            val libraries = TestLibrariesRepository(listOf(removed, next))
                            // The real setActive swallows a storage failure and leaves the old library active.
                            val swallowing = object : LibrariesRepository by libraries {
                                override suspend fun setActive(libraryId: String) = Unit
                            }
                            val restarter = TestAppRestarter()

                            launching(deletedOpening(removed, next), libraries, librariesSeenByTheApp = swallowing, restarter = restarter)

                            restarter.restarts shouldBe 0
                        }
                    }
                }

                context("when the deleted library was the only one") {

                    it("deactivates every library") {
                        val removed = randomLibrary().copy(isActive = true)
                        val libraries = TestLibrariesRepository(listOf(removed))

                        launching(deletedOpening(removed, removed), libraries, server = TestServerConfigurationRepository())

                        libraries.deactivations shouldBe 1
                    }

                    it("restarts, so the next launch can remove the deleted library") {
                        val removed = randomLibrary().copy(isActive = true)
                        val restarter = TestAppRestarter()

                        launching(
                            deletedOpening(removed, removed),
                            TestLibrariesRepository(listOf(removed)),
                            server = TestServerConfigurationRepository(),
                            restarter = restarter,
                        )

                        restarter.restarts shouldBe 1
                    }

                    it("removes nothing in this process") {
                        val removed = randomLibrary().copy(isActive = true)
                        val libraries = TestLibrariesRepository(listOf(removed))
                        val removal = TestLibraryRemoval(libraries)

                        launching(deletedOpening(removed, removed), libraries, removal = removal, server = TestServerConfigurationRepository())

                        removal.removeCalls.shouldBeEmpty()
                    }
                }
            }

            context("when the removal was an ordinary one") {
                it("shows no notice") {
                    val removed = randomLibrary().copy(isActive = true)
                    val next = randomLibrary().copy(isActive = false)
                    val libraries = TestLibrariesRepository(listOf(removed, next))
                    val opening = PendingOpening(next.id, SwitchKind.RemoveActive, removedLibraryId = removed.id)

                    launching(opening, libraries).deletedAccountNotice.value.shouldBeNull()
                }
            }
        }

        context("when the removal throws") {
            it("shows no notice") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))
                val removal = TestLibraryRemoval(libraries).also { it.removeFailure = IllegalStateException("the removal failed") }

                launching(deletedOpening(removed, removed), libraries, removal = removal).deletedAccountNotice.value
                    .shouldBeNull()
            }

            it("saves no address") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))
                val removal = TestLibraryRemoval(libraries).also { it.removeFailure = IllegalStateException("the removal failed") }
                val server = TestServerConfigurationRepository(initialAddress = null)

                launching(deletedOpening(removed, removed), libraries, removal = removal, server = server)

                server.savedAddress.value.shouldBeNull()
            }
        }

        context("when the removal returns without removing the library") {
            it("shows no notice") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))

                launching(deletedOpening(removed, removed), libraries, removal = TestLibraryRemoval())
                    .deletedAccountNotice.value.shouldBeNull()
            }

            it("saves no address, so the library is not added twice") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))
                val server = TestServerConfigurationRepository(initialAddress = null)

                launching(deletedOpening(removed, removed), libraries, removal = TestLibraryRemoval(), server = server)

                server.savedAddress.value.shouldBeNull()
            }
        }

        context("when the libraries can't be read") {
            it("still opens the switch the pending opening asks for") {
                val removed = randomLibrary().copy(isActive = false)
                val next = randomLibrary().copy(isActive = true)
                val libraries = TestLibrariesRepository(listOf(removed, next))
                val unreadable = object : LibrariesRepository by libraries {
                    override fun getLibrariesFlow(): Flow<List<Library>> = flow { throw IOException("unreadable") }
                }
                val opening = deletedOpening(removed, next)

                launching(opening, libraries, librariesSeenByTheApp = unreadable)
                    .startDestination.value shouldBe StartDestination.SwitchOpening(opening)
            }
        }

        context("when the deleted library was the only one") {
            it("removes the library") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))
                val removal = TestLibraryRemoval(libraries)

                launching(deletedOpening(removed, removed), libraries, removal = removal, server = TestServerConfigurationRepository())

                removal.removeCalls shouldBe listOf(removed.id)
            }

            it("saves the library's address again") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))
                val server = TestServerConfigurationRepository()

                launching(deletedOpening(removed, removed), libraries, server = server)

                server.savedAddress.value shouldBe removed.address
            }

            // Scenario: account-deletion › Deleting from the only library
            it("opens sign-in") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))

                launching(deletedOpening(removed, removed), libraries, server = TestServerConfigurationRepository(), signedIn = false)
                    .startDestination.value shouldBe StartDestination.Login
            }

            // Scenario: account-deletion › Deleting from the only library
            it("shows the notice naming the library") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))

                launching(deletedOpening(removed, removed), libraries, server = TestServerConfigurationRepository())
                    .deletedAccountNotice.value shouldBe removed.displayName()
            }

            it("clears the pending opening, which no switch will use") {
                val removed = randomLibrary().copy(isActive = false)
                val libraries = TestLibrariesRepository(listOf(removed))
                val librarySwitch = TestLibrarySwitch()

                launching(
                    deletedOpening(removed, removed),
                    libraries,
                    server = TestServerConfigurationRepository(),
                    librarySwitch = librarySwitch,
                )

                librarySwitch.clears shouldBe 1
            }
        }
    }
})

/** The ways a saved switch marker can be stale at launch. */
private enum class StaleMarker { NotActive, Missing }
