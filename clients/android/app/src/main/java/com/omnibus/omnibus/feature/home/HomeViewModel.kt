package com.omnibus.omnibus.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.CurrentUser
import com.omnibus.omnibus.data.home.AvailabilityContext
import com.omnibus.omnibus.data.home.DecodedLayout
import com.omnibus.omnibus.data.home.DeviceCamera
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.decodeHomeLayout
import com.omnibus.omnibus.data.home.encodeHomeLayout
import com.omnibus.omnibus.data.home.local.HomePreferencesStore
import com.omnibus.omnibus.data.home.startingSet
import com.omnibus.omnibus.data.home.visibleItems
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long a first launch waits for the session before choosing the Starting Set without it. */
private val FirstSaveWait = 3.seconds

/**
 * What Home shows.
 *
 * @property items The widgets to draw, in layout order, with every unavailable one left out.
 * @property resetNotice Whether Home was just reset to its starting layout and says so once.
 */
data class HomeUiState(
    val items: List<HomeItem> = emptyList(),
    val resetNotice: Boolean = false,
)

/** Owns Home's layout: reads it from the device, falls back to the Starting Set, and filters it by availability. */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val store: HomePreferencesStore,
    authRepository: AuthRepository,
    private val camera: DeviceCamera,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())

    /** Home's state. */
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val layout = MutableStateFlow<HomeLayout?>(null)

    private val user: Flow<CurrentUser?> = authRepository.currentUser.catch { emit(null) }

    init {
        viewModelScope.launch {
            // An unknown session hides Requests, as the You root hides its row, so it can't show for a reader who has it off.
            val availability = user.map { availabilityFor(it) }
            combine(layout, availability) { saved, context -> saved?.let { visibleItems(it, context) }.orEmpty() }
                .collect { items -> _uiState.update { it.copy(items = items) } }
        }
        viewModelScope.launch { load() }
    }

    /** Clears the reset notice once the screen has shown it. */
    fun resetNoticeShown() {
        _uiState.update { it.copy(resetNotice = false) }
    }

    private suspend fun load() {
        val stored = store.layout.first()
        val decoded = stored?.let { decodeHomeLayout(it, WidgetKind.entries.toSet()) }
        if (decoded is DecodedLayout.Loaded) {
            layout.value = decoded.layout
            return
        }
        val first = startingSet(availabilityFor(awaitSession()))
        layout.value = first
        store.saveLayout(encodeHomeLayout(first))
        if (decoded is DecodedLayout.Reset) _uiState.update { it.copy(resetNotice = true) }
    }

    /** The Starting Set leaves out what is unavailable, so a first launch waits a moment for the session that says so. */
    private suspend fun awaitSession(): CurrentUser? =
        withTimeoutOrNull(FirstSaveWait) { user.filterNotNull().firstOrNull() }

    private fun availabilityFor(user: CurrentUser?) = AvailabilityContext(
        clubsDisabled = false,
        bookRequests = user?.bookRequests == true,
        hasCamera = camera.hasCamera,
    )
}
