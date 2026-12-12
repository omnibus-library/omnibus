package com.omnibus.omnibus.feature.libraries.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.auth.AuthDeleteAccountResult
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.SignOutHold
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.libraries.LibraryHost
import com.omnibus.omnibus.data.libraries.LibraryRemoval
import com.omnibus.omnibus.data.libraries.LibrarySyncResult
import com.omnibus.omnibus.data.libraries.local.LibraryTokenStore
import com.omnibus.omnibus.di.ApplicationScope
import com.omnibus.omnibus.feature.libraries.deleteaccount.DeleteAccountError
import com.omnibus.omnibus.feature.libraries.deleteaccount.DeleteAccountState
import com.omnibus.omnibus.feature.libraries.deleteaccount.lockedMinutes
import com.omnibus.omnibus.feature.libraries.remove.RemoveLibraryState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What a library's detail screen shows.
 *
 * @property library The library, or null until the list has been read.
 * @property name The name field's current value.
 * @property isMissing Whether the list was read and has no such library, so the screen should leave.
 * @property removeState Where removing the library has got to.
 * @property removeActiveRequested Set when the reader confirmed removing the active library, until the screen has
 * opened the switching screen (#374).
 * @property deleteState Where deleting the account on this library's server has got to.
 * @property deleteActiveRequested Set when the active library's account was deleted, until the screen has opened the
 * switching screen to remove the library.
 * @property hasSession Whether the library is known to hold a token, so there is an account to delete from here.
 */
data class LibraryDetailUIState(
    val library: Library? = null,
    val name: String = "",
    val isMissing: Boolean = false,
    val removeState: RemoveLibraryState = RemoveLibraryState.Hidden,
    val removeActiveRequested: Boolean = false, // #374
    val deleteState: DeleteAccountState = DeleteAccountState.Hidden,
    val deleteActiveRequested: Boolean = false,
    val hasSession: Boolean = false,
) {
    /** Whether Remove library is offered: for every library once read. The active one is removed on the switching screen (#374). */
    val canRemove: Boolean
        get() = library != null

    /** Whether Delete account is offered: once the library is read and its token is known to be there. */
    val canDeleteAccount: Boolean
        get() = library != null && hasSession

    /** The server's host, with its port when the address states one. Empty until the library is read. */
    val host: String
        get() = library?.let { LibraryHost.of(it.address) }.orEmpty()

    /** The title: the field trimmed, or the host (with its port) when that is blank. Empty until the library is read. */
    val title: String
        get() = name.trim().ifBlank { host }
}

/**
 * Owns one library's detail screen: its name field, saved when the reader leaves. Saving runs on the application
 * scope, so a save outlives the screen.
 *
 * @property persistScope Runs the saves, a removal and an account deletion, so they finish even after this view model
 * is cleared.
 */
@HiltViewModel(assistedFactory = LibraryDetailViewModel.Factory::class)
class LibraryDetailViewModel @AssistedInject constructor(
    @Assisted private val libraryId: String,
    private val libraries: LibrariesRepository,
    @param:ApplicationScope private val persistScope: CoroutineScope,
    private val removal: LibraryRemoval,
    private val auth: AuthRepository,
    private val tokens: LibraryTokenStore,
    private val signOutHold: SignOutHold,
) : ViewModel() {

    /** Creates the view model for one library. */
    @AssistedFactory
    interface Factory {
        fun create(libraryId: String): LibraryDetailViewModel
    }

    private val _uiState = MutableStateFlow(LibraryDetailUIState())

    /** The screen's state. */
    val uiState: StateFlow<LibraryDetailUIState> = _uiState.asStateFlow()

    /** The name as stored, or as last saved. Null until the library is first read. */
    private var savedName: String? = null

    init {
        viewModelScope.launch {
            // A failed read keeps what is shown; only a readable list without the library marks it missing.
            libraries.getLibrariesFlow().catch { }.collect { list ->
                val library = list.firstOrNull { it.id == libraryId }
                if (library == null) {
                    _uiState.update { it.copy(isMissing = true) }
                    return@collect
                }
                if (savedName == null) {
                    savedName = library.name
                    _uiState.update { it.copy(library = library, name = library.name) }
                } else {
                    // Never overwrite what the reader typed.
                    _uiState.update { it.copy(library = library) }
                }
            }
        }
        viewModelScope.launch {
            // Until the token is read, or when it can't be, there is no session to delete from, so nothing is offered.
            tokens.getTokenFlow(libraryId).catch { }.collect { token ->
                _uiState.update { it.copy(hasSession = !token.isNullOrBlank()) }
            }
        }
    }

    /** Sets the name field, cut to the name limit. */
    fun nameChanged(name: String) {
        _uiState.update { it.copy(name = name.capLibraryName()) }
    }

    /** Saves the name field when it differs from the stored name. Repeated calls with no change do nothing. */
    fun save() {
        val stored = savedName ?: return
        val state = _uiState.value
        if (state.isMissing) return
        val cleaned = state.name.trim().capLibraryName()
        if (cleaned == stored) return
        savedName = cleaned
        persistScope.launch { libraries.rename(libraryId, cleaned) }
    }

    /** Opens the confirm dialog, for a library that can be removed. */
    fun removeClicked() {
        val state = _uiState.value
        if (!state.canRemove || state.removeState != RemoveLibraryState.Hidden) return
        setRemoveState(RemoveLibraryState.Confirming)
    }

    /** Closes the confirm or failure dialog without removing anything. Ignored while a removal runs. */
    fun cancelRemove() {
        val state = _uiState.value.removeState
        if (state == RemoveLibraryState.Confirming || state == RemoveLibraryState.SyncFailed) {
            setRemoveState(RemoveLibraryState.Hidden)
        }
    }

    /** Syncs the library for the confirmed removal, then removes it, or offers Remove anyway when the sync fails. */
    fun confirmRemove() {
        if (_uiState.value.removeState != RemoveLibraryState.Confirming) return
        // #374: the active library is removed on the switching screen, after a restart; nothing is synced or removed here.
        if (_uiState.value.library?.isActive == true) {
            _uiState.update { it.copy(removeState = RemoveLibraryState.Hidden, removeActiveRequested = true) }
            return
        }
        setRemoveState(RemoveLibraryState.Syncing)
        persistScope.launch {
            when (removal.sync(libraryId)) {
                LibrarySyncResult.Synced -> remove()
                LibrarySyncResult.Failed -> setRemoveState(RemoveLibraryState.SyncFailed)
            }
        }
    }

    // #374
    /** Called once the screen has opened the switching screen for the active library's removal. */
    fun removeActiveHandled() {
        _uiState.update { it.copy(removeActiveRequested = false) }
    }

    /** Removes the library without its sync, after the sync failed and the reader chose to. */
    fun removeAnyway() {
        if (_uiState.value.removeState != RemoveLibraryState.SyncFailed) return
        setRemoveState(RemoveLibraryState.RemovingAnyway)
        persistScope.launch { remove() }
    }

    /** Removes the library. The libraries flow then drops it, and the screen leaves. A failure closes the dialog. */
    private suspend fun remove() {
        if (!removeLibrary()) setRemoveState(RemoveLibraryState.Hidden)
    }

    /** Removes the library. False when that throws. */
    private suspend fun removeLibrary(): Boolean =
        try {
            removal.remove(libraryId)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            false
        }

    /** Opens the delete dialog, for a library whose session is live. */
    fun deleteAccountClicked() {
        val state = _uiState.value
        if (!state.canDeleteAccount || state.deleteState != DeleteAccountState.Hidden) return
        setDeleteState(DeleteAccountState.Confirming())
    }

    /** Sets the password field. A refusal already showing stays until the next Delete tap. */
    fun deletePasswordChanged(password: String) {
        val state = _uiState.value.deleteState as? DeleteAccountState.Confirming ?: return
        setDeleteState(state.copy(password = password))
    }

    /** Closes the dialog without sending anything. Ignored while the request runs. */
    fun cancelDeleteAccount() {
        if (_uiState.value.deleteState is DeleteAccountState.Confirming) setDeleteState(DeleteAccountState.Hidden)
    }

    /** Deletes the account on this library's server, then removes the library, or shows why the server refused. */
    fun confirmDeleteAccount() {
        val state = _uiState.value.deleteState as? DeleteAccountState.Confirming ?: return
        if (!state.canDelete) return
        // The active library's token is invalidated by any 401 until it is removed, which must not take the reader to sign-in.
        if (_uiState.value.library?.isActive == true) signOutHold.hold()
        setDeleteState(DeleteAccountState.Deleting(state.password))
        persistScope.launch { finishDelete(state.password, auth.deleteAccount(libraryId, state.password)) }
    }

    /** Called once the screen has opened the switching screen for the active library's deleted account. */
    fun deleteActiveHandled() {
        signOutHold.release()
        _uiState.update { it.copy(deleteActiveRequested = false) }
    }

    private suspend fun finishDelete(password: String, result: AuthDeleteAccountResult) {
        val refusal = when (result) {
            AuthDeleteAccountResult.Deleted -> return afterDeleted()
            // The repository has already cleared the token, so the library has no session and the button hides.
            AuthDeleteAccountResult.SessionEnded -> return refused(DeleteAccountState.Hidden)
            AuthDeleteAccountResult.IncorrectPassword -> DeleteAccountError.IncorrectPassword
            is AuthDeleteAccountResult.Locked -> DeleteAccountError.Locked(lockedMinutes(result.retryAfterSeconds))
            AuthDeleteAccountResult.TooManyAttempts -> DeleteAccountError.TooManyAttempts
            AuthDeleteAccountResult.LastAdmin -> DeleteAccountError.LastAdmin
            AuthDeleteAccountResult.Unreachable -> DeleteAccountError.Unreachable
            AuthDeleteAccountResult.ServerError -> DeleteAccountError.ServerError
        }
        refused(DeleteAccountState.Confirming(password, refusal))
    }

    /** The account is still there, so sign-outs may redirect to sign-in again. */
    private fun refused(state: DeleteAccountState) {
        signOutHold.release()
        setDeleteState(state)
    }

    /**
     * The server deleted the account. An inactive library loses its token and is removed here, without its sync, and the
     * screen leaves when the list drops it. The active one is removed on the switching screen, after a restart, and the
     * hold on sign-outs stays until the screen has opened it.
     */
    private suspend fun afterDeleted() {
        if (_uiState.value.library?.isActive == true) {
            _uiState.update { it.copy(deleteState = DeleteAccountState.Hidden, deleteActiveRequested = true) }
            return
        }
        // The removal swallows storage failures, so the token goes first: a library left behind holds nothing of the account.
        clearToken()
        removeLibrary()
        setDeleteState(DeleteAccountState.Hidden)
    }

    /** Clears the library's token. A failure is ignored: the removal that follows deletes the token as well. */
    private suspend fun clearToken() {
        try {
            tokens.clear(libraryId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Nothing to do: the removal that follows deletes the token as well.
        }
    }

    private fun setDeleteState(state: DeleteAccountState) {
        _uiState.update { it.copy(deleteState = state) }
    }

    private fun setRemoveState(state: RemoveLibraryState) {
        _uiState.update { it.copy(removeState = state) }
    }

    override fun onCleared() {
        // The hold only covers a deletion this screen is running, so it can't outlive the screen.
        signOutHold.release()
        save()
    }
}
