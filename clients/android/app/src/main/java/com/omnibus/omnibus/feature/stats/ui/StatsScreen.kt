package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.InProgressState
import com.omnibus.omnibus.feature.stats.StatsLoadFailure
import com.omnibus.omnibus.feature.stats.StatsScreenState
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.feature.stats.StatsViewModel
import com.omnibus.omnibus.feature.stats.activityGrid
import com.omnibus.omnibus.feature.stats.booksByMonth
import com.omnibus.omnibus.feature.stats.recentlyFinished
import com.omnibus.omnibus.ui.components.EmptyStateView
import com.omnibus.omnibus.ui.components.ErrorStateView
import com.omnibus.omnibus.ui.components.Masthead
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the Stats page, so UI tests can find its parts. */
internal object StatsScreenTestTags {
    const val PAGE_SCROLLER = "stats-page-scroller"
    const val GENERAL_STATS = "stats-general"
    const val FOOTER = "stats-footer"
}

/**
 * The Stats tab: the signed-in reader's own stats. It loads each time it comes on screen.
 *
 * @param onOpenBook Called with a book's uuid when the reader taps it.
 */
@Composable
fun StatsScreen(
    onOpenBook: (uuid: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()

    // Resuming covers the first open, a return to the tab and a return to the app.
    LifecycleResumeEffect(viewModel) {
        viewModel.load()
        onPauseOrDispose {}
    }

    StatsContent(
        uiState = uiState,
        onRefresh = viewModel::refresh,
        onRetry = viewModel::retry,
        onSelectRange = viewModel::selectRange,
        onRetryRange = viewModel::retryRange,
        onOpenBook = onOpenBook,
        modifier = modifier,
    )
}

/**
 * The page's content for [uiState]: the masthead, which stays put, then the state's view, which scrolls and can be
 * pulled to refresh. While loading and once loaded, that is the header, the time range recap, general stats and the
 * footer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StatsContent(
    uiState: StatsUIState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectRange: (StatsRange) -> Unit,
    onRetryRange: () -> Unit,
    onOpenBook: (uuid: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(OmnibusTheme.palette.bg0)) {
        Masthead(title = stringResource(R.string.stats_title))
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val height = maxHeight
                // Every state scrolls, so a short window can reach all of it and a pull always has something to drag.
                Column(
                    Modifier
                        .fillMaxSize()
                        .testTag(StatsScreenTestTags.PAGE_SCROLLER)
                        .verticalScroll(rememberScrollState()),
                ) {
                    when (uiState.screen) {
                        StatsScreenState.Loading, StatsScreenState.Loaded -> StatsSections(
                            uiState = uiState,
                            onSelectRange = onSelectRange,
                            onRetryRange = onRetryRange,
                            onOpenBook = onOpenBook,
                        )

                        StatsScreenState.NewReader -> CentredState(Modifier.heightIn(min = height)) {
                            EmptyStateView(
                                title = stringResource(R.string.stats_new_reader_title),
                                message = stringResource(R.string.stats_new_reader_body),
                                glyph = R.drawable.ic_tab_stats,
                            )
                        }

                        StatsScreenState.Unreachable -> CentredState(Modifier.heightIn(min = height)) {
                            StatsError(StatsLoadFailure.Unreachable, onRetry)
                        }

                        StatsScreenState.WentWrong -> CentredState(Modifier.heightIn(min = height)) {
                            StatsError(StatsLoadFailure.WentWrong, onRetry)
                        }

                        StatsScreenState.SessionExpired -> CentredState(Modifier.heightIn(min = height)) {
                            StatsError(StatsLoadFailure.SessionExpired, onRetry)
                        }
                    }
                }
            }
        }
    }
}

/** The header, the time range recap, general stats and the footer. A section with nothing to show takes no space. */
@Composable
private fun StatsSections(
    uiState: StatsUIState,
    onSelectRange: (StatsRange) -> Unit,
    onRetryRange: () -> Unit,
    onOpenBook: (uuid: String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        StatsHeader(
            overall = uiState.overall,
            deviceToday = uiState.deviceToday,
            modifier = Modifier.padding(start = Spacing.screen, top = Spacing.md, end = Spacing.screen),
        )
        RangeRecap(
            range = uiState.range,
            label = uiState.rangeLabel,
            recap = uiState.recap,
            onSelectRange = onSelectRange,
            onRetryRange = onRetryRange,
        )
        ProvideStatsSurface(pageCardSurface()) {
            GeneralStats(
                overall = uiState.overall,
                inProgress = uiState.inProgressCard,
                pace = uiState.pace,
                onOpenBook = onOpenBook,
                modifier = Modifier.padding(horizontal = Spacing.screen),
            )
        }
        Text(
            text = stringResource(R.string.stats_footer),
            style = uiTextStyle(12.sp, FontWeight.Normal, OmnibusTheme.palette.ink3),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screen)
                .testTag(StatsScreenTestTags.FOOTER),
        )
    }
}

/**
 * The cards that don't follow the range, in their order. [overall] is null while the stats load. The In progress card
 * is left out when the open books couldn't load. Recently finished and books by month are all time, so they read
 * [overall] too.
 */
@Composable
private fun GeneralStats(
    overall: StatsSummary?,
    inProgress: InProgressState,
    pace: String?,
    onOpenBook: (uuid: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val grid = remember(overall) { overall?.let { activityGrid(it.activity) } }
    val finished = remember(overall) { overall?.let { recentlyFinished(it.finishedBooks) } }
    val byMonth = remember(overall) { overall?.let { booksByMonth(it.asOfDay, it.booksPerMonth) } }
    val item = Modifier.statsGridItem(CARD_MIN_WIDTH)
    StatsGrid(modifier.testTag(StatsScreenTestTags.GENERAL_STATS)) {
        ActivityCard(grid = grid, modifier = item)
        if (inProgress != InProgressState.Hidden) {
            InProgressCard(state = inProgress, pace = pace, onOpenBook = onOpenBook, modifier = item)
        }
        RecentlyFinishedCard(rows = finished, onOpenBook = onOpenBook, modifier = item)
        BooksByMonthCard(month = byMonth, modifier = item)
    }
}

/** Centres a state view in at least the space under the masthead, and lets it grow past that rather than clip. */
@Composable
private fun CentredState(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
}

/** The error for [failure], with "Try again" calling [onRetry]. */
@Composable
internal fun StatsError(
    failure: StatsLoadFailure,
    onRetry: () -> Unit,
    background: Color = OmnibusTheme.palette.bg0,
) {
    val (title, message) = when (failure) {
        StatsLoadFailure.Unreachable -> R.string.stats_unreachable_title to R.string.stats_unreachable_body
        StatsLoadFailure.WentWrong -> R.string.stats_went_wrong_title to R.string.stats_went_wrong_body
        StatsLoadFailure.SessionExpired -> R.string.stats_went_wrong_title to R.string.library_error_session_expired
    }
    ErrorStateView(
        title = stringResource(title),
        message = stringResource(message),
        actionLabel = stringResource(R.string.stats_try_again),
        onRetry = onRetry,
        background = background,
        actionModifier = Modifier.minimumInteractiveComponentSize(),
    )
}

@Composable
@PreviewLightDark
private fun StatsContentPreview() {
    OmnibusTheme {
        StatsContent(
            uiState = StatsUIState(),
            onRefresh = {},
            onRetry = {},
            onSelectRange = {},
            onRetryRange = {},
            onOpenBook = {},
        )
    }
}
