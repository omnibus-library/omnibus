package com.omnibus.omnibus.feature.libraries.manage

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.omnibus.omnibus.data.auth.AuthDeleteAccountResult
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.TestAuthRepository
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.data.libraries.LibraryRemoval
import com.omnibus.omnibus.data.libraries.LibrarySessions
import com.omnibus.omnibus.data.libraries.LibrarySyncResult
import com.omnibus.omnibus.data.libraries.TestLibrariesRepository
import com.omnibus.omnibus.data.libraries.TestLibraryRemoval
import com.omnibus.omnibus.data.libraries.TestLibrarySessions
import com.omnibus.omnibus.data.libraries.randomLibrary
import com.omnibus.omnibus.feature.libraries.deleteaccount.DeleteAccountError
import com.omnibus.omnibus.feature.libraries.deleteaccount.DeleteAccountState
import com.omnibus.omnibus.feature.libraries.remove.RemoveLibraryState
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.collection
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryDetailViewModelTest : DescribeSpec({

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    afterSpec { Dispatchers.resetMain() }

    fun sut(
        libraryId: String = randomLibrary().id,
        repository: LibrariesRepository = TestLibrariesRepository(),
        persistScope: CoroutineScope = CoroutineScope(UnconfinedTestDispatcher()),
        removal: LibraryRemoval = TestLibraryRemoval(),
        auth: AuthRepository = TestAuthRepository(),
        sessions: LibrarySessions = TestLibrarySessions(),
    ): LibraryDetailViewModel = LibraryDetailViewModel(libraryId, repository, persistScope, removal, auth, sessions)

    describe("the title of a library's detail") {
        context("when the name field has a name") {
            it("TC-8: is the name, trimmed") {
                val state = LibraryDetailUIState(
                    library = randomLibrary().copy(address = "https://a.example:8443"),
                    name = "  Den  ",
                )

                state.title shouldBe "Den"
            }
        }

        context("when the name field is blank") {
            context("when the address states a port") {
                it("TC-8: is the host with that port") {
                    checkAll(Exhaustive.collection(listOf("", "   "))) { blank ->
                        val state = LibraryDetailUIState(
                            library = randomLibrary().copy(address = "https://a.example:8443"),
                            name = blank,
                        )

                        state.title shouldBe "a.example:8443"
                    }
                }
            }

            context("when the address states no port") {
                it("TC-8: is the host") {
                    checkAll(Exhaustive.collection(listOf("", "   "))) { blank ->
                        val state = LibraryDetailUIState(
                            library = randomLibrary().copy(address = "https://a.example"),
                            name = blank,
                        )

                        state.title shouldBe "a.example"
                    }
                }
            }
        }
    }

    describe("typing the name") {
        it("TC-10: keeps the first 40 characters of a 45-character name") {
            val typed = randomString(45..45)
            val vm = sut()

            vm.nameChanged(typed)

            vm.uiState.value.name shouldBe typed.take(40)
        }
    }

    describe("the library's name in the field") {
        context("when the library's username arrives after the reader has typed") {
            it("TC-7: keeps the typed name") {
                val library = randomLibrary().copy(name = "Home", username = null)
                val repository = TestLibrariesRepository(listOf(library))
                val vm = sut(libraryId = library.id, repository = repository)

                vm.nameChanged("Den")
                repository.libraries.update { list -> list.map { it.copy(username = "ana") } }

                vm.uiState.value.name shouldBe "Den"
            }

            it("TC-7: carries the new username on the library") {
                val library = randomLibrary().copy(name = "Home", username = null)
                val repository = TestLibrariesRepository(listOf(library))
                val vm = sut(libraryId = library.id, repository = repository)

                vm.nameChanged("Den")
                repository.libraries.update { list -> list.map { it.copy(username = "ana") } }

                vm.uiState.value.library?.username shouldBe "ana"
            }
        }
    }

    describe("saving the name") {
        context("when another library already has the typed name") {
            it("TC-11: renames this library to the trimmed name") {
                val mine = randomLibrary().copy(name = "Home")
                val other = randomLibrary().copy(name = "Work")
                val repository = TestLibrariesRepository(listOf(mine, other))
                val vm = sut(libraryId = mine.id, repository = repository)

                vm.nameChanged("  Work  ")
                vm.save()

                repository.renames shouldBe listOf(mine.id to "Work")
            }
        }

        context("when the name differs from the stored one only by its spaces") {
            it("TC-12: doesn't rename the library") {
                val library = randomLibrary().copy(name = "Home")
                val repository = TestLibrariesRepository(listOf(library))
                val vm = sut(libraryId = library.id, repository = repository)

                vm.nameChanged(" Home ")
                vm.save()

                repository.renames.shouldBeEmpty()
            }
        }

        context("when the name has changed") {
            it("TC-12: renames the library once, however many saves follow") {
                val library = randomLibrary().copy(name = "Home")
                val repository = TestLibrariesRepository(listOf(library))
                val vm = sut(libraryId = library.id, repository = repository)

                vm.nameChanged("Den")
                vm.save()
                vm.save()

                repository.renames shouldBe listOf(library.id to "Den")
            }
        }

        context("when the view model is cleared right after a change") {
            it("TC-14: still renames the library") {
                val library = randomLibrary().copy(name = "Home")
                val repository = TestLibrariesRepository(listOf(library))
                val store = ViewModelStore()
                val vm = ViewModelProvider.create(
                    store,
                    viewModelFactory {
                        initializer {
                            LibraryDetailViewModel(
                                library.id,
                                repository,
                                CoroutineScope(UnconfinedTestDispatcher()),
                                TestLibraryRemoval(repository),
                                TestAuthRepository(),
                                TestLibrarySessions(),
                            )
                        }
                    },
                )[LibraryDetailViewModel::class]
                vm.nameChanged("Den")

                store.clear()

                repository.renames shouldBe listOf(library.id to "Den")
            }
        }

        context("when the library has been removed from the list") {
            it("TC-16: reports the library as missing") {
                val library = randomLibrary().copy(name = "Home")
                val repository = TestLibrariesRepository(listOf(library))
                val vm = sut(libraryId = library.id, repository = repository)
                repository.libraries.update { list -> list.filterNot { it.id == library.id } }

                vm.uiState.value.isMissing shouldBe true
            }

            it("TC-16: doesn't rename it") {
                val library = randomLibrary().copy(name = "Home")
                val repository = TestLibrariesRepository(listOf(library))
                val vm = sut(libraryId = library.id, repository = repository)
                repository.libraries.update { list -> list.filterNot { it.id == library.id } }

                vm.nameChanged("Den")
                vm.save()

                repository.renames.shouldBeEmpty()
            }
        }
    }

    describe("offering to remove the library") {
        context("when the library is inactive") {
            it("TC-13: offers Remove library") {
                val library = randomLibrary().copy(isActive = false)
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

                vm.uiState.value.canRemove shouldBe true
            }
        }

        context("when the library is active") {
            it("#374 RA-TC-1: offers Remove library") {
                val library = randomLibrary().copy(isActive = true)
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

                vm.uiState.value.canRemove shouldBe true
            }
        }

        context("before the library is read") {
            it("TC-13: doesn't offer Remove library") {
                val vm = sut(repository = TestLibrariesRepository())

                vm.uiState.value.canRemove shouldBe false
            }

            it("TC-13: ignores a tap on Remove library") {
                val vm = sut(repository = TestLibrariesRepository())

                vm.removeClicked()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Hidden
            }
        }
    }

    // #374
    describe("removing the active library") {
        context("when the reader confirms") {
            it("#374 RA-TC-4: asks the switching screen to open, and closes the confirm dialog") {
                val library = randomLibrary().copy(isActive = true)
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

                vm.removeClicked()
                vm.confirmRemove()

                vm.uiState.value.removeActiveRequested shouldBe true
                vm.uiState.value.removeState shouldBe RemoveLibraryState.Hidden
            }

            it("#374 RA-TC-5: syncs nothing") {
                val library = randomLibrary().copy(isActive = true)
                val removal = TestLibraryRemoval()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeClicked()
                vm.confirmRemove()

                removal.syncCalls.shouldBeEmpty()
            }

            it("#374 RA-TC-5: removes nothing") {
                val library = randomLibrary().copy(isActive = true)
                val removal = TestLibraryRemoval()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeClicked()
                vm.confirmRemove()

                removal.removeCalls.shouldBeEmpty()
            }
        }
    }

    describe("cancelling the removal") {
        context("when the confirm dialog is open") {
            it("TC-14: closes it") {
                val library = randomLibrary().copy(isActive = false)
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

                vm.removeClicked()
                vm.cancelRemove()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Hidden
            }

            it("TC-14: syncs and removes nothing") {
                val library = randomLibrary().copy(isActive = false)
                val removal = TestLibraryRemoval()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeClicked()
                vm.cancelRemove()

                removal.syncCalls.shouldBeEmpty()
                removal.removeCalls.shouldBeEmpty()
            }

            it("TC-14: keeps the name the reader typed") {
                val library = randomLibrary().copy(isActive = false, name = "Home")
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

                vm.nameChanged("Den")
                vm.removeClicked()
                vm.cancelRemove()

                vm.uiState.value.name shouldBe "Den"
            }
        }

        context("when the sync failed") {
            it("TC-14: closes the failure dialog") {
                val library = randomLibrary().copy(isActive = false)
                val removal = TestLibraryRemoval().also { it.syncResult = LibrarySyncResult.Failed }
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )
                vm.removeClicked()
                vm.confirmRemove()

                vm.cancelRemove()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Hidden
            }
        }
    }

    describe("removing the library") {
        context("when the sync is still running") {
            it("TC-15: shows Syncing") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<LibrarySyncResult>()
                val removal = TestLibraryRemoval().also { it.syncGate = gate }
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeClicked()
                vm.confirmRemove()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Syncing
            }

            it("TC-15: removes nothing yet") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<LibrarySyncResult>()
                val removal = TestLibraryRemoval().also { it.syncGate = gate }
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeClicked()
                vm.confirmRemove()

                removal.removeCalls.shouldBeEmpty()
            }
        }

        context("when the sync is accepted") {
            it("TC-15: removes the library once") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<LibrarySyncResult>()
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository).also { it.syncGate = gate }
                val vm = sut(libraryId = library.id, repository = repository, removal = removal)
                vm.removeClicked()
                vm.confirmRemove()

                gate.complete(LibrarySyncResult.Synced)

                removal.removeCalls shouldBe listOf(library.id)
            }

            it("TC-15: reports the library as missing") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<LibrarySyncResult>()
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository).also { it.syncGate = gate }
                val vm = sut(libraryId = library.id, repository = repository, removal = removal)
                vm.removeClicked()
                vm.confirmRemove()

                gate.complete(LibrarySyncResult.Synced)

                vm.uiState.value.isMissing shouldBe true
            }
        }

        context("while the sync is running or the removal is running") {
            it("TC-16: ignores every other action while syncing") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<LibrarySyncResult>()
                val removal = TestLibraryRemoval().also { it.syncGate = gate }
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )
                vm.removeClicked()
                vm.confirmRemove()

                vm.confirmRemove()
                vm.cancelRemove()
                vm.removeAnyway()
                vm.removeClicked()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Syncing
                removal.syncCalls shouldBe listOf(library.id)
                removal.removeCalls.shouldBeEmpty()
            }

            it("TC-16: ignores every other action while removing anyway") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val gate = CompletableDeferred<Unit>()
                val removal = TestLibraryRemoval(repository).also {
                    it.syncResult = LibrarySyncResult.Failed
                    it.removeGate = gate
                }
                val vm = sut(libraryId = library.id, repository = repository, removal = removal)
                vm.removeClicked()
                vm.confirmRemove()
                vm.removeAnyway()

                vm.confirmRemove()
                vm.cancelRemove()
                vm.removeAnyway()
                vm.removeClicked()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.RemovingAnyway
                removal.syncCalls shouldBe listOf(library.id)
                removal.removeCalls shouldBe listOf(library.id)
            }
        }

        context("when the sync fails") {
            it("TC-17: shows the failure") {
                val library = randomLibrary().copy(isActive = false)
                val removal = TestLibraryRemoval().also { it.syncResult = LibrarySyncResult.Failed }
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeClicked()
                vm.confirmRemove()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.SyncFailed
            }

            it("TC-17: removes nothing and keeps the library in the list") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository).also { it.syncResult = LibrarySyncResult.Failed }
                val vm = sut(libraryId = library.id, repository = repository, removal = removal)

                vm.removeClicked()
                vm.confirmRemove()

                removal.removeCalls.shouldBeEmpty()
                repository.libraries.value shouldBe listOf(library)
            }
        }

        context("when the reader removes the library anyway") {
            it("TC-18: removes the library once and reports it missing") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository).also { it.syncResult = LibrarySyncResult.Failed }
                val vm = sut(libraryId = library.id, repository = repository, removal = removal)
                vm.removeClicked()
                vm.confirmRemove()

                vm.removeAnyway()

                removal.removeCalls shouldBe listOf(library.id)
                vm.uiState.value.isMissing shouldBe true
            }

            it("TC-18: is ignored from the confirm dialog") {
                val library = randomLibrary().copy(isActive = false)
                val removal = TestLibraryRemoval()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )
                vm.removeClicked()

                vm.removeAnyway()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Confirming
                removal.removeCalls.shouldBeEmpty()
            }

            it("TC-18: is ignored from the start") {
                val library = randomLibrary().copy(isActive = false)
                val removal = TestLibraryRemoval()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    removal = removal,
                )

                vm.removeAnyway()

                vm.uiState.value.removeState shouldBe RemoveLibraryState.Hidden
                removal.removeCalls.shouldBeEmpty()
            }
        }

        context("when the view model is cleared while the sync runs") {
            it("TC-19: still removes the library once the sync is accepted") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<LibrarySyncResult>()
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository).also { it.syncGate = gate }
                val store = ViewModelStore()
                val vm = ViewModelProvider.create(
                    store,
                    viewModelFactory {
                        initializer {
                            LibraryDetailViewModel(
                                library.id,
                                repository,
                                CoroutineScope(UnconfinedTestDispatcher()),
                                removal,
                                TestAuthRepository(),
                                TestLibrarySessions(),
                            )
                        }
                    },
                )[LibraryDetailViewModel::class]
                vm.removeClicked()
                vm.confirmRemove()

                store.clear()
                gate.complete(LibrarySyncResult.Synced)

                removal.removeCalls shouldBe listOf(library.id)
            }
        }
    }

    // #3296
    /** The view model of [library], with the delete dialog open and a password typed. */
    fun confirming(
        library: Library = randomLibrary().copy(isActive = false),
        repository: TestLibrariesRepository = TestLibrariesRepository(listOf(library)),
        removal: TestLibraryRemoval = TestLibraryRemoval(repository),
        auth: TestAuthRepository = TestAuthRepository(),
    ): LibraryDetailViewModel {
        val vm = sut(libraryId = library.id, repository = repository, removal = removal, auth = auth)
        vm.deleteAccountClicked()
        vm.deletePasswordChanged(randomString())
        return vm
    }

    describe("offering to delete the account") {
        context("when the library is read and signed in") {
            it("offers Delete account, for an inactive library and for the active one") {
                checkAll(Exhaustive.of(false, true)) { active ->
                    val library = randomLibrary().copy(isActive = active)
                    val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

                    vm.uiState.value.canDeleteAccount shouldBe true
                }
            }

            it("stops offering it once the library's session ends") {
                val library = randomLibrary()
                val sessions = TestLibrarySessions()
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)), sessions = sessions)

                sessions.signedOut.value = setOf(library.id)

                vm.uiState.value.canDeleteAccount shouldBe false
            }
        }

        context("when the library is signed out") {
            it("doesn't offer Delete account, and ignores a tap on it") {
                val library = randomLibrary()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    sessions = TestLibrarySessions(setOf(library.id)),
                )

                vm.deleteAccountClicked()

                vm.uiState.value.canDeleteAccount shouldBe false
                vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
            }
        }

        context("before the library is read") {
            it("doesn't offer Delete account, and ignores a tap on it") {
                val vm = sut(repository = TestLibrariesRepository())

                vm.deleteAccountClicked()

                vm.uiState.value.canDeleteAccount shouldBe false
                vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
            }
        }

        context("when another library is signed out") {
            it("still offers Delete account") {
                val library = randomLibrary()
                val vm = sut(
                    libraryId = library.id,
                    repository = TestLibrariesRepository(listOf(library)),
                    sessions = TestLibrarySessions(setOf(randomString())),
                )

                vm.uiState.value.canDeleteAccount shouldBe true
            }
        }
    }

    describe("opening the delete dialog") {
        it("opens it empty, with no error") {
            val library = randomLibrary()
            val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))

            vm.deleteAccountClicked()

            vm.uiState.value.deleteState shouldBe DeleteAccountState.Confirming()
        }
    }

    describe("typing the password") {
        it("keeps what is typed") {
            val library = randomLibrary()
            val password = randomString()
            val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)))
            vm.deleteAccountClicked()

            vm.deletePasswordChanged(password)

            vm.uiState.value.deleteState shouldBe DeleteAccountState.Confirming(password)
        }

        it("is ignored while the dialog is closed") {
            val vm = sut(repository = TestLibrariesRepository())

            vm.deletePasswordChanged(randomString())

            vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
        }
    }

    describe("cancelling the delete") {
        context("when the dialog is open") {
            // Scenario: account-deletion › Reader cancels
            it("closes it") {
                val vm = confirming()

                vm.cancelDeleteAccount()

                vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
            }

            // Scenario: account-deletion › Reader cancels
            it("sends no request and removes nothing") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository()
                val vm = confirming(library, repository, removal, auth)

                vm.cancelDeleteAccount()

                auth.deleteAccountAttempts.shouldBeEmpty()
                removal.removeCalls.shouldBeEmpty()
                repository.libraries.value shouldBe listOf(library)
            }
        }

        context("while the account is being deleted") {
            it("is ignored") {
                val auth = TestAuthRepository().also { it.deleteAccountGate = CompletableDeferred() }
                val vm = confirming(auth = auth)
                vm.confirmDeleteAccount()

                vm.cancelDeleteAccount()

                vm.uiState.value.deleteState.isDeleting shouldBe true
            }
        }
    }

    describe("confirming the delete") {
        context("when no password is typed") {
            it("sends nothing") {
                val library = randomLibrary()
                val auth = TestAuthRepository()
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)), auth = auth)
                vm.deleteAccountClicked()

                vm.confirmDeleteAccount()

                auth.deleteAccountAttempts.shouldBeEmpty()
                vm.uiState.value.deleteState shouldBe DeleteAccountState.Confirming()
            }
        }

        context("when the request is running") {
            it("shows Deleting with the typed password") {
                val library = randomLibrary()
                val password = randomString()
                val auth = TestAuthRepository().also { it.deleteAccountGate = CompletableDeferred() }
                val vm = sut(libraryId = library.id, repository = TestLibrariesRepository(listOf(library)), auth = auth)
                vm.deleteAccountClicked()
                vm.deletePasswordChanged(password)

                vm.confirmDeleteAccount()

                vm.uiState.value.deleteState shouldBe DeleteAccountState.Deleting(password)
            }

            it("sends one request, for the library on screen and not the active one") {
                val active = randomLibrary().copy(isActive = true)
                val shown = randomLibrary().copy(isActive = false)
                val password = randomString()
                val auth = TestAuthRepository().also { it.deleteAccountGate = CompletableDeferred() }
                val vm = sut(
                    libraryId = shown.id,
                    repository = TestLibrariesRepository(listOf(active, shown)),
                    auth = auth,
                )
                vm.deleteAccountClicked()
                vm.deletePasswordChanged(password)

                vm.confirmDeleteAccount()
                vm.confirmDeleteAccount()

                auth.deleteAccountAttempts shouldBe listOf(shown.id to password)
            }
        }

        context("when the view model is cleared while the request runs") {
            it("still removes the library once the account is deleted") {
                val library = randomLibrary().copy(isActive = false)
                val gate = CompletableDeferred<Unit>()
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also {
                    it.deleteAccountGate = gate
                    it.deleteAccountResult = AuthDeleteAccountResult.Deleted
                }
                val store = ViewModelStore()
                val vm = ViewModelProvider.create(
                    store,
                    viewModelFactory {
                        initializer {
                            LibraryDetailViewModel(
                                library.id,
                                repository,
                                CoroutineScope(UnconfinedTestDispatcher()),
                                removal,
                                auth,
                                TestLibrarySessions(),
                            )
                        }
                    },
                )[LibraryDetailViewModel::class]
                vm.deleteAccountClicked()
                vm.deletePasswordChanged(randomString())
                vm.confirmDeleteAccount()

                store.clear()
                gate.complete(Unit)

                removal.removeCalls shouldBe listOf(library.id)
            }
        }
    }

    describe("a refused delete") {
        context("when the password is wrong") {
            // Scenario: account-deletion › Wrong password in the app
            it("keeps the dialog open and shows the error, with the typed password") {
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.IncorrectPassword }
                val vm = confirming(auth = auth)
                val password = (vm.uiState.value.deleteState as DeleteAccountState.Confirming).password

                vm.confirmDeleteAccount()

                vm.uiState.value.deleteState shouldBe
                    DeleteAccountState.Confirming(password, DeleteAccountError.IncorrectPassword)
            }

            // Scenario: account-deletion › Wrong password in the app
            it("removes nothing locally and keeps the library") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.IncorrectPassword }
                val vm = confirming(library, repository, removal, auth)

                vm.confirmDeleteAccount()

                removal.removeCalls.shouldBeEmpty()
                repository.libraries.value shouldBe listOf(library)
                vm.uiState.value.deleteActiveRequested shouldBe false
            }
        }

        context("when the account is locked") {
            // Scenario: account-deletion › Locked account in the app
            it("shows the wait in whole minutes") {
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Locked(600) }
                val vm = confirming(auth = auth)

                vm.confirmDeleteAccount()

                (vm.uiState.value.deleteState as DeleteAccountState.Confirming).error shouldBe
                    DeleteAccountError.Locked(10)
            }
        }

        context("when the server's only administrator deletes") {
            // Scenario: account-deletion › Last admin in the app
            it("shows the last administrator refusal") {
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.LastAdmin }
                val vm = confirming(auth = auth)

                vm.confirmDeleteAccount()

                (vm.uiState.value.deleteState as DeleteAccountState.Confirming).error shouldBe
                    DeleteAccountError.LastAdmin
            }
        }

        context("when the response is lost") {
            // Scenario: account-deletion › Response lost after the server deleted the account
            it("keeps the dialog open with the unreachable error and removes nothing") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Unreachable }
                val vm = confirming(library, repository, removal, auth)

                vm.confirmDeleteAccount()

                (vm.uiState.value.deleteState as DeleteAccountState.Confirming).error shouldBe
                    DeleteAccountError.Unreachable
                removal.removeCalls.shouldBeEmpty()
            }
        }

        it("shows the matching error for the other refusals") {
            val cases = listOf(
                AuthDeleteAccountResult.TooManyAttempts to DeleteAccountError.TooManyAttempts,
                AuthDeleteAccountResult.ServerError to DeleteAccountError.ServerError,
            )
            checkAll(Exhaustive.collection(cases)) { (result, error) ->
                val auth = TestAuthRepository().also { it.deleteAccountResult = result }
                val vm = confirming(auth = auth)

                vm.confirmDeleteAccount()

                (vm.uiState.value.deleteState as DeleteAccountState.Confirming).error shouldBe error
            }
        }

        context("after a refusal") {
            it("keeps the error while the reader types") {
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.IncorrectPassword }
                val vm = confirming(auth = auth)
                vm.confirmDeleteAccount()

                vm.deletePasswordChanged(randomString())

                (vm.uiState.value.deleteState as DeleteAccountState.Confirming).error shouldBe
                    DeleteAccountError.IncorrectPassword
            }

            it("clears the error at the next Delete tap") {
                val auth = TestAuthRepository().also {
                    it.deleteAccountResult = AuthDeleteAccountResult.IncorrectPassword
                }
                val vm = confirming(auth = auth)
                vm.confirmDeleteAccount()
                auth.deleteAccountGate = CompletableDeferred()

                vm.confirmDeleteAccount()

                vm.uiState.value.deleteState.isDeleting shouldBe true
            }
        }
    }

    describe("a session that has ended") {
        context("when the server answers that the session is gone") {
            it("closes the dialog and removes nothing") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.SessionEnded }
                val vm = confirming(library, repository, removal, auth)

                vm.confirmDeleteAccount()

                vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
                removal.removeCalls.shouldBeEmpty()
            }
        }
    }

    describe("a deleted account") {
        context("when the library is inactive") {
            // Scenario: account-deletion › Deleting from an inactive library
            it("removes that library only, and leaves the active one in the list") {
                val active = randomLibrary().copy(isActive = true)
                val inactive = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(active, inactive))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Deleted }
                val vm = confirming(inactive, repository, removal, auth)

                vm.confirmDeleteAccount()

                removal.removeCalls shouldBe listOf(inactive.id)
                repository.libraries.value shouldBe listOf(active)
                vm.uiState.value.deleteActiveRequested shouldBe false
            }

            // Scenario: account-deletion › Deleting from an inactive library
            it("never syncs the library first") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Deleted }
                val vm = confirming(library, repository, removal, auth)

                vm.confirmDeleteAccount()

                removal.syncCalls.shouldBeEmpty()
            }

            it("reports the library as missing, so the screen leaves") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Deleted }
                val vm = confirming(library, repository, auth = auth)

                vm.confirmDeleteAccount()

                vm.uiState.value.isMissing shouldBe true
            }

            it("closes the dialog when the removal fails, rather than leaving it deleting") {
                val library = randomLibrary().copy(isActive = false)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository).also { it.removeFailure = IllegalStateException("disk full") }
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Deleted }
                val vm = confirming(library, repository, removal, auth)

                vm.confirmDeleteAccount()

                vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
            }
        }

        context("when the library is active") {
            it("removes nothing here, closes the dialog and asks the switching screen to open") {
                val library = randomLibrary().copy(isActive = true)
                val repository = TestLibrariesRepository(listOf(library))
                val removal = TestLibraryRemoval(repository)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Deleted }
                val vm = confirming(library, repository, removal, auth)

                vm.confirmDeleteAccount()

                removal.removeCalls.shouldBeEmpty()
                removal.syncCalls.shouldBeEmpty()
                vm.uiState.value.deleteState shouldBe DeleteAccountState.Hidden
                vm.uiState.value.deleteActiveRequested shouldBe true
            }

            it("clears the request once the screen has handled it") {
                val library = randomLibrary().copy(isActive = true)
                val auth = TestAuthRepository().also { it.deleteAccountResult = AuthDeleteAccountResult.Deleted }
                val vm = confirming(library, auth = auth)
                vm.confirmDeleteAccount()

                vm.deleteActiveHandled()

                vm.uiState.value.deleteActiveRequested shouldBe false
            }
        }
    }
})
