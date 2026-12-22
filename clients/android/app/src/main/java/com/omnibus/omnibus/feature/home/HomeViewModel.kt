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
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetResult
import com.omnibus.omnibus.data.home.addable
import com.omnibus.omnibus.data.home.hasFeed
import com.omnibus.omnibus.data.home.available
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.decodeHomeLayout
import com.omnibus.omnibus.data.home.encodeHomeLayout
import com.omnibus.omnibus.data.home.local.HomePreferencesStore
import com.omnibus.omnibus.data.home.startingSet
import com.omnibus.omnibus.data.home.visiblePlacements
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
import kotlinx.coroutines.flow.SharingStarted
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long a first launch waits for the session before choosing the Starting Set without it. */
private val FirstSaveWait = 3.seconds

/**
 * What Home shows.
 *
 * @property placements The widgets to draw, each at its cell and in reading order, with every unavailable one left out.
 * @property states Where each shown widget's data stands, by kind, and the widget Add a Widget is previewing.
 * @property viewer What the signed-in reader may do with requests, which the Requests widget offers by.
 * @property wash The book the top of Home takes its tone from, or null when no single book leads.
 * @property editing Whether Home is in edit mode.
 * @property hasNewKinds Whether an update added a widget this layout hasn't met, which the pencil's dot says.
 * @property addable What Add a Widget lists, in order, each with the size its size page starts on.
 * @property resetNotice Whether Home was just reset to its starting layout and says so once.
 * @property opening Where a tap sent the reader, for the screen to open once and then clear.
 */
data class HomeUiState(
    val placements: List<Placement> = emptyList(),
    val states: Map<WidgetKind, WidgetState<WidgetData>> = emptyMap(),
    val viewer: RequestViewer = NobodyViewer,
    val wash: Book? = null,
    val editing: Boolean = false,
    val hasNewKinds: Boolean = false,
    val addable: List<AddableWidget> = emptyList(),
    val resetNotice: Boolean = false,
    val opening: HomeOpening? = null,
) {

    /** The widgets to draw, in reading order, without their cells. */
    val items: List<HomeItem> get() = placements.map { it.item }
}

/** A widget Add a Widget lists, with the size its size page starts on. */
data class AddableWidget(val kind: WidgetKind, val startSize: WidgetSize)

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

    /** The layout as the device holds it, so Done writes only when an edit changed something. */
    private var onDevice: HomeLayout? = null

    /** The kinds the app offers that the saved layout has never met. */
    private val newKinds = MutableStateFlow<Set<WidgetKind>>(emptySet())

    private val user: Flow<CurrentUser?> = authRepository.currentUser.catch { emit(null) }

    /** True only once the server has said an admin turned clubs off. A failed read leaves it as it was: unknown is not off. */
    private val clubsDisabled = MutableStateFlow(false)

    private val availability: StateFlow<AvailabilityContext> = combine(user, clubsDisabled) { signedIn, off -> availabilityFor(signedIn, off) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, availabilityFor(null, clubsDisabled = false))

    private val loaders = mutableMapOf<LoaderKey, WidgetLoader<WidgetData>>()

    /** The widget Add a Widget's size page is drawing, which isn't on Home, so its data loads while the page is open. */
    private val previewed = MutableStateFlow<HomeItem?>(null)

    /** What the open size page has previewed, whose loaders are as fresh as that page left them, so showing them again loads nothing. */
    private val previewKeys = mutableSetOf<LoaderKey>()

    /** The page each widget last said it settled on, so only the first widget's decides the wash. */
    private val shownPage = MutableStateFlow<Map<WidgetKind, Int>>(emptyMap())

    init {
        viewModelScope.launch { follow() }
        viewModelScope.launch {
            combine(layout, availability, newKinds) { saved, context, fresh ->
                val listed = saved?.let { l -> addable(l, context).map { AddableWidget(it, l.addSizeStart(it)) } }.orEmpty()
                listed to fresh.any { available(it, context) }
            }.collect { (listed, dot) -> _uiState.update { it.copy(addable = listed, hasNewKinds = dot) } }
        }
        viewModelScope.launch { user.collect { signedIn -> _uiState.update { it.copy(viewer = signedIn.toRequestViewer()) } } }
        viewModelScope.launch { load() }
    }

    /** Loads every widget again. The screen calls it each time Home is shown, so a book read since shows its new place. */
    fun shown() {
        _uiState.value.items.forEach { loaders[LoaderKey(it)]?.retry() }
        viewModelScope.launch { probeClubs() }
    }

    /** Loads [item]'s widget again after it failed. */
    fun retry(item: HomeItem) {
        loaders[LoaderKey(item)]?.retry()
    }

    /** Records that [kind], when it is the first widget, has settled on [page], so the wash follows its book. */
    fun pageShown(kind: WidgetKind, page: Int) {
        shownPage.update { it + (kind to page) }
    }

    /**
     * Turns on edit mode. Any widget the layout has never met, and that is available, is written into the layout as seen
     * at once, so the pencil's dot is gone from then on.
     */
    fun startEditing() {
        val fresh = newKinds.value.filter { available(it, availability.value) }.toSet()
        if (fresh.isNotEmpty()) {
            newKinds.value -= fresh
            layout.update { it?.markSeen(fresh) }
            save()
        }
        _uiState.update { it.copy(editing = true) }
    }

    /** Ends edit mode and writes the layout, once, when an edit changed it. Back while editing ends it the same way. */
    fun done() {
        _uiState.update { it.copy(editing = false) }
        save()
    }

    /** Takes [kind] off Home. It waits in Add a Widget. */
    fun remove(kind: WidgetKind) = edit { it.remove(kind, availability.value) }

    /** Gives [kind] the size [size] where it sits, when it fits there. */
    fun resize(kind: WidgetKind, size: WidgetSize) = edit { it.resize(kind, size, availability.value) }

    /** Sets [kind]'s option [key] to [value]. */
    fun setOption(kind: WidgetKind, key: String, value: String) = edit { it.setOption(kind, key, value) }

    /** Adds [kind] at [size] in the first gap it fits, or below the last row. */
    fun add(kind: WidgetKind, size: WidgetSize) = edit { it.add(kind, size, availability.value) }

    /** Moves [kind] onto the cells at [column] and [row], when they are empty. A widget that is hidden keeps its saved cell. */
    fun move(kind: WidgetKind, column: Int, row: Int) = edit { it.move(kind, column, row, availability.value) }

    /** Loads [kind] at [size], with its default options, for Add a Widget's size page, and shows it in [HomeUiState.states] until [endPreview]. */
    fun preview(kind: WidgetKind, size: WidgetSize) {
        val item = HomeItem(kind, size)
        val key = LoaderKey(item)
        // A new loader loads once from its own init, so only one a widget removed earlier left behind is asked again.
        if (previewKeys.add(key)) loaders[key]?.retry()
        previewed.value = item
    }

    /** Stops showing [kind]'s preview and drops its loaders, unless [kind] is now on Home, whose widget keeps them. */
    fun endPreview(kind: WidgetKind) {
        val onHome = layout.value?.items.orEmpty().map { LoaderKey(it) }.toSet()
        // shortcut: a read in flight finishes into the dropped loader; add a cancel to WidgetLoader if previews ever load something heavy
        loaders.keys.removeAll { it.kind == kind && it !in onHome }
        previewKeys.removeAll { it.kind == kind }
        // Cleared after the drop, so the re-read it triggers makes again any loader dropped by mistake.
        previewed.update { if (it?.kind == kind) null else it }
    }

    private fun edit(change: (HomeLayout) -> HomeLayout) {
        layout.update { it?.let(change) }
    }

    private fun save() {
        val current = layout.value ?: return
        if (current == onDevice) return
        onDevice = current
        viewModelScope.launch { store.saveLayout(encodeHomeLayout(current)) }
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
        val visible = combine(layout, availability) { saved, context -> saved?.let { visiblePlacements(it, context) }.orEmpty() }
        val withStates = combine(visible, previewed) { placements, preview -> placements to preview }.flatMapLatest { (placements, preview) ->
            // The preview comes first, so a widget on Home keeps its own entry for its kind.
            statesOf(listOfNotNull(preview) + placements.map { it.item }).map { states -> placements to states }
        }
        combine(withStates, shownPage) { (placements, states), shown ->
            val items = placements.map { it.item }
            val page = shown[items.firstOrNull()?.kind] ?: 0
            Triple(placements, states, leadingWashBook(items, states, page))
        }.collect { (placements, states, wash) -> _uiState.update { it.copy(placements = placements, states = states, wash = wash) } }
    }

    private fun statesOf(items: List<HomeItem>): Flow<Map<WidgetKind, WidgetState<WidgetData>>> =
        items.filter { it.kind.hasFeed }.let { fed ->
            if (fed.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(fed.map { item -> loaderFor(item).state.map { item.kind to it } }) { it.toMap() }
            }
        }

    private fun loaderFor(item: HomeItem): WidgetLoader<WidgetData> = loaders.getOrPut(LoaderKey(item)) {
        WidgetLoader(viewModelScope, widgets.cached(item)) { (widgets.load(item) as? WidgetResult.Success)?.data }
    }

    private suspend fun load() {
        val stored = store.layout.first()
        val decoded = stored?.let { decodeHomeLayout(it, WidgetKind.entries.toSet()) }
        if (decoded is DecodedLayout.Loaded) {
            onDevice = decoded.layout
            newKinds.value = decoded.newKinds
            layout.value = decoded.layout
            // A layout saved before cells were stored is written back once, with the cells it was placed at.
            if (decoded.upgraded) store.saveLayout(encodeHomeLayout(decoded.layout))
            viewModelScope.launch { probeClubs() }
            return
        }
        val first = startingSet(awaitAvailability())
        newKinds.value = WidgetKind.entries.toSet() - first.seen - first.items.map { it.kind }.toSet()
        onDevice = first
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
