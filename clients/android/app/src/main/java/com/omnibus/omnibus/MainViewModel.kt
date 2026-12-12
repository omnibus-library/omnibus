package com.omnibus.omnibus

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.SignOutHold
import com.omnibus.omnibus.data.configuration.ServerConfigurationRepository
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.libraries.LibraryRemoval
import com.omnibus.omnibus.data.libraries.LibrarySessions
import com.omnibus.omnibus.data.libraries.LibrarySwitch
import com.omnibus.omnibus.data.libraries.PendingOpening
import com.omnibus.omnibus.di.AppRestarter
import com.omnibus.omnibus.feature.libraries.displayName
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Decides which screen the app opens on.
 *
 * The saved server configuration is read once at launch. It is deliberately not observed after
 * that, so saving or changing the server later never changes [startDestination]. The session is
 * observed only so a session that ends returns to login, or to re-sign-in when the active library
 * has a username (#372; see [reSignInLibraryId]).
 *
 * A pending opening that names a removed library (#374) removes it before the start destination is decided. When that
 * library's account was deleted, it also sets [deletedAccountNotice], and with no library left it saves the library's
 * address again, so the app opens on sign-in for that server rather than on Connect.
 */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val serverConfigRepo: ServerConfigurationRepository,
    authRepository: AuthRepository,
    librarySwitch: LibrarySwitch,
    private val libraries: LibrariesRepository,
    sessions: LibrarySessions, // #372
    private val libraryRemoval: LibraryRemoval, // #374
    signOutHold: SignOutHold,
    private val restarter: AppRestarter,
) : ViewModel() {

    /** Whether a session end is held back from sign-in, while the active library's account is deleted. */
    val signOutHeld: StateFlow<Boolean> = signOutHold.held

    private val _deletedAccountNotice = MutableStateFlow<String?>(null)

    /**
     * The display name of the library whose account was deleted before this launch, until the notice for it has been
     * shown. Null when there is nothing to tell the reader.
     */
    val deletedAccountNotice: StateFlow<String?> = _deletedAccountNotice.asStateFlow()

    /** Called once the notice has been shown, so it isn't shown again. */
    fun deletedAccountNoticeShown() {
        _deletedAccountNotice.value = null
    }

    /** [StartDestination.Loading] until the saved server, the session and the pending opening have all been read. */
    val startDestination: StateFlow<StartDestination> = flow {
        // #374: a removal of the library that was active finishes here, in the new process, before any screen or cover
        // cache opens. Only once the removed library is no longer active, so it never runs on the library in use.
        librarySwitch.getPendingOpeningFlow().first()?.let { removeLeftBehind(it) }
        emitAll(
            combine(
                serverConfigRepo.getSavedServerConfigFlow(),
                authRepository.isSignedIn,
                librarySwitch.getPendingOpeningFlow(),
                libraries.getActiveLibraryFlow(),
                sessions.getSignedOutLibraryIdsFlow(), // #372
            ) { serverAddress, signedIn, pending, active, signedOut ->
                val signedOutActive = active?.id?.takeIf { it in signedOut } // #372
                val destination = when {
                    serverAddress.isNullOrBlank() -> StartDestination.ServerConfiguration
                    // #369: a restart for a switch reopens on the switching screen, once the target is the active library.
                    // #372: a switch to a signed-out library gets the same Opening stage, then lands on re-sign-in.
                    pending != null && pending.libraryId == active?.id && (signedIn || signedOutActive != null) ->
                        StartDestination.SwitchOpening(pending)
                    signedIn -> StartDestination.SignedIn
                    signedOutActive != null -> StartDestination.ReSignIn(signedOutActive) // #372
                    else -> StartDestination.Login
                }
                destination to pending
            },
        )
    }
        .take(1)
        // A marker this launch doesn't use is stale (wrong library, signed out, no server): clear it so it never fires later.
        .onEach { (destination, pending) ->
            if (pending != null && destination !is StartDestination.SwitchOpening) librarySwitch.clearPendingOpening()
        }
        .map { (destination, _) -> destination }
        // An unreadable store is treated as "not configured" so the user can set a server up again.
        .catch { emit(StartDestination.ServerConfiguration) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = StartDestination.Loading,
        )

    /**
     * Removes the library [pending] says a removal left behind. For a deleted account it then sets
     * [deletedAccountNotice], and when no library is left it saves the library's address again, so the app opens on
     * sign-in for that server. A library that is still active is only removed by a later launch, since the active library
     * is cached for the process; see [finishInterruptedSwitch]. A failure is logged and leaves everything as it was.
     */
    private suspend fun removeLeftBehind(pending: PendingOpening) {
        val removedId = pending.removedLibraryId ?: return
        try {
            if (libraries.getActiveLibraryFlow().first()?.id == removedId) {
                if (pending.accountDeleted) finishInterruptedSwitch(pending, removedId)
                return
            }
            // Read before the removal, which deletes the row.
            val removed = if (pending.accountDeleted) libraries.getLibrariesFlow().first().firstOrNull { it.id == removedId } else null
            libraryRemoval.remove(removedId)
            // A removal that returns without throwing can still have left the row, which then isn't a deleted library to announce.
            if (removed != null && libraries.getLibrariesFlow().first().none { it.id == removedId }) {
                _deletedAccountNotice.value = removed.displayName()
                if (libraries.getActiveLibraryFlow().first() == null) serverConfigRepo.saveServerConfig(removed.address)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e(TAG, "Unable to remove the library left by a removal", error)
        }
    }

    /**
     * A deleted account's switch died before it left the library, and its token is already gone, so leaving things would
     * strand the reader on re-sign-in for an account that no longer exists. This moves off the library and restarts, so the
     * next launch removes it the normal way. It restarts only if the move worked, so a move that failed can't loop.
     */
    private suspend fun finishInterruptedSwitch(pending: PendingOpening, removedId: String) {
        if (pending.libraryId == removedId) libraries.deactivateAll() else libraries.setActive(pending.libraryId)
        if (libraries.getActiveLibraryFlow().first()?.id != removedId) restarter.restart()
    }

    /**
     * Whether a session is stored, or null until that has been read.
     *
     * Null is not signed out. Treating it as false would send the shell back to login on a cold start.
     */
    val isSignedIn: StateFlow<Boolean?> = authRepository.isSignedIn.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    /**
     * The library a session that ends while the app is in use goes back to: the active library, when it has a username
     * (so re-sign-in can lock it), else null, which means plain sign-in (#372).
     *
     * It reads the username rather than the signed-out set, because a session end is seen only after its token is
     * already gone. The username doesn't change on a 401, so this has no race with the token.
     */
    val reSignInLibraryId: StateFlow<String?> = libraries.getActiveLibraryFlow()
        .map { active -> active?.takeIf { !it.username.isNullOrBlank() }?.id }
        .catch { emit(null) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    init {
        viewModelScope.launch {
            // Once per ViewModel, so it survives rotation. The outcome reaches the UI through isSignedIn.
            val destination = startDestination.first { it != StartDestination.Loading }
            if (destination == StartDestination.SignedIn || destination is StartDestination.SwitchOpening) {
                authRepository.verifySession()
            }
        }
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}

/** The screen the app should open on. */
sealed interface StartDestination {
    /** The saved configuration hasn't been read yet. */
    data object Loading : StartDestination

    /** No server is saved, so the user needs to configure one. */
    data object ServerConfiguration : StartDestination

    /** A server is saved but no session is, so the user goes to login. */
    data object Login : StartDestination

    /** A server and a session are saved, so the user can go straight to the signed-in shell. */
    data object SignedIn : StartDestination

    /** The active library is signed out (#372): the app opens on its re-sign-in screen, which locks [libraryId]. */
    data class ReSignIn(val libraryId: String) : StartDestination

    /** The app restarted for a library switch, so it opens on the switching screen's Opening stage (#369). */
    data class SwitchOpening(val pending: PendingOpening) : StartDestination
}
