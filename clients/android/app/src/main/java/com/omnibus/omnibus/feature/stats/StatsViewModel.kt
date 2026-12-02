package com.omnibus.omnibus.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.ReadingActivityResult
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the Stats page. The screen calls [load] each time it comes on screen, so the view model loads nothing on its own.
 * While there is no chart, a load shows the saved one before it asks the server. Each load is tagged, so a superseded
 * load never overwrites a newer one.
 */
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val statsRepository: StatsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StatsUIState())

    /** The page's state. */
    val uiState: StateFlow<StatsUIState> = _uiState.asStateFlow()

    /** Bumped by every load, so results from an older load are ignored. */
    private var loadToken = 0
    private var loadJob: Job? = null

    /** Loads the activity because the page came on screen. A chart already there stays until the new one arrives. */
    fun load() = load(refreshing = false)

    /** Reloads the activity for pull to refresh. What is on screen, an error included, stays until the result arrives. */
    fun refresh() = load(refreshing = true)

    /** Reloads the activity after a full-screen error. */
    fun retry() = load(refreshing = false)

    private fun load(refreshing: Boolean) {
        val token = ++loadToken
        loadJob?.cancel()
        _uiState.update { it.copy(loadFailure = it.loadFailure.takeIf { refreshing }, isRefreshing = refreshing) }
        loadJob = viewModelScope.launch {
            if (_uiState.value.activity == null) showSaved(token)
            val result = statsRepository.refresh()
            if (token != loadToken) return@launch
            _uiState.update { it.applied(result).copy(isRefreshing = false) }
        }
    }

    /** Puts the saved chart up, if there is one, so it doesn't wait for the server. */
    private suspend fun showSaved(token: Int) {
        val saved = statsRepository.savedActivity() ?: return
        if (token != loadToken) return
        _uiState.update { it.copy(activity = saved, loadFailure = null) }
    }

    private fun StatsUIState.applied(result: ReadingActivityResult): StatsUIState = when (result) {
        is ReadingActivityResult.Success -> copy(activity = result.activity, loadFailure = null)
        ReadingActivityResult.NoServer -> failed(StatsLoadFailure.SessionExpired)
        is ReadingActivityResult.Failure -> failed(
            when (result.error) {
                StatsError.Unreachable -> StatsLoadFailure.Unreachable
                StatsError.SessionExpired -> StatsLoadFailure.SessionExpired
                StatsError.UnexpectedResponse, is StatsError.Http -> StatsLoadFailure.WentWrong
            },
        )
    }

    /** A failure only shows when there is no chart. With one on screen, it stays as it was. */
    private fun StatsUIState.failed(failure: StatsLoadFailure): StatsUIState =
        if (activity == null) copy(loadFailure = failure) else this
}

/** What fills the page under the title. */
enum class StatsScreenState { Loading, Loaded, Unreachable, WentWrong, SessionExpired }

/** Why a load with no chart on screen failed. */
enum class StatsLoadFailure { Unreachable, WentWrong, SessionExpired }

/**
 * What the Stats page shows.
 *
 * @property activity The activity last loaded or saved, kept through failed reloads, or null while there is neither.
 * @property loadFailure Why there is no activity, when a load failed with none on screen.
 * @property isRefreshing Whether a pull to refresh is in progress.
 */
data class StatsUIState(
    val activity: ReadingActivity? = null,
    val loadFailure: StatsLoadFailure? = null,
    val isRefreshing: Boolean = false,
) {

    /** The state under the title. */
    val screen: StatsScreenState
        get() = when {
            activity != null -> StatsScreenState.Loaded
            else -> when (loadFailure) {
                null -> StatsScreenState.Loading
                StatsLoadFailure.Unreachable -> StatsScreenState.Unreachable
                StatsLoadFailure.WentWrong -> StatsScreenState.WentWrong
                StatsLoadFailure.SessionExpired -> StatsScreenState.SessionExpired
            }
        }
}
