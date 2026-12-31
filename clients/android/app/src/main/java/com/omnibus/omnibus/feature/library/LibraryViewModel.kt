package com.omnibus.omnibus.feature.library

import com.omnibus.omnibus.data.library.ContinueCard
import com.omnibus.omnibus.data.library.continueCardsOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.BookAvailability
import com.omnibus.omnibus.data.library.BooksPageQuery
import com.omnibus.omnibus.data.library.LibraryCategory
import com.omnibus.omnibus.data.library.LibraryChanges
import com.omnibus.omnibus.data.library.LibraryError
import com.omnibus.omnibus.data.library.LibraryPageResult
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.library.LibrarySortPreference
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.SeriesBooks
import com.omnibus.omnibus.data.library.SeriesBooksResult
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.data.library.ShelfPreviewsResult
import com.omnibus.omnibus.data.library.SortDirection
import com.omnibus.omnibus.data.library.local.LibrarySortPreferenceStore
import com.omnibus.omnibus.data.network.ConnectivityMonitor
import com.omnibus.omnibus.di.TimeSource
import com.omnibus.omnibus.feature.library.addbooks.AddBooksOption
import com.omnibus.omnibus.feature.library.addbooks.addBooksOptions as addBooksOptionsFor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

/**
 * Owns the Library tab's books, paging and the category, sort and direction the books are queried
 * with. The screen reads one [LibraryUIState] and sends intents back; every reload is tagged so a
 * superseded request cannot overwrite newer results.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val sortPreferenceStore: LibrarySortPreferenceStore,
    private val connectivityMonitor: ConnectivityMonitor,
    private val bookAvailability: BookAvailability,
    private val timeSource: TimeSource,
    private val authRepository: AuthRepository,
    private val libraryChanges: LibraryChanges,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LibraryUIState(isInitialLoading = true, isOffline = !connectivityMonitor.isOnline.value),
    )

    /** The screen's state. Shows the first page's loading state until the first result arrives. */
    val uiState: StateFlow<LibraryUIState> = _uiState.asStateFlow()

    /** Bumped by every reload, so results from an older reload are ignored. */
    private var reloadToken = 0
    private var reloadJob: Job? = null
    private var loadMoreJob: Job? = null

    /** Bumped by every resume-point load, so a superseded load cannot overwrite a newer one. */
    private var resumeToken = 0
    private var resumeJob: Job? = null

    /** The latest series read for each id. A failed read leaves no result, so the next trigger reads it again. */
    private val seriesReads = mutableMapOf<Long, Job>()
    private val seriesReadPermits = Semaphore(SERIES_READ_CONCURRENCY)

    /** Completes once the saved sort has been read, so a sort handed over from Home can't be undone by it. */
    private val sortRestored = CompletableDeferred<Unit>()

    /** Bumped by every shelves load, so a superseded load cannot overwrite a newer one. */
    private var shelvesToken = 0
    private var shelvesJob: Job? = null

    init {
        viewModelScope.launch {
            // Restored before the first request, so page 1 already carries the saved sort, direction and grouping.
            // The category is never restored, so every launch starts on All.
            val saved = sortPreferenceStore.preference.first()
            val grouped = sortPreferenceStore.groupBySeries.first()
            _uiState.update { it.copy(sort = saved.sort, direction = saved.direction, groupBySeries = grouped) }
            sortRestored.complete(Unit)
            reload(refreshing = false)
        }
        viewModelScope.launch {
            var wasOnline = connectivityMonitor.isOnline.value
            connectivityMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOffline = !online) }
                if (online && !wasOnline) readSeries()
                wasOnline = online
            }
        }
        viewModelScope.launch {
            authRepository.currentUser.collect { user ->
                _uiState.update { it.copy(viewerId = user?.id, canUpload = user?.canUpload == true) }
            }
        }
        viewModelScope.launch {
            libraryChanges.changes.collect { reload(refreshing = true) }
        }
    }

    /** Reloads the first page after a full-screen error. */
    fun retry() = reload(refreshing = false)

    /**
     * Reloads the first page, the Continue cards, the shelves and every listed series for pull to refresh. The
     * results replace the lists wholesale.
     */
    fun refresh() {
        reload(refreshing = true)
        loadResumePoints()
        readSeries(force = true)
        loadShelves()
    }

    /**
     * Loads the Continue cards and the shelves. Called each time the Library is shown, so returning from the reader
     * shows the new position.
     */
    fun libraryShown() {
        loadResumePoints()
        loadShelves()
    }

    /**
     * Groups the books by series or ungroups them, and saves the choice. Turning grouping off folds every
     * unfolded series up.
     */
    fun toggleGroupBySeries() {
        val on = !_uiState.value.groupBySeries
        _uiState.update { it.copy(groupBySeries = on, unfoldedSeries = if (on) it.unfoldedSeries else emptySet()) }
        viewModelScope.launch { sortPreferenceStore.saveGroupBySeries(on) }
        if (on) readSeries()
    }

    /** Unfolds the stack of [seriesId] into its books in the grid. */
    fun unfoldSeries(seriesId: Long) {
        _uiState.update { it.copy(unfoldedSeries = it.unfoldedSeries + seriesId) }
    }

    /** Folds the unfolded stack of [seriesId] back up. Other series stay as they are. */
    fun foldUpSeries(seriesId: Long) {
        _uiState.update { it.copy(unfoldedSeries = it.unfoldedSeries - seriesId) }
    }

    /**
     * Selects the card at the pager's settled page. Ignored for an unknown id, and for the card that
     * is already selected.
     */
    fun continueCardSettled(cardId: String) {
        val state = _uiState.value
        if (cardId == state.continueSelectedId) return
        if (state.continueCards.none { it.id == cardId }) return
        _uiState.update { it.copy(continueSelectedId = cardId) }
    }

    /**
     * Opens the card [cardId] when its book can be opened for its medium, and otherwise raises
     * [LibraryUIState.unavailableBook]. Does nothing for an unknown card id.
     */
    fun resume(cardId: String) {
        val card = _uiState.value.continueCards.firstOrNull { it.id == cardId } ?: return
        viewModelScope.launch {
            if (bookAvailability.canOpen(card.book.uuid, card.medium)) {
                val target = if (card.medium == ProgressFormat.Reading) {
                    ResumeTarget.Reader(card.book.uuid)
                } else {
                    ResumeTarget.Player(card.book.uuid, card.resumeFileId)
                }
                _uiState.update { it.copy(pendingResume = target) }
            } else {
                _uiState.update { it.copy(unavailableBook = UnavailableBook(card.book.displayTitle, card.medium)) }
            }
        }
    }

    /** Clears the one-shot [LibraryUIState.pendingResume] once the screen has opened the destination. */
    fun resumeHandled() {
        _uiState.update { it.copy(pendingResume = null) }
    }

    /** Clears the one-shot [LibraryUIState.unavailableBook] once the alert is dismissed. */
    fun unavailableDismissed() {
        _uiState.update { it.copy(unavailableBook = null) }
    }

    /** Opens the Add books sheet when the masthead's add button is tapped. */
    fun addBooksTapped() {
        _uiState.update { it.copy(addBooksOpen = true) }
    }

    /** Closes the Add books sheet: Done, an option, Back, the scrim or a swipe down. */
    fun addBooksClosed() {
        _uiState.update { it.copy(addBooksOpen = false) }
    }

    /**
     * Fetches the next page when [itemsAfterLastVisible] is close enough to the end of the loaded books.
     * [itemsAfterLastVisible] is how many grid items follow the last visible one. Does nothing while another
     * load is in flight or when there is no next cursor.
     */
    fun loadMoreIfNeeded(itemsAfterLastVisible: Int) {
        val state = _uiState.value
        val cursor = state.nextCursor ?: return
        if (state.isInitialLoading || state.isRefreshing || state.isLoadingMore) return
        if (itemsAfterLastVisible >= LOAD_MORE_THRESHOLD) return

        val token = reloadToken
        // The query that produced the cursor, so the next page continues the same list.
        val query = state.toQuery()
        _uiState.update { it.copy(isLoadingMore = true) }
        loadMoreJob = viewModelScope.launch {
            // The repository always emits at least once, so the last emission is the result.
            val result = libraryRepository.getBooksPageFlow(query, cursor).last()
            if (token == reloadToken) {
                _uiState.update { it.applyLoadMore(result) }
                if (result is LibraryPageResult.Success) readSeries()
            }
        }
    }

    /** Clears the one-shot [LibraryUIState.transientError] once the screen has shown it. */
    fun transientErrorShown() {
        _uiState.update { it.copy(transientError = null) }
    }

    /**
     * Shows [category] and reloads from the first page. Does nothing when it is already selected,
     * and is never saved.
     */
    fun selectCategory(category: LibraryCategory) {
        if (category == _uiState.value.category) return
        _uiState.update { it.copy(category = category, nextCursor = null) }
        reload(refreshing = false, resetScroll = true)
    }

    /**
     * Orders the books by [sort], reloads from the first page and saves the choice. Does nothing when
     * it is already selected.
     */
    fun selectSort(sort: LibrarySort) {
        if (sort == _uiState.value.sort) return
        _uiState.update { it.copy(sort = sort, nextCursor = null) }
        persistSort()
        reload(refreshing = false, resetScroll = true)
    }

    /**
     * Applies the sort and direction a Library widget on Home asked for, once the saved sort has been read. It is saved
     * as if the reader had picked it, and the first page reloads. Does nothing when the Library already has it.
     */
    fun applyRequestedSort(preference: LibrarySortPreference) {
        viewModelScope.launch {
            sortRestored.await()
            val state = _uiState.value
            if (preference.sort == state.sort && preference.direction == state.direction) return@launch
            _uiState.update { it.copy(sort = preference.sort, direction = preference.direction, nextCursor = null) }
            persistSort()
            reload(refreshing = false, resetScroll = true)
        }
    }

    /** Flips the sort order, reloads from the first page and saves the choice. */
    fun toggleDirection() {
        _uiState.update { it.copy(direction = it.direction.toggled(), nextCursor = null) }
        persistSort()
        reload(refreshing = false, resetScroll = true)
    }

    /** Clears the one-shot [LibraryUIState.scrollToTop] once the screen has scrolled the grid. */
    fun scrolledToTop() {
        _uiState.update { it.copy(scrollToTop = false) }
    }

    /**
     * Reloads the first page. The old books stay until the new first page arrives. When [resetScroll]
     * is set, the first successful page of this reload raises [LibraryUIState.scrollToTop] once.
     */
    private fun reload(refreshing: Boolean, resetScroll: Boolean = false) {
        val token = ++reloadToken
        loadMoreJob?.cancel()
        loadMoreJob = null
        reloadJob?.cancel()
        _uiState.update {
            if (refreshing) {
                it.copy(isRefreshing = true, isLoadingMore = false)
            } else {
                it.copy(isInitialLoading = true, isLoadingMore = false, error = null)
            }
        }
        // Captured before launching, so the request is the query that was current when it started.
        val query = _uiState.value.toQuery()
        // Launched in viewModelScope so a recomposition cancelling its collector cannot cancel the reload.
        reloadJob = viewModelScope.launch {
            var scrollPending = resetScroll
            libraryRepository.getBooksPageFlow(query).collect { result ->
                if (token != reloadToken) return@collect
                // Only the first successful page of a query change scrolls to the top.
                val scroll = scrollPending && result is LibraryPageResult.Success
                if (scroll) scrollPending = false
                _uiState.update { state ->
                    state.applyFirstPage(result).let { if (scroll) it.copy(scrollToTop = true) else it }
                }
                if (result is LibraryPageResult.Success) readSeries()
            }
            if (token == reloadToken) {
                _uiState.update { it.copy(isInitialLoading = false, isRefreshing = false) }
            }
        }
    }

    /**
     * Loads the recent progress into the Continue cards. A failure keeps the cards already shown and
     * raises no error, since the grid reports server trouble itself. Only the newest load may apply.
     */
    private fun loadResumePoints() {
        val token = ++resumeToken
        resumeJob?.cancel()
        resumeJob = viewModelScope.launch {
            val result = libraryRepository.getRecentProgressFlow().last()
            if (token != resumeToken) return@launch
            if (result !is RecentProgressResult.Success) return@launch
            val cards = continueCardsOf(result.points, timeSource.nowMillis())
            _uiState.update {
                it.copy(
                    continueCards = cards,
                    continueSelectedId = selectionAfterRefresh(it.continueSelectedId, cards.map(ContinueCard::id)),
                )
            }
        }
    }

    /**
     * Loads the shelves for the rail. A failure keeps the shelves already shown and raises no error, as for the
     * Continue cards. Only the newest load may apply.
     */
    private fun loadShelves() {
        val token = ++shelvesToken
        shelvesJob?.cancel()
        shelvesJob = viewModelScope.launch {
            val result = libraryRepository.getShelfPreviewsFlow().last()
            if (token != shelvesToken) return@launch
            if (result !is ShelfPreviewsResult.Success) return@launch
            _uiState.update { it.copy(shelves = result.previews) }
        }
    }

    /** Saves the current sort and direction. The category is never saved. */
    private fun persistSort() {
        val state = _uiState.value
        viewModelScope.launch {
            sortPreferenceStore.save(LibrarySortPreference(state.sort, state.direction))
        }
    }

    /**
     * Reads every listed series that has no result yet (all of them when [force]), at most
     * [SERIES_READ_CONCURRENCY] at once. Only while grouping is on.
     */
    private fun readSeries(force: Boolean = false) {
        val state = _uiState.value
        if (!state.groupBySeries) return
        state.books.mapNotNullTo(LinkedHashSet()) { it.seriesId }.forEach { id ->
            val running = seriesReads[id]?.isActive == true
            if (!force && (running || id in state.seriesBooks)) return@forEach
            seriesReads[id]?.cancel()
            seriesReads[id] = viewModelScope.launch {
                val result = seriesReadPermits.withPermit { libraryRepository.getSeriesBooksFlow(id).last() }
                if (result is SeriesBooksResult.Success) {
                    _uiState.update { it.copy(seriesBooks = it.seriesBooks + (id to result.series)) }
                }
            }
        }
    }

    private companion object {
        /** How many books from the end the last visible one may be before the next page is requested. */
        const val LOAD_MORE_THRESHOLD = 12
    }

    /** A first-page result replaces the books. A failure is a full-screen error only when nothing is shown. */
    private fun LibraryUIState.applyFirstPage(result: LibraryPageResult): LibraryUIState = when (result) {
        is LibraryPageResult.Success -> copy(
            books = result.page.books.distinctBy { it.id },
            // An empty page ends paging even if the server sent a cursor.
            nextCursor = result.page.nextCursor.takeIf { result.page.books.isNotEmpty() },
            error = null,
            hasLoaded = true,
        )

        is LibraryPageResult.NoServer -> withFirstPageFailure(LibraryUIError.NoServer)
        is LibraryPageResult.Failure -> withFirstPageFailure(LibraryUIError.Failed(result.error))
    }

    private fun LibraryUIState.withFirstPageFailure(uiError: LibraryUIError): LibraryUIState =
        if (books.isEmpty()) {
            copy(error = uiError, hasLoaded = true)
        } else {
            copy(transientError = uiError, hasLoaded = true)
        }

    /** A failed page keeps the cursor, so pagination is not ended and the next scroll retries it. */
    private fun LibraryUIState.applyLoadMore(result: LibraryPageResult): LibraryUIState = when (result) {
        is LibraryPageResult.Success -> copy(
            books = (books + result.page.books).distinctBy { it.id },
            nextCursor = result.page.nextCursor.takeIf { result.page.books.isNotEmpty() },
            isLoadingMore = false,
        )

        is LibraryPageResult.NoServer -> copy(isLoadingMore = false, transientError = LibraryUIError.NoServer)
        is LibraryPageResult.Failure -> copy(isLoadingMore = false, transientError = LibraryUIError.Failed(result.error))
    }
}

/**
 * What the Library screen shows. [screen] picks one of the four states by first match, so the rule
 * can be tested without Compose.
 *
 * @property error A full-screen failure. Only shown when there are no [books]; otherwise it's [transientError].
 * @property hasLoaded Whether a first-page result has arrived, successful or not.
 * @property transientError A one-shot error for a failed refresh or load-more, shown as a snackbar and cleared by [LibraryViewModel.transientErrorShown].
 * @property category The category the books are filtered to. Not restored on launch.
 * @property sort The sort key the books are ordered by.
 * @property direction The order the sort key runs in.
 * @property scrollToTop A one-shot request to scroll the grid to its first item after a query change. Cleared by [LibraryViewModel.scrolledToTop].
 * @property isOffline Whether the device has no validated network. Drives the masthead's Offline pill.
 * @property continueCards The Continue carousel's cards, in server order, at most five.
 * @property continueSelectedId The id of the card the carousel is on, kept across reloads while the card is still listed.
 * @property pendingResume A one-shot request to open a reader or player for a card. Cleared by [LibraryViewModel.resumeHandled].
 * @property unavailableBook A one-shot request to show the "can't open offline" alert. Cleared by [LibraryViewModel.unavailableDismissed].
 * @property groupBySeries Whether the books are grouped into series. Restored on launch and saved by [LibraryViewModel.toggleGroupBySeries].
 * @property seriesBooks The successful series reads, by series id. A failed read is not kept.
 * @property unfoldedSeries The ids of the series unfolded in the grid. Cleared when grouping is turned off.
 * @property shelves Every shelf the user can see, unfiltered, in server order.
 * @property viewerId The signed-in user's id, or null while it is unknown or signed out.
 * @property addBooksOpen Whether the Add books sheet is showing. Set by [LibraryViewModel.addBooksTapped], cleared by [LibraryViewModel.addBooksClosed].
 * @property canUpload Whether the signed-in user may upload. False while the user is unknown, so Upload never flashes in.
 */
data class LibraryUIState(
    val books: List<Book> = emptyList(),
    val nextCursor: String? = null,
    val isInitialLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: LibraryUIError? = null,
    val hasLoaded: Boolean = false,
    val transientError: LibraryUIError? = null,
    val category: LibraryCategory = LibraryCategory.All,
    val sort: LibrarySort = LibrarySort.NewestAdded,
    val direction: SortDirection = SortDirection.Desc,
    val scrollToTop: Boolean = false,
    val isOffline: Boolean = false,
    val continueCards: List<ContinueCard> = emptyList(),
    val continueSelectedId: String? = null,
    val pendingResume: ResumeTarget? = null,
    val unavailableBook: UnavailableBook? = null,
    val groupBySeries: Boolean = false,
    val seriesBooks: Map<Long, SeriesBooks> = emptyMap(),
    val unfoldedSeries: Set<Long> = emptySet(),
    val shelves: List<ShelfPreview> = emptyList(),
    val viewerId: Long? = null,
    val addBooksOpen: Boolean = false,
    val canUpload: Boolean = false,
) {

    /** The grid's entries: each book, or with grouping on, each series in place of its first loaded book. */
    val entries: List<LibraryEntry>
        get() = if (groupBySeries) libraryEntries(books, seriesBooks) else books.map { LibraryEntry.Single(it) }

    /** Whether the books are narrowed or reordered from the default view. Hidden formats never count. */
    val isFiltered: Boolean
        get() = category != LibraryCategory.All ||
            sort != LibrarySort.NewestAdded ||
            direction != SortDirection.Desc

    /** The shelves the rail shows: [shelves] filtered for [viewerId] by [railShelvesOf], at most eight. */
    val railShelves: List<ShelfPreview>
        get() = railShelvesOf(shelves, viewerId)

    /** The Add books sheet's rows for [canUpload] and [isOffline]. */
    val addBooksOptions: List<AddBooksOption>
        get() = addBooksOptionsFor(canUpload, isOffline)

    /** The page query for the current category, sort and direction. */
    fun toQuery(): BooksPageQuery = category.toQuery(sort, direction)

    /**
     * The state to show. Loading beats Error, Error beats Empty, and Content is the fallback once books
     * exist. A filtered result with no books is Content, so the heading and filter button stay on screen.
     */
    val screen: LibraryScreenState
        get() = when {
            isInitialLoading && books.isEmpty() -> LibraryScreenState.Loading
            error != null && books.isEmpty() -> LibraryScreenState.Error(error)
            books.isEmpty() && !isFiltered -> LibraryScreenState.Empty
            else -> LibraryScreenState.Content
        }
}

/** The screen-level state that [LibraryUIState.screen] resolves to. */
sealed interface LibraryScreenState {

    data object Loading : LibraryScreenState

    /** [error] is resolved to text by the UI and shown under the error title. */
    data class Error(val error: LibraryUIError) : LibraryScreenState

    data object Empty : LibraryScreenState

    data object Content : LibraryScreenState
}

/** Why the Library could not load. The data layer reports the cause; the UI layer picks the text. */
sealed interface LibraryUIError {

    /** No server address is saved yet. */
    data object NoServer : LibraryUIError

    /** The repository reported [error]. */
    data class Failed(val error: LibraryError) : LibraryUIError
}

/** Where a Continue card's resume leads. The screen opens the reader or the player stub for it. */
sealed interface ResumeTarget {

    /** Opens the EPUB reader for [bookUuid]. */
    data class Reader(val bookUuid: String) : ResumeTarget

    /** Opens the player stub for [bookUuid], with the saved file when there is one. */
    data class Player(val bookUuid: String, val bookFileId: Long?) : ResumeTarget
}

/** A card that cannot open right now: its [title] and the [medium] that was asked for. */
data class UnavailableBook(val title: String, val medium: ProgressFormat)

/** The most series reads in flight at once, so a page of many series does not flood the server. */
internal const val SERIES_READ_CONCURRENCY = 4
