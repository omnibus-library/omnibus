package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.ui.HomeGrid
import com.omnibus.omnibus.feature.home.widgets.HomeWidget
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle

/** The height of the row above the grid, which holds the wordmark and, later, the edit controls. */
private val TopBarHeight = 48.dp

/**
 * The Home tab: the reader's widgets on a grid, with a notice the one time their layout was reset.
 *
 * Stateful wrapper that feeds [HomeScreenContent] from [HomeViewModel].
 */
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val resetMessage = stringResource(R.string.home_reset_notice)

    // Cleared after the notice goes, so leaving Home while it shows brings it back, and nothing else does.
    LaunchedEffect(uiState.resetNotice) {
        if (uiState.resetNotice) {
            snackbarHostState.showSnackbar(resetMessage)
            viewModel.resetNoticeShown()
        }
    }

    HomeScreenContent(uiState, snackbarHostState, modifier)
}

/** Home's layout, without the ViewModel. Internal so screenshot tests can render each state. */
@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            HomeTopBar(Modifier.height(TopBarHeight))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val arrangement = remember(maxWidth, maxHeight, uiState.items) {
                    homeArrangement(maxWidth, maxHeight, uiState.items)
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    HomeGrid(arrangement) { item -> HomeWidget(item) }
                    Spacer(Modifier.height(HomeMargin))
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun HomeTopBar(modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Image rather than Icon, so the mark keeps its own colours and is never tinted.
        Image(painterResource(R.drawable.omnibus_stoat), contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = displayTextStyle(16, palette.ink2, FontWeight.Medium).copy(letterSpacing = 0.3.sp),
        )
    }
}

@Composable
@PreviewLightDark
private fun HomeScreenPreview() {
    OmnibusTheme {
        HomeScreenContent(
            uiState = HomeUiState(
                items = listOf(
                    HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
                    HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
                    HomeItem(WidgetKind.Requests, WidgetSize.OneByOne),
                ),
            ),
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}
