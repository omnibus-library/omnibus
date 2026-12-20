package com.omnibus.omnibus.feature.you

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.CurrentUser
import com.omnibus.omnibus.data.clubs.ClubsRepository
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.home.local.HomePreferencesStore
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.requests.RequestsRepository
import com.omnibus.omnibus.data.requests.RequestsResult
import com.omnibus.omnibus.data.requests.toRequestViewer
import com.omnibus.omnibus.feature.requests.needsYouCount
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A section of the app You lists under "Browse the entire library", in the order it lists them. */
enum class YouSection { Library, Shelves, Series, Stats, Clubs, Wishlist, Requests }

/**
 * What the You root shows: the account card, the sections and the Start on Library setting.
 *
 * @property showsRequests Whether the Requests row is shown: the server has book requests on for the reader. Null while
 * the session isn't known yet, so the screen shows no row.
 * @property needsYou How many books wait on the reader to pick a version. Zero shows no pill.
 * @property library The active library for the account card, or null when there is none or it can't be read.
 * @property clubsDisabled True only once the server has said an admin turned clubs off. Unknown is not off.
 * @property startOnLibrary Whether the shell starts on Library, with the old tabs.
 */
data class YouUIState(
    val showsRequests: Boolean? = null,
    val needsYou: Int = 0,
    val library: Library? = null,
    val clubsDisabled: Boolean = false,
    val startOnLibrary: Boolean = false,
) {
    /** The sections to list: all of them, less Clubs when clubs are off and Requests unless the server has them on. */
    val sections: List<YouSection>
        get() = YouSection.entries.filter {
            when (it) {
                YouSection.Clubs -> !clubsDisabled
                YouSection.Requests -> showsRequests == true
                else -> true
            }
        }
}

/** Owns the You root's account card, its sections, the Requests "N needs you" pill and the Start on Library setting. */
@HiltViewModel
class YouViewModel @Inject constructor(
    private val requests: RequestsRepository,
    authRepository: AuthRepository,
    libraries: LibrariesRepository,
    private val clubs: ClubsRepository,
    private val home: HomePreferencesStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(YouUIState())

    /** The You root's state. */
    val uiState: StateFlow<YouUIState> = _uiState.asStateFlow()

    private var user: CurrentUser? = null
    private var isShown = false

    /** The read in flight. A newer one replaces it, so an older answer can't land after it. */
    private var counting: Job? = null

    init {
        // Follows the session, which is not confirmed until the server answers, so a user arriving after the screen
        // was shown still gets the row and the count.
        viewModelScope.launch {
            authRepository.currentUser.catch { emit(null) }.collect {
                user = it
                if (isShown) recount()
            }
        }
        viewModelScope.launch { readClubs() }
        viewModelScope.launch {
            home.startOnLibrary.catch { emit(false) }.collect { on -> _uiState.update { it.copy(startOnLibrary = on) } }
        }
        // Separate from the session, so a library that can't be read leaves the Requests row alone.
        viewModelScope.launch {
            libraries.getActiveLibraryFlow().catch { emit(null) }.collect { library ->
                _uiState.update { it.copy(library = library) }
            }
        }
    }

    /**
     * Reads the count again. The screen calls it each time the You root enters composition: on first show, on return
     * from Requests or a request page, and on a switch back to the tab. A failed read leaves no pill rather than a
     * stale count, and a reader who can't pick versions never has one, so that read is skipped.
     */
    fun shown() {
        isShown = true
        recount()
        viewModelScope.launch { readClubs() }
    }

    /** Turns Start on Library on or off, on this device only. */
    fun setStartOnLibrary(on: Boolean) {
        viewModelScope.launch { home.saveStartOnLibrary(on) }
    }

    /** Only a 403 `clubs_disabled` hides Clubs, and only a success shows it again; a failure leaves it as it was. */
    private suspend fun readClubs() {
        when (clubs.list()) {
            ClubsResult.Disabled -> _uiState.update { it.copy(clubsDisabled = true) }
            is ClubsResult.Success -> _uiState.update { it.copy(clubsDisabled = false) }
            else -> Unit
        }
    }

    private fun recount() {
        counting?.cancel()
        counting = viewModelScope.launch { readCount() }
    }

    private suspend fun readCount() {
        val shows = user?.bookRequests
        val viewer = user.toRequestViewer()
        _uiState.update { it.copy(showsRequests = shows, needsYou = 0) }
        if (shows != true || !viewer.canChoose) return
        val listed = (requests.list() as? RequestsResult.Success)?.value ?: return
        _uiState.update { it.copy(needsYou = needsYouCount(listed, viewer)) }
    }
}
