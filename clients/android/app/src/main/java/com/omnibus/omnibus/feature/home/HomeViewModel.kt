package com.omnibus.omnibus.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.CurrentUser
import com.omnibus.omnibus.data.clubs.ClubsRepository
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.home.AvailabilityContext
import com.omnibus.omnibus.data.home.DecodedLayout
import com.omnibus.omnibus.data.home.DeviceCamera
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.HomeWidgetsRepository
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetResult
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.decodeHomeLayout
import com.omnibus.omnibus.data.home.encodeHomeLayout
import com.omnibus.omnibus.data.home.local.HomePreferencesStore
import com.omnibus.omnibus.data.home.startingSet
import com.omnibus.omnibus.data.home.visibleItems
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.BookAvailability
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.requests.NobodyViewer
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.data.requests.toRequestViewer
import com.omnibus.omnibus.di.TimeSource
import com.omnibus.omnibus.feature.library.ResumeTarget
import com.omnibus.omnibus.feature.library.continueCardsOf
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
 * @property states Where each shown widget's data stands, by kind.
 * @property viewer What the signed-in reader may do with requests, which the Requests widget offers by.
 * @property wash The book the top of Home takes its tone from, or null when no single book leads.
 * @property resetNotice Whether Home was just reset to its starting layout and says so once.
 * @property opening Where a tap sent the reader, for the screen to open once and then clear.
 */
data class HomeUiState(
    val items: List<HomeItem> = emptyList(),
    val states: Map<WidgetKind, WidgetState<WidgetData>> = emptyMap(),
    val viewer: RequestViewer = NobodyViewer,
    val wash: Book? = null,
    val resetNotice: Boolean = false,
    val opening: HomeOpening? = null,
)

/** A screen a tap on Home opens over it. */
sealed interface HomeOpening {

    /** Resumes a book where the reader stopped, as the Library's Continue card does. */
    data class Resume(val target: ResumeTarget) : HomeOpening

    /** Opens a book's page, for a book that can't be opened for its medium right now. */
    data class BookDetail(val uuid: String) : HomeOpening
}

/** Owns Home's layout and its widgets' data: reads the layout from the device, filters it by availability, loads each widget. */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val store: HomePreferencesStore,
    authRepository: AuthRepository,
    private val camera: DeviceCamera,
    private val widgets: HomeWidgetsRepository,
    private val bookAvailability: BookAvailability,
    private val timeSource: TimeSource,
    private val clubs: ClubsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())

    /** Home's state. */
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val layout = MutableStateFlow<HomeLayout?>(null)

    private val user: Flow<CurrentUser?> = authRepository.currentUser.catch { emit(null) }

    /** True only once the server has said an admin turned clubs off. A failed read leaves it as it was: unknown is not off. */
    private val clubsDisabled = MutableStateFlow(false)

    private val loaders = mutableMapOf<LoaderKey, WidgetLoader<WidgetData>>()

    /** The page the first widget last said it settled on, with the widget that said it. */
    private val shownPage = MutableStateFlow<Pair<WidgetKind, Int>?>(null)

    init {
        viewModelScope.launch { follow() }
        viewModelScope.launch { user.collect { signedIn -> _uiState.update { it.copy(viewer = signedIn.toRequestViewer()) } } }
        viewModelScope.launch { load() }
    }

    /** Loads every widget again. The screen calls it each time Home is shown, so a book read since shows its new place. */
    fun shown() {
        loaders.values.forEach { it.retry() }
        viewModelScope.launch { probeClubs() }
    }

    /** Loads [item]'s widget again after it failed. */
    fun retry(item: HomeItem) {
        loaders[LoaderKey(item)]?.retry()
    }

    /** Records that [kind], when it is the first widget, has settled on [page], so the wash follows its book. */
    fun pageShown(kind: WidgetKind, page: Int) {
        shownPage.value = kind to page
    }

    /** Clears the reset notice once the screen has shown it. */
    fun resetNoticeShown() {
        _uiState.update { it.copy(resetNotice = false) }
    }

    /**
     * Resumes the Current Read card [cardId] when its book can be opened for its medium, and otherwise opens the
     * book's page. Does nothing for an unknown card.
     */
    fun resume(cardId: String) {
        val data = (_uiState.value.states[WidgetKind.CurrentRead] as? WidgetState.Loaded)?.value as? WidgetData.CurrentRead
        val card = data?.let { continueCardsOf(it.points, timeSource.nowMillis()) }?.firstOrNull { it.id == cardId } ?: return
        viewModelScope.launch {
            val opening = when {
                !bookAvailability.canOpen(card.book.uuid, card.medium) -> HomeOpening.BookDetail(card.book.uuid)
                card.medium == ProgressFormat.Reading -> HomeOpening.Resume(ResumeTarget.Reader(card.book.uuid))
                else -> HomeOpening.Resume(ResumeTarget.Player(card.book.uuid, card.resumeFileId))
            }
            _uiState.update { it.copy(opening = opening) }
        }
    }

    /** Clears [HomeUiState.opening] once the screen has opened it. */
    fun openingHandled() {
        _uiState.update { it.copy(opening = null) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun follow() {
        // An unknown session hides Requests, as the You root hides its row, so it can't show for a reader who has it off.
        val visible = combine(layout, user, clubsDisabled) { saved, signedIn, disabled ->
            saved?.let { visibleItems(it, availabilityFor(signedIn, disabled)) }.orEmpty()
        }
        val withStates = visible.flatMapLatest { items -> statesOf(items).map { states -> items to states } }
        combine(withStates, shownPage) { (items, states), shown ->
            val page = shown?.takeIf { it.first == items.firstOrNull()?.kind }?.second ?: 0
            Triple(items, states, leadingWashBook(items, states, page))
        }.collect { (items, states, wash) -> _uiState.update { it.copy(items = items, states = states, wash = wash) } }
    }

    private fun statesOf(items: List<HomeItem>): Flow<Map<WidgetKind, WidgetState<WidgetData>>> =
        if (items.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(items.map { item -> loaderFor(item).state.map { item.kind to it } }) { it.toMap() }
        }

    private fun loaderFor(item: HomeItem): WidgetLoader<WidgetData> = loaders.getOrPut(LoaderKey(item)) {
        WidgetLoader(viewModelScope, widgets.cached(item)) { (widgets.load(item) as? WidgetResult.Success)?.data }
    }

    private suspend fun load() {
        val stored = store.layout.first()
        val decoded = stored?.let { decodeHomeLayout(it, WidgetKind.entries.toSet()) }
        if (decoded is DecodedLayout.Loaded) {
            layout.value = decoded.layout
            viewModelScope.launch { probeClubs() }
            return
        }
        val first = startingSet(awaitAvailability())
        layout.value = first
        store.saveLayout(encodeHomeLayout(first))
        if (decoded is DecodedLayout.Reset) _uiState.update { it.copy(resetNotice = true) }
    }

    /** Reads whether clubs are off, and remembers it. Only a 403 `clubs_disabled` turns them off, and only a success turns them back on. */
    private suspend fun probeClubs(): Boolean {
        val disabled = when (clubs.list()) {
            ClubsResult.Disabled -> true
            is ClubsResult.Success -> false
            else -> clubsDisabled.value
        }
        clubsDisabled.value = disabled
        return disabled
    }

    /** The Starting Set leaves out what is unavailable, so a first launch waits a moment for the session and clubs that say so. */
    private suspend fun awaitAvailability(): AvailabilityContext = coroutineScope {
        val session = async { withTimeoutOrNull(FirstSaveWait) { user.filterNotNull().firstOrNull() } }
        val disabled = async { withTimeoutOrNull(FirstSaveWait) { probeClubs() } ?: false }
        availabilityFor(session.await(), disabled.await())
    }

    private fun availabilityFor(user: CurrentUser?, clubsDisabled: Boolean) = AvailabilityContext(
        clubsDisabled = clubsDisabled,
        bookRequests = user?.bookRequests == true,
        hasCamera = camera.hasCamera,
    )

    /** A widget's data depends on its kind, its size and its options. */
    private data class LoaderKey(val kind: WidgetKind, val size: WidgetSize, val options: Map<String, String>) {
        constructor(item: HomeItem) : this(item.kind, item.size, item.options)
    }
}
