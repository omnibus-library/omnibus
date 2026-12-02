package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.feature.stats.StatsScreenState
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.feature.stats.StatsViewModel
import com.omnibus.omnibus.feature.stats.activityGrid
import com.omnibus.omnibus.ui.components.ErrorStateView
import com.omnibus.omnibus.ui.components.LoadingStateView
import com.omnibus.omnibus.ui.components.Masthead
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the Stats page, so UI tests can find its parts. */
internal object StatsScreenTestTags {
    const val PAGE_SCROLLER = "stats-page-scroller"
}

/** The Stats tab: the signed-in reader's reading activity. It loads each time it comes on screen. */
@Composable
fun StatsScreen(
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
        modifier = modifier,
    )
}

/**
 * The page's content for [uiState]: the masthead, which stays put, then the state's view, which scrolls and can be
 * pulled to refresh.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StatsContent(
    uiState: StatsUIState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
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
                        StatsScreenState.Loaded -> ActivitySection(checkNotNull(uiState.activity))

                        StatsScreenState.Loading -> CentredState(Modifier.heightIn(min = height)) {
                            LoadingStateView(label = stringResource(R.string.stats_loading))
                        }

                        StatsScreenState.Unreachable -> CentredState(Modifier.heightIn(min = height)) {
                            StatsError(R.string.stats_unreachable_title, R.string.stats_unreachable_body, onRetry)
                        }

                        StatsScreenState.WentWrong -> CentredState(Modifier.heightIn(min = height)) {
                            StatsError(R.string.stats_went_wrong_title, R.string.stats_went_wrong_body, onRetry)
                        }

                        StatsScreenState.SessionExpired -> CentredState(Modifier.heightIn(min = height)) {
                            StatsError(R.string.stats_went_wrong_title, R.string.library_error_session_expired, onRetry)
                        }
                    }
                }
            }
        }
    }
}

/** Centres a state view in at least the space under the masthead, and lets it grow past that rather than clip. */
@Composable
private fun CentredState(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun StatsError(title: Int, message: Int, onRetry: () -> Unit) {
    ErrorStateView(
        title = stringResource(title),
        message = stringResource(message),
        actionLabel = stringResource(R.string.stats_try_again),
        onRetry = onRetry,
        actionModifier = Modifier.minimumInteractiveComponentSize(),
    )
}

/** The "Activity" label, the chart, its legend, and a line saying so when the chart is empty. */
@Composable
private fun ActivitySection(activity: ReadingActivity) {
    val palette = OmnibusTheme.palette
    val grid = remember(activity) { activityGrid(activity) }
    val inset = Modifier.padding(horizontal = Spacing.screen)

    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.stats_activity_label).uppercase(),
            style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
            modifier = inset.semantics { heading() },
        )
        ActivityChart(grid = grid, contentPadding = PaddingValues(horizontal = Spacing.screen))
        ActivityLegend(inset)
        if (grid.activeDays == 0) {
            Text(
                text = stringResource(R.string.stats_activity_empty),
                style = uiTextStyle(13.5.sp, FontWeight.Normal, palette.ink2),
                modifier = inset,
            )
        }
    }
}

@Composable
@PreviewLightDark
private fun StatsContentPreview() {
    OmnibusTheme {
        StatsContent(
            uiState = StatsUIState(
                activity = ReadingActivity(lastDay = 20_000L, busiestDaySeconds = 3_600L, secondsByDay = mapOf(20_000L to 1_800L)),
            ),
            onRefresh = {},
            onRetry = {},
        )
    }
}
