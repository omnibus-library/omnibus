package com.omnibus.omnibus.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.omnibus.omnibus.feature.home.ui.GridEditing
import com.omnibus.omnibus.feature.home.ui.HomeAddSheet
import com.omnibus.omnibus.feature.home.ui.HomeSizeSheet
import com.omnibus.omnibus.feature.home.ui.Lifted
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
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
import com.omnibus.omnibus.feature.home.widgets.WidgetCardRadius
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlinx.coroutines.launch

/** The height of the row above the grid, which holds the title and the edit controls, and the gap under them. */
private val TopBarHeight = 58.dp

/** The space between the status bar and the title. */
private val TopBarInset = 10.dp

/** How far down Home the wash reaches before it has faded into the page. */
private val WashHeight = 440.dp

/** The round buttons on the top bar. */
private val TopBarButtonSize = 36.dp
private val TopBarIconSize = 18.dp

/** The room above the first row, so a badge on the top left of a widget on it isn't cut off by the scroll. */
private val GridTopRoom = 8.dp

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
    var sizeSheet by rememberSaveable { mutableStateOf<WidgetKind?>(null) }
    var showsAddSheet by rememberSaveable { mutableStateOf(false) }
    var lifted by remember { mutableStateOf<Lifted?>(null) }
    var target by remember { mutableIntStateOf(-1) }
    // While a widget is lifted the others repack around where it would land, and the wash follows the new first one.
    val shown = remember(uiState.items, lifted?.item, target) {
        lifted?.let { uiState.items.movedTo(it.item, target) } ?: uiState.items
    }
    // The wash follows the live order only once a drag changes which widget leads; otherwise it keeps the page the leader is on.
    val leaderChanged = shown.firstOrNull() != uiState.items.firstOrNull()
    val washBook = if (lifted != null && leaderChanged) leadingWashBook(shown, uiState.states, 0) else uiState.wash
    val wash = washBook?.let { book ->
        remember(book, palette.bg0) { homeWashColors(book.coverIdentity().tone, isLightGround(palette.bg0)) }
    }
    val washPx = with(LocalDensity.current) { WashHeight.toPx() }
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
                                val here = arrangement.itemRects(shown, density)
                                val rect = here.getOrNull(shown.indexOf(l.item))
                                val centre = rect?.let { Offset(moved.topLeft.x + it.width / 2, moved.topLeft.y + it.height / 2) } ?: moved.topLeft
                                val rectsFor = { order: List<HomeItem> -> homeArrangement(maxWidth, maxHeight, order + AddSlot).itemRects(order, density) }
                                target = dropTarget(l.item, shown, centre, here, rectsFor) ?: target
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
                        sized = sizeSheet,
                        heroCardShown = { item -> (uiState.states[item.kind] as? WidgetState.Loaded)?.value.let { it is WidgetData.CurrentRead && it.points.isNotEmpty() } },
                    )
                } else {
                    null
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(GridTopRoom))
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
    val label = stringResource(R.string.home_edit_add)
    val shape = RoundedCornerShape(WidgetCardRadius)
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.ink0.copy(alpha = 0.03f), shape)
            .drawBehind {
                drawRoundRect(
                    color = palette.ink0.copy(alpha = 0.32f),
                    cornerRadius = CornerRadius(WidgetCardRadius.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(HomeTestTags.ADD_SLOT),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_reader_plus), contentDescription = null, tint = palette.ink0, modifier = Modifier.size(28.dp))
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
        modifier = modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.screen, top = TopBarInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.home_title),
            style = displayTextStyle(34, palette.ink0, FontWeight.SemiBold),
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (editing) {
            val addLabel = stringResource(R.string.home_edit_add)
            TopBarButton(addLabel, onAdd, HomeTestTags.ADD) {
                Icon(painterResource(R.drawable.ic_reader_plus), contentDescription = null, tint = palette.ink1, modifier = Modifier.size(TopBarIconSize))
            }
            Spacer(Modifier.width(Spacing.sm))
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(role = Role.Button, onClick = onDone)
                    .testTag(HomeTestTags.DONE),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 72.dp, height = TopBarButtonSize).background(palette.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.home_edit_done), style = uiTextStyle(14, FontWeight.SemiBold, palette.accentInk))
                }
            }
        } else {
            val editLabel = stringResource(if (hasNewKinds) R.string.home_edit_new_widgets else R.string.home_edit)
            TopBarButton(editLabel, onEdit, HomeTestTags.PENCIL) {
                Icon(painterResource(R.drawable.ic_home_pencil), contentDescription = null, tint = palette.ink1, modifier = Modifier.size(TopBarIconSize))
                if (hasNewKinds) {
                    // A dot on the circle's top right, ringed in the page's colour so it reads over the wash.
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = (-3).dp)
                            .size(14.dp)
                            .background(palette.bg0, CircleShape)
                            .padding(2.dp)
                            .background(palette.accent, CircleShape),
                    )
                }
            }
        }
    }
}

/** A round button on the top bar: a 36dp bg2 circle holding [icon], with a 48dp touch target around it. */
@Composable
private fun TopBarButton(label: String, onClick: () -> Unit, tag: String, icon: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(TopBarButtonSize).background(OmnibusTheme.palette.bg2, CircleShape), contentAlignment = Alignment.Center, content = icon)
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
