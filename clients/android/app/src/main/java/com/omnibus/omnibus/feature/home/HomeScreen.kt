package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.omnibus.omnibus.feature.home.ui.GridEditing
import com.omnibus.omnibus.feature.home.ui.HomeAddSheet
import com.omnibus.omnibus.feature.home.ui.HomeSizeSheet
import com.omnibus.omnibus.feature.home.ui.Lifted
import com.omnibus.omnibus.ui.components.TextLinkButton
import com.omnibus.omnibus.ui.theme.Radius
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

/** The height of the row above the grid, which holds the wordmark and, later, the edit controls. */
private val TopBarHeight = 48.dp

/** How far down Home the wash reaches before it has faded into the page. */
private val WashHeight = 420.dp

/**
 * The Home tab: the reader's widgets on a grid, with a notice the one time their layout was reset.
 *
 * Stateful wrapper that feeds [HomeScreenContent] from [HomeViewModel].
 *
 * @param navigation Where Home's taps lead. The shell fills in its destinations; the view model's intents are added here.
 * @param notice A finished sentence to tell the reader once, such as that an account was deleted.
 * @param onNoticeShown Called once [notice] has been handed to the snackbar, so the caller clears it.
 */
@Composable
internal fun HomeScreen(
    navigation: HomeIntents,
    modifier: Modifier = Modifier,
    notice: String? = null,
    onNoticeShown: () -> Unit = {},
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
            is HomeOpening.BookDetail -> navigation.onOpenBook(opening.uuid)
            is HomeOpening.Resume -> when (val target = opening.target) {
                is ResumeTarget.Reader -> navigation.onOpenReader(target.bookUuid)
                is ResumeTarget.Player -> navigation.onOpenPlayer(target.bookUuid, target.bookFileId)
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
            navigation.onOpenRequest(uuid)
            addRequestViewModel.opened()
        }
    }

    val intents = navigation.copy(
        onResume = viewModel::resume,
        onRetry = viewModel::retry,
        onPageShown = viewModel::pageShown,
        onStartEditing = viewModel::startEditing,
        onDone = viewModel::done,
        onRemove = viewModel::remove,
        onResize = viewModel::resize,
        onSetOption = viewModel::setOption,
        onAdd = viewModel::add,
        onMove = viewModel::move,
        onAddRequest = {
            addRequestViewModel.updateQuery("")
            showsAddRequest = true
        },
    )
    HomeScreenContent(uiState, snackbarHostState, intents, modifier, notice, onNoticeShown)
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
                navigation.onOpenRequest(uuid)
            },
            onClose = { showsAddRequest = false },
        )
    }
}

/** The empty + after the last widget in edit mode, which opens Add a Widget. It is not a widget, so no kind is its own. */
internal val AddSlot = HomeItem(WidgetKind.Scanner, WidgetSize.OneByOne, mapOf("slot" to "add"))

/** Test tags for Home's own chrome. */
internal object HomeTestTags {
    const val PENCIL = "home-pencil"
    const val ADD = "home-add"
    const val DONE = "home-done"
    const val ADD_SLOT = "home-add-slot"
}

/**
 * Home's layout, without the ViewModel. Internal so screenshot tests can render each state.
 *
 * @param notice A finished sentence to tell the reader once, such as that an account was deleted, when Home is the tab the shell opens on.
 * @param onNoticeShown Called once [notice] has been handed to the snackbar, so the caller clears it.
 */
@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    snackbarHostState: SnackbarHostState,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
    notice: String? = null,
    onNoticeShown: () -> Unit = {},
) {
    val palette = OmnibusTheme.palette
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    // Handed back as soon as it is shown, so a recomposition or a return to this tab can't show it twice.
    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        onNoticeShown()
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val wash = uiState.wash?.let { book ->
        remember(book, palette.bg0) { homeWashColors(book.coverIdentity().tone, isLightGround(palette.bg0)) }
    }
    val washPx = with(LocalDensity.current) { WashHeight.toPx() }
    var sizeSheet by rememberSaveable { mutableStateOf<WidgetKind?>(null) }
    var showsAddSheet by rememberSaveable { mutableStateOf(false) }
    var lifted by remember { mutableStateOf<Lifted?>(null) }
    var target by remember { mutableIntStateOf(-1) }
    // Leaving edit mode drops anything half-lifted and any sheet it opened.
    LaunchedEffect(uiState.editing) {
        if (!uiState.editing) {
            lifted = null
            sizeSheet = null
            showsAddSheet = false
        }
    }
    BackHandler(enabled = uiState.editing, onBack = intents.onDone)
    Box(
        modifier
            .fillMaxSize()
            .then(if (wash != null) Modifier.background(Brush.verticalGradient(listOf(wash, palette.bg0), endY = washPx)) else Modifier),
    ) {
        Column(Modifier.fillMaxSize()) {
            HomeTopBar(
                editing = uiState.editing,
                hasNewKinds = uiState.hasNewKinds,
                onEdit = intents.onStartEditing,
                onAdd = { showsAddSheet = true },
                onDone = intents.onDone,
                modifier = Modifier.height(TopBarHeight),
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // While a widget is lifted the others repack around where it would land.
                val shown = remember(uiState.items, lifted?.item, target) {
                    lifted?.let { uiState.items.movedTo(it.item, target) } ?: uiState.items
                }
                val laidOut = if (uiState.editing) shown + AddSlot else shown
                val arrangement = remember(maxWidth, maxHeight, laidOut) { homeArrangement(maxWidth, maxHeight, laidOut) }
                val editing = if (uiState.editing) {
                    GridEditing(
                        onTap = { sizeSheet = it.kind },
                        onRemove = { intents.onRemove(it.kind) },
                        lifted = lifted,
                        onLift = { item, topLeft ->
                            lifted = Lifted(item, topLeft)
                            target = uiState.items.indexOf(item)
                        },
                        onLiftMove = { delta ->
                            lifted?.let { l ->
                                val moved = l.copy(topLeft = l.topLeft + delta)
                                lifted = moved
                                val rects = arrangement.itemRects(shown, density)
                                val rect = rects.getOrNull(shown.indexOf(l.item))
                                val centre = rect?.let { Offset(moved.topLeft.x + it.width / 2, moved.topLeft.y + it.height / 2) } ?: moved.topLeft
                                target = dropIndex(rects, centre)
                            }
                        },
                        onDrop = {
                            lifted?.let { intents.onMove(it.item.kind, target) }
                            lifted = null
                            target = -1
                        },
                        onMoveBy = { item, places ->
                            val to = uiState.items.indexOf(item) + places
                            if (to in uiState.items.indices) intents.onMove(item.kind, to)
                        },
                    )
                } else {
                    null
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    HomeGrid(arrangement, editing = editing, isEditable = { it != AddSlot }) { item ->
                        if (item == AddSlot) {
                            AddOutline(onClick = { showsAddSheet = true })
                        } else {
                            HomeWidget(item, uiState.states[item.kind] ?: WidgetState.Loading, uiState.viewer, intents)
                        }
                    }
                    Spacer(Modifier.height(HomeMargin))
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
    sizeSheet?.let { kind ->
        uiState.items.firstOrNull { it.kind == kind }?.let { item ->
            HomeSizeSheet(
                item = item,
                onResize = { intents.onResize(kind, it) },
                onOption = { key, value -> intents.onSetOption(kind, key, value) },
                onClose = { sizeSheet = null },
            )
        }
    }
    if (showsAddSheet) {
        HomeAddSheet(
            addable = uiState.addable,
            onAdd = { kind, size -> intents.onAdd(kind, size) },
            onClose = { showsAddSheet = false },
        )
    }
}

@Composable
private fun AddOutline(onClick: () -> Unit) {
    val palette = OmnibusTheme.palette
    // White reads on a dark page; a light page needs a darker line to be seen at all.
    val dashes = if (OmnibusTheme.isDark) Color.White.copy(alpha = 0.7f) else palette.ink3
    val label = stringResource(R.string.home_edit_add)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                drawRoundRect(
                    color = dashes,
                    cornerRadius = CornerRadius(Radius.lg.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(HomeTestTags.ADD_SLOT),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_reader_plus), contentDescription = null, tint = palette.ink2, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun HomeTopBar(
    editing: Boolean,
    hasNewKinds: Boolean,
    onEdit: () -> Unit,
    onAdd: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
            modifier = Modifier.weight(1f),
        )
        if (editing) {
            val addLabel = stringResource(R.string.home_edit_add)
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(role = Role.Button, onClick = onAdd)
                    .semantics { contentDescription = addLabel }
                    .testTag(HomeTestTags.ADD),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_reader_plus), contentDescription = null, tint = palette.ink0, modifier = Modifier.size(22.dp))
            }
            TextLinkButton(
                text = stringResource(R.string.home_edit_done),
                color = palette.accent,
                size = 15,
                onClick = onDone,
                modifier = Modifier.testTag(HomeTestTags.DONE),
            )
        } else {
            val editLabel = stringResource(if (hasNewKinds) R.string.home_edit_new_widgets else R.string.home_edit)
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(role = Role.Button, onClick = onEdit)
                    .semantics { contentDescription = editLabel }
                    .testTag(HomeTestTags.PENCIL),
                contentAlignment = Alignment.Center,
            ) {
                // The glyph and the dot sit in the 40dp box they were drawn in; the touch target around it is 48dp.
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_home_pencil), contentDescription = null, tint = palette.ink0, modifier = Modifier.size(22.dp))
                    if (hasNewKinds) {
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(8.dp).background(palette.accent, CircleShape))
                    }
                }
            }
        }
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
