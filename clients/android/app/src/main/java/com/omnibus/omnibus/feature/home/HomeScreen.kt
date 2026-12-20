package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.ui.HomeGrid
import com.omnibus.omnibus.feature.library.ResumeTarget
import com.omnibus.omnibus.feature.requests.add.AddRequestSheet
import com.omnibus.omnibus.feature.requests.add.AddRequestViewModel
import com.omnibus.omnibus.feature.requests.rememberRequestWording
import com.omnibus.omnibus.feature.requests.requestedBooks
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.library.ui.isLightGround
import com.omnibus.omnibus.feature.home.widgets.HomeWidget
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle

/** The height of the row above the grid, which holds the wordmark and, later, the edit controls. */
private val TopBarHeight = 48.dp

/** How far down Home the wash reaches before it has faded into the page. */
private val WashHeight = 420.dp

/**
 * The Home tab: the reader's widgets on a grid, with a notice the one time their layout was reset.
 *
 * Stateful wrapper that feeds [HomeScreenContent] from [HomeViewModel].
 *
 * @param onOpenReader Opens the reader for a book, at the saved position.
 * @param onOpenPlayer Opens the player for a book, at the given file or the saved one when it is null.
 * @param onOpenBook Opens a book's page.
 * @param onOpenLibrary Opens the Library tab.
 * @param onOpenRequests Opens the Requests list.
 * @param onOpenRequest Opens a book's request page, which also follows a request started from the Request a book sheet.
 * @param onOpenClubs Opens the reader's clubs.
 * @param onOpenStats Opens the reader's stats.
 */
@Composable
fun HomeScreen(
    onOpenReader: (bookUuid: String) -> Unit,
    onOpenPlayer: (bookUuid: String, bookFileId: Long?) -> Unit,
    onOpenBook: (bookUuid: String) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenRequests: () -> Unit,
    onOpenRequest: (bookUuid: String) -> Unit,
    onOpenClubs: () -> Unit,
    onOpenStats: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
    addRequestViewModel: AddRequestViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val addState by addRequestViewModel.uiState.collectAsState()
    var showsAddRequest by rememberSaveable { mutableStateOf(false) }
    val wording = rememberRequestWording()
    // The books whose ebook request is going, when the Requests widget has listed them, so one opens rather than starts again.
    val requested = remember(uiState.states[WidgetKind.Requests]) {
        (((uiState.states[WidgetKind.Requests] as? WidgetState.Loaded)?.value) as? WidgetData.Requests)
            ?.let { requestedBooks(it.listings) }
            .orEmpty()
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val resetMessage = stringResource(R.string.home_reset_notice)

    // Runs each time Home enters composition, so a book read since shows its new place.
    LaunchedEffect(Unit) { viewModel.shown() }

    LaunchedEffect(uiState.opening) {
        when (val opening = uiState.opening) {
            null -> return@LaunchedEffect
            is HomeOpening.BookDetail -> onOpenBook(opening.uuid)
            is HomeOpening.Resume -> when (val target = opening.target) {
                is ResumeTarget.Reader -> onOpenReader(target.bookUuid)
                is ResumeTarget.Player -> onOpenPlayer(target.bookUuid, target.bookFileId)
            }
        }
        viewModel.openingHandled()
    }

    // Cleared after the notice goes, so leaving Home while it shows brings it back, and nothing else does.
    LaunchedEffect(uiState.resetNotice) {
        if (uiState.resetNotice) {
            snackbarHostState.showSnackbar(resetMessage)
            viewModel.resetNoticeShown()
        }
    }

    // A start that succeeded hides the sheet, then opens the request page from Home's own stack.
    LaunchedEffect(addState.pendingOpen) {
        addState.pendingOpen?.let { uuid ->
            showsAddRequest = false
            onOpenRequest(uuid)
            addRequestViewModel.opened()
        }
    }

    val intents = HomeIntents(
        onResume = viewModel::resume,
        onRetry = viewModel::retry,
        onPageShown = viewModel::pageShown,
        onOpenBook = onOpenBook,
        onOpenLibrary = onOpenLibrary,
        onOpenRequests = onOpenRequests,
        onOpenRequest = onOpenRequest,
        onOpenClubs = onOpenClubs,
        onOpenStats = onOpenStats,
        onAddRequest = {
            addRequestViewModel.updateQuery("")
            showsAddRequest = true
        },
    )
    HomeScreenContent(uiState, snackbarHostState, intents, modifier)
    if (showsAddRequest) {
        AddRequestSheet(
            uiState = addState,
            requested = requested,
            wording = wording,
            onQueryChange = addRequestViewModel::updateQuery,
            onRequestLibrary = { addRequestViewModel.startFromLibrary(it.uuid) },
            onRequestRecord = { addRequestViewModel.startFromRecord(it, requested) },
            onOpen = { uuid ->
                showsAddRequest = false
                onOpenRequest(uuid)
            },
            onClose = { showsAddRequest = false },
        )
    }
}

/** Home's layout, without the ViewModel. Internal so screenshot tests can render each state. */
@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    snackbarHostState: SnackbarHostState,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    val wash = uiState.wash?.let { book ->
        remember(book, palette.bg0) { homeWashColors(book.coverIdentity().tone, isLightGround(palette.bg0)) }
    }
    val washPx = with(LocalDensity.current) { WashHeight.toPx() }
    Box(
        modifier
            .fillMaxSize()
            .then(if (wash != null) Modifier.background(Brush.verticalGradient(listOf(wash, palette.bg0), endY = washPx)) else Modifier),
    ) {
        Column(Modifier.fillMaxSize()) {
            HomeTopBar(Modifier.height(TopBarHeight))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val arrangement = remember(maxWidth, maxHeight, uiState.items) {
                    homeArrangement(maxWidth, maxHeight, uiState.items)
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    HomeGrid(arrangement) { item ->
                        HomeWidget(item, uiState.states[item.kind] ?: WidgetState.Loading, uiState.viewer, intents)
                    }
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
            intents = HomeIntents(),
        )
    }
}
