package com.omnibus.omnibus.feature.stats

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsRepository
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.StatsSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * Owns the Stats page. It holds three loads apart: the reader's overall stats, which feed the header and general stats,
 * the chosen range's, which feed the time range recap, and the reader's open books, which feed the In progress card.
 * Each fails on its own. Lifetime is the overall summary, so it needs no load of its own.
 *
 * The screen calls [load] each time it comes on screen, so the view model loads nothing on its own. Each load is
 * tagged, so a superseded load never overwrites a newer one. Nothing is kept once the view model is cleared.
 */
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val statsRepository: StatsRepository,
    private val libraryRepository: LibraryRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        StatsUIState(
            range = savedStateHandle.get<String>(KEY_RANGE)
                ?.let { name -> StatsRange.entries.firstOrNull { it.name == name } }
                ?: StatsRange.Month,
        ),
    )

    /** The page's state. */
    val uiState: StateFlow<StatsUIState> = _uiState.asStateFlow()

    /** Bumped by every overall load, so results from an older one are ignored. */
    private var overallToken = 0
    private var overallJob: Job? = null

    /** The same, for each range's loads. */
    private val rangeTokens = mutableMapOf<StatsRange, Int>()
    private val rangeJobs = mutableMapOf<StatsRange, Job>()

    /** The same, for the open books. */
    private var openBooksToken = 0
    private var openBooksJob: Job? = null

    private var refreshJob: Job? = null

    /** Reloads the page because it came on screen. What is on screen stays until the new stats arrive. */
    fun load() = loadPage(refreshing = false)

    /** Reloads the page for pull to refresh. What is on screen, an error included, stays until the result arrives. */
    fun refresh() = loadPage(refreshing = true)

    /** Reloads the whole page after the page error. */
    fun retry() = loadPage(refreshing = false)

    /** Shows [range] in the recap, loading it. A range already loaded stays on screen while it reloads. */
    fun selectRange(range: StatsRange) {
        if (range == _uiState.value.range) return
        savedStateHandle[KEY_RANGE] = range.name
        _uiState.update { it.copy(range = range, deviceToday = statsRepository.today()) }
        loadRange(range, keepFailure = false)
    }

    /** Reloads the chosen range after the recap's error. */
    fun retryRange() {
        loadRange(_uiState.value.range, keepFailure = false)
    }

    private fun loadPage(refreshing: Boolean) {
        refreshJob?.cancel()
        _uiState.update {
            it.copy(
                overallFailure = it.overallFailure.takeIf { refreshing },
                openBooksFailed = it.openBooksFailed && refreshing,
                isRefreshing = refreshing,
                deviceToday = statsRepository.today(),
            )
        }
        val jobs = listOfNotNull(
            loadOverall(),
            loadRange(_uiState.value.range, keepFailure = refreshing),
            loadOpenBooks(),
        )
        if (refreshing) {
            refreshJob = viewModelScope.launch {
                jobs.joinAll()
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    private fun loadOverall(): Job {
        val token = ++overallToken
        overallJob?.cancel()
        return viewModelScope.launch {
            val result = statsRepository.load(StatsRange.Lifetime)
            if (token != overallToken) return@launch
            _uiState.update { state ->
                when (result) {
                    is StatsResult.Success -> state.copy(overall = result.summary, overallFailure = null)
                    // A failure only shows when there are no stats. With some on screen, they stay as they were.
                    else -> if (state.overall == null) state.copy(overallFailure = result.failure()) else state
                }
            }
        }.also { overallJob = it }
    }

    /** Loads the reader's open books, one more than the card shows, so it knows when there are more. */
    private fun loadOpenBooks(): Job {
        val token = ++openBooksToken
        openBooksJob?.cancel()
        return viewModelScope.launch {
            val result = libraryRepository.getRecentProgressFlow(IN_PROGRESS_REQUESTED).lastOrNull()
            if (token != openBooksToken) return@launch
            _uiState.update { state ->
                when (result) {
                    is RecentProgressResult.Success -> state.copy(openBooks = result.points, openBooksFailed = false)
                    // With books on screen, they stay as they were.
                    else -> if (state.openBooks == null) state.copy(openBooksFailed = true) else state
                }
            }
        }.also { openBooksJob = it }
    }

    /**
     * Loads [range] for the recap, or does nothing for Lifetime, which the overall load covers. [keepFailure] leaves an
     * error on screen until the answer arrives, as a pull to refresh does.
     */
    private fun loadRange(range: StatsRange, keepFailure: Boolean): Job? {
        if (range == StatsRange.Lifetime) return null
        val token = (rangeTokens[range] ?: 0) + 1
        rangeTokens[range] = token
        rangeJobs[range]?.cancel()
        if (!keepFailure) _uiState.update { it.copy(rangeFailures = it.rangeFailures - range) }
        return viewModelScope.launch {
            val result = statsRepository.load(range)
            if (token != rangeTokens[range]) return@launch
            _uiState.update { state ->
                when (result) {
                    is StatsResult.Success -> state.copy(
                        rangeSummaries = state.rangeSummaries + (range to result.summary),
                        rangeFailures = state.rangeFailures - range,
                    )
                    else -> if (range in state.rangeSummaries) {
                        state
                    } else {
                        state.copy(rangeFailures = state.rangeFailures + (range to result.failure()))
                    }
                }
            }
        }.also { rangeJobs[range] = it }
    }

    private fun StatsResult.failure(): StatsLoadFailure = when (this) {
        is StatsResult.Success -> error("A success is not a failure")
        StatsResult.NoServer -> StatsLoadFailure.SessionExpired
        is StatsResult.Failure -> when (error) {
            StatsError.Unreachable -> StatsLoadFailure.Unreachable
            StatsError.SessionExpired -> StatsLoadFailure.SessionExpired
            StatsError.UnexpectedResponse, is StatsError.Http -> StatsLoadFailure.WentWrong
        }
    }

    private companion object {
        const val KEY_RANGE = "stats_range"
    }
}

/** What fills the page under the title. [failure] is the cause of the page error, in the error states. */
enum class StatsScreenState(val failure: StatsLoadFailure? = null) {
    Loading,
    Loaded,
    NewReader,
    Unreachable(StatsLoadFailure.Unreachable),
    WentWrong(StatsLoadFailure.WentWrong),
    SessionExpired(StatsLoadFailure.SessionExpired),
    ;

    /** Whether the page shows its sections and the footer. Otherwise one message fills the page in their place. */
    val showsSections: Boolean get() = this == Loading || this == Loaded
}

/** Why a load with nothing on screen failed, with the heading and message its error shows. */
enum class StatsLoadFailure(@StringRes val title: Int, @StringRes val message: Int) {
    Unreachable(R.string.stats_unreachable_title, R.string.stats_unreachable_body),
    WentWrong(R.string.stats_went_wrong_title, R.string.stats_went_wrong_body),
    SessionExpired(R.string.stats_went_wrong_title, R.string.library_error_session_expired),
}

/** What the In progress card shows. */
sealed interface InProgressState {

    /** The open books haven't arrived, so the card shows placeholders. */
    data object Loading : InProgressState

    /** The card's rows. */
    data class Loaded(val inProgress: InProgress) : InProgressState

    /** The open books failed to load with none on screen, so the card isn't shown. */
    data object Hidden : InProgressState
}

/** What the time range recap shows below its tabs and label. */
sealed interface RecapState {

    /** The range's data hasn't arrived, so its cards show placeholders. */
    data object Loading : RecapState

    /** The range's [summary]. */
    data class Loaded(val summary: StatsSummary) : RecapState

    /** The range failed to load with nothing to show. */
    data class Failed(val failure: StatsLoadFailure) : RecapState
}

/**
 * What the Stats page shows.
 *
 * @property range The range the recap shows.
 * @property deviceToday Today on the device's calendar, as days since 1970-01-01, for the range label until the range
 *   has loaded.
 * @property overall The reader's overall stats, kept through failed reloads, or null until they first load.
 * @property overallFailure Why the overall stats failed to load with none on screen.
 * @property rangeSummaries Each range loaded so far, kept through failed reloads. Lifetime is [overall] instead.
 * @property rangeFailures Why a range failed to load with nothing to show for it.
 * @property openBooks The reader's open books, most recently opened first, kept through failed reloads, or null until
 *   they first load.
 * @property openBooksFailed Whether the open books failed to load with none on screen.
 * @property isRefreshing Whether a pull to refresh is in progress.
 */
data class StatsUIState(
    val range: StatsRange = StatsRange.Month,
    val deviceToday: Long = 0L,
    val overall: StatsSummary? = null,
    val overallFailure: StatsLoadFailure? = null,
    val rangeSummaries: Map<StatsRange, StatsSummary> = emptyMap(),
    val rangeFailures: Map<StatsRange, StatsLoadFailure> = emptyMap(),
    val openBooks: List<ResumePoint>? = null,
    val openBooksFailed: Boolean = false,
    val isRefreshing: Boolean = false,
) {

    /** What the In progress card shows. */
    val inProgressCard: InProgressState
        get() = when {
            openBooks != null -> InProgressState.Loaded(inProgress(openBooks))
            openBooksFailed -> InProgressState.Hidden
            else -> InProgressState.Loading
        }

    /** The In progress card's footer figure, such as "20 books", or null when it isn't shown. */
    val pace: String?
        get() = overall?.let { yearPace(it.asOfDay, it.booksPerMonth) }

    /** The state under the title. */
    val screen: StatsScreenState
        get() = when {
            overall != null -> if (overall.isNewReader()) StatsScreenState.NewReader else StatsScreenState.Loaded
            else -> when (overallFailure) {
                null -> StatsScreenState.Loading
                StatsLoadFailure.Unreachable -> StatsScreenState.Unreachable
                StatsLoadFailure.WentWrong -> StatsScreenState.WentWrong
                StatsLoadFailure.SessionExpired -> StatsScreenState.SessionExpired
            }
        }

    /** What the recap shows for [range]. */
    val recap: RecapState
        get() {
            val summary = if (range == StatsRange.Lifetime) overall else rangeSummaries[range]
            val failure = if (range == StatsRange.Lifetime) overallFailure else rangeFailures[range]
            return when {
                summary != null -> RecapState.Loaded(summary)
                failure != null -> RecapState.Failed(failure)
                else -> RecapState.Loading
            }
        }

    /** The recap's label: the range counted to the server's today, or to the device's until the range has loaded. */
    val rangeLabel: String
        get() = rangeLabel(range, (recap as? RecapState.Loaded)?.summary?.asOfDay ?: deviceToday)
}

/** Whether the reader has never read, listened or finished a book. Only meaningful for the overall summary. */
private fun StatsSummary.isNewReader(): Boolean = readingSeconds == 0L && listeningSeconds == 0L && booksFinished == 0
