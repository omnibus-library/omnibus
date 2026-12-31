package com.omnibus.omnibus.feature.home.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.option
import com.omnibus.omnibus.data.home.optionValue
import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.feature.home.AddableWidget
import com.omnibus.omnibus.feature.home.HeroSlotHeight
import com.omnibus.omnibus.feature.home.HomeGutter
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.isHero
import com.omnibus.omnibus.feature.home.widgets.HomeWidget
import com.omnibus.omnibus.feature.home.widgets.captions
import com.omnibus.omnibus.feature.home.widgets.description
import com.omnibus.omnibus.feature.home.widgets.icon
import com.omnibus.omnibus.feature.home.widgets.title
import com.omnibus.omnibus.feature.library.ui.labelRes
import com.omnibus.omnibus.feature.shell.RailBreakpoint
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoLabelStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlinx.coroutines.launch

/** Test tags for Home's sheets. */
internal object HomeSheetTags {
    const val SIZE_SHEET = "home-size-sheet"
    const val ADD_SHEET = "home-add-sheet"
    const val OPTIONS_ROW = "home-options-row"
    const val ADD_TO_HOME = "home-add-to-home"
    const val PREVIEW = "home-add-preview"
    fun size(size: WidgetSize) = "home-size-${size.key}"
    fun addable(kind: WidgetKind) = "home-addable-${kind.key}"
}

/**
 * A sheet: a bottom sheet on a phone and a centred dialog from [RailBreakpoint] wide, as Add books does. [content] gets a
 * function that hides the sheet, then calls the action and closes it, so a bottom sheet slides away before it is dropped
 * and the caller's state is reset for the next time.
 *
 * @param surface The colour of the sheet, which differs between the size sheet and Add a Widget.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeSheet(
    onClose: () -> Unit,
    tag: String,
    surface: Color,
    content: @Composable (hideThen: (() -> Unit) -> Unit) -> Unit,
) {
    val palette = OmnibusTheme.palette
    if (LocalWindowInfo.current.containerDpSize.width >= RailBreakpoint) {
        Dialog(onDismissRequest = onClose) {
            Column(
                Modifier.width(DIALOG_WIDTH).background(surface, RoundedCornerShape(Radius.xl)).testTag(tag),
            ) {
                content { action ->
                    action()
                    onClose()
                }
            }
        }
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hideThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) {
                action()
                onClose()
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        modifier = Modifier.testTag(tag),
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl),
        containerColor = surface,
        contentColor = palette.ink0,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 36.dp, height = 5.dp, color = palette.line2) },
    ) { content(hideThen) }
}

private val DIALOG_WIDTH = 480.dp

/**
 * The size sheet for [item]: its icon, name and what it shows, one tile for each size its kind allows with what that size
 * adds, and an Options row for a widget with a setting. It offers no way to remove the widget, which the − badge does.
 *
 * @param onResize Called with the size picked, after the sheet has hidden.
 * @param onOption Called with the option's key and the value picked, after the menu closes.
 */
@Composable
internal fun HomeSizeSheet(
    item: HomeItem,
    onResize: (WidgetSize) -> Unit,
    onOption: (key: String, value: String) -> Unit,
    onClose: () -> Unit,
) {
    HomeSheet(onClose, HomeSheetTags.SIZE_SHEET, OmnibusTheme.palette.bg2) { hideThen ->
        HomeSizeSheetContent(item, onResize = { size -> hideThen { onResize(size) } }, onOption = onOption)
    }
}

/** The size sheet's content, without the sheet around it, so screenshots can draw it. */
@Composable
internal fun HomeSizeSheetContent(
    item: HomeItem,
    onResize: (WidgetSize) -> Unit,
    onOption: (key: String, value: String) -> Unit,
) {
    val palette = OmnibusTheme.palette
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.sm, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(item.kind.icon()), contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Column {
                Text(stringResource(item.kind.title()), style = displayTextStyle(24, palette.ink0, FontWeight.SemiBold), modifier = Modifier.semantics { heading() })
                Text(stringResource(item.kind.description()), style = uiTextStyle(12, FontWeight.Normal, palette.ink2))
            }
        }
        SizeChoices(item.kind, selected = item.size, onPick = onResize, style = SizeTileStyle.Sheet)
        item.kind.option?.let { OptionsRow(item, onOption) }
    }
}

/** How a row of size tiles looks: the size sheet's, or the one on Add a Widget's size page. */
private enum class SizeTileStyle(val height: Dp, val radius: Dp) {
    Sheet(112.dp, 16.dp),
    AddPage(100.dp, 12.dp),
}

/** One tile for each size [kind] allows, with its glyph, label and caption. [selected] is marked, and is read as selected by screen readers. */
@Composable
private fun SizeChoices(kind: WidgetKind, selected: WidgetSize?, onPick: (WidgetSize) -> Unit, style: SizeTileStyle) {
    val captions = stringArrayResource(kind.captions())
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        kind.sizes.forEachIndexed { index, size ->
            SizeChoice(size, captions.getOrElse(index) { "" }, isSelected = size == selected, style, onPick = { onPick(size) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SizeChoice(size: WidgetSize, caption: String, isSelected: Boolean, style: SizeTileStyle, onPick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val shape = RoundedCornerShape(style.radius)
    val label = stringResource(R.string.home_edit_size_label, size.columns, size.rows)
    val spoken = stringResource(R.string.home_edit_size_description, size.columns, size.rows)
    val ink = if (isSelected) palette.accent else palette.ink2
    val fill = if (isSelected) palette.accentSoft else if (style == SizeTileStyle.Sheet) palette.bg3 else palette.bg2
    val stroke = if (isSelected) BorderStroke(1.5.dp, palette.accent) else if (style == SizeTileStyle.AddPage) BorderStroke(1.dp, palette.line) else null
    Column(
        modifier
            .height(style.height)
            .clip(shape)
            .background(fill)
            .then(if (stroke != null) Modifier.border(stroke, shape) else Modifier)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onPick)
            .semantics { contentDescription = spoken }
            .padding(horizontal = Spacing.xs, vertical = Spacing.md)
            .testTag(HomeSheetTags.size(size)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // A grid of 8dp squares, as many as the size has cells.
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(size.rows) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(size.columns) { Box(Modifier.size(8.dp).background(ink, RoundedCornerShape(1.5.dp))) }
                    }
                }
            }
        }
        Text(label, style = monoTextStyle(11.sp, ink), maxLines = 1)
        Text(
            text = caption,
            style = uiTextStyle(10.sp, FontWeight.Normal, if (isSelected && style == SizeTileStyle.AddPage) palette.ink1 else palette.ink2),
            textAlign = TextAlign.Center,
            maxLines = 2,
            minLines = 2,
        )
    }
}

/** The Options row: "Sort" on the left and the current value, in the accent, on the right, opening a menu of the setting's values. */
@Composable
private fun OptionsRow(item: HomeItem, onOption: (key: String, value: String) -> Unit) {
    val palette = OmnibusTheme.palette
    val option = item.kind.option ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val current = item.optionValue().orEmpty()
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .height(42.dp)
                .clip(shape)
                .background(if (open) palette.accentSoft else Color.Transparent)
                .clickable(role = Role.Button) { open = true }
                .padding(horizontal = Spacing.md)
                .testTag(HomeSheetTags.OPTIONS_ROW),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(optionTitle(item.kind), style = uiTextStyle(13, FontWeight.Normal, palette.ink1), modifier = Modifier.weight(1f))
            Text(optionLabel(item.kind, current), style = uiTextStyle(13, FontWeight.SemiBold, palette.accentText), maxLines = 1)
            Icon(painterResource(R.drawable.ic_reader_chevron_right), contentDescription = null, tint = palette.accent, modifier = Modifier.size(12.dp))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = palette.bg3,
            tonalElevation = 0.dp,
        ) {
            Text(
                text = stringResource(R.string.home_option_eyebrow, stringResource(item.kind.title()), optionTitle(item.kind)).uppercase(),
                style = monoLabelStyle(9.5.sp, palette.ink2),
                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            )
            option.values.forEach { value ->
                val selected = value == current
                DropdownMenuItem(
                    text = {
                        Text(optionLabel(item.kind, value), style = uiTextStyle(14, if (selected) FontWeight.SemiBold else FontWeight.Normal, if (selected) palette.accentText else palette.ink0))
                    },
                    trailingIcon = if (selected) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                    } else {
                        null
                    },
                    modifier = Modifier.background(if (selected) palette.accentSoft else Color.Transparent),
                    onClick = {
                        open = false
                        onOption(option.key, value)
                    },
                )
            }
        }
    }
}

@Composable
private fun optionTitle(kind: WidgetKind): String = stringResource(if (kind == WidgetKind.Library) R.string.home_option_sort else R.string.home_option_shows)

/** The words for one value of [kind]'s setting. */
@Composable
internal fun optionLabel(kind: WidgetKind, value: String): String = stringResource(
    when (kind) {
        WidgetKind.Requests ->
            if (RequestScope.fromWire(value) == RequestScope.Everyone) R.string.home_requests_scope_everyone else R.string.home_requests_scope_mine
        WidgetKind.Library -> (LibrarySort.fromApiName(value) ?: LibrarySort.NewestAdded).labelRes()
        else -> when (StatsFigure.fromKey(value)) {
            StatsFigure.Streak -> R.string.home_stats_figure_streak
            StatsFigure.BooksThisYear -> R.string.home_stats_figure_books_this_year
            StatsFigure.MinutesToday -> R.string.home_stats_figure_minutes_today
            StatsFigure.HoursThisMonth -> R.string.home_stats_figure_hours_this_month
            StatsFigure.SessionsThisWeek -> R.string.home_stats_figure_sessions_this_week
        }
    },
)

/**
 * Add a Widget: one sheet with two pages. The first lists [addable]; picking one opens the size page, which starts on its
 * start size and has "‹ Widgets" back and "Add to Home". It is never a sheet on a sheet.
 *
 * The size page draws the picked widget from [states]. It asks [onPreview] for that widget's data at each size it shows,
 * and calls [onEndPreview] when the page goes, whether by back, by closing the sheet or by ending edit mode.
 */
@Composable
internal fun HomeAddSheet(
    addable: List<AddableWidget>,
    states: Map<WidgetKind, WidgetState<WidgetData>>,
    viewer: RequestViewer,
    onPreview: (WidgetKind, WidgetSize) -> Unit,
    onEndPreview: (WidgetKind) -> Unit,
    onAdd: (WidgetKind, WidgetSize) -> Unit,
    onClose: () -> Unit,
) {
    var picked by rememberSaveable { mutableStateOf<WidgetKind?>(null) }
    var size by rememberSaveable { mutableStateOf<WidgetSize?>(null) }
    picked?.let { kind ->
        DisposableEffect(kind) { onDispose { onEndPreview(kind) } }
        size?.let { chosen -> LaunchedEffect(kind, chosen) { onPreview(kind, chosen) } }
    }
    HomeSheet(onClose, HomeSheetTags.ADD_SHEET, OmnibusTheme.palette.bg1) { hideThen ->
        // Back from the size page returns to the list, instead of discarding the whole sheet.
        BackHandler(enabled = picked != null) { picked = null }
        HomeAddSheetContent(
            addable = addable,
            picked = picked,
            size = size,
            preview = picked?.let { states[it] } ?: WidgetState.Loading,
            viewer = viewer,
            onPick = { widget ->
                picked = widget.kind
                size = widget.startSize
            },
            onSize = { size = it },
            onBack = { picked = null },
            onAdd = { kind, chosen -> hideThen { onAdd(kind, chosen) } },
        )
    }
}

/**
 * The Add a Widget sheet's two pages, without the sheet around them: the list of [addable] while nothing is [picked], and
 * the size page for [picked] once something is, which draws it at [size] from [preview].
 */
@Composable
internal fun HomeAddSheetContent(
    addable: List<AddableWidget>,
    picked: WidgetKind?,
    size: WidgetSize?,
    preview: WidgetState<WidgetData>,
    viewer: RequestViewer,
    onPick: (AddableWidget) -> Unit,
    onSize: (WidgetSize) -> Unit,
    onBack: () -> Unit,
    onAdd: (WidgetKind, WidgetSize) -> Unit,
) {
    val palette = OmnibusTheme.palette
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.sm, bottom = Spacing.xl).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (picked == null) {
            Text(stringResource(R.string.home_edit_add_title), style = displayTextStyle(26, palette.ink0, FontWeight.SemiBold), modifier = Modifier.semantics { heading() })
            addable.forEachIndexed { index, widget ->
                if (index > 0) Box(Modifier.padding(start = DIVIDER_INSET).fillMaxWidth().height(1.dp).background(palette.ink0.copy(alpha = 0.07f)))
                AddRow(widget, onPick)
            }
        } else {
            SizePage(picked, size, preview, viewer, onSize, onBack, onAdd)
        }
    }
}

/** The inset of a divider on Add a Widget's list: past the preview tile and its gap. */
private val DIVIDER_INSET = 88.dp

@Composable
private fun AddRow(widget: AddableWidget, onPick: (AddableWidget) -> Unit) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { onPick(widget) }
            .padding(vertical = Spacing.sm)
            .testTag(HomeSheetTags.addable(widget.kind)),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniPreview(widget.kind)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(widget.kind.title()), style = uiTextStyle(15, FontWeight.SemiBold, palette.ink0), maxLines = 1)
            Text(stringResource(widget.kind.description()), style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 2)
        }
        Box(Modifier.size(34.dp).background(palette.accent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_reader_plus), contentDescription = null, tint = palette.accentInk, modifier = Modifier.size(16.dp))
        }
    }
}

/** A 64dp tile standing for a widget: its icon, and the lines its card would hold. */
@Composable
private fun MiniPreview(kind: WidgetKind) {
    val palette = OmnibusTheme.palette
    Column(
        Modifier.size(64.dp).background(palette.bg2, RoundedCornerShape(12.6.dp)).padding(10.dp).clearAndSetSemantics {},
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(painterResource(kind.icon()), contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth(0.8f).height(4.dp).background(palette.bg3, CircleShape))
        Box(Modifier.fillMaxWidth(0.5f).height(4.dp).background(palette.bg3, CircleShape))
    }
}

/** Add a Widget's second page: the widget at the size picked, the size tiles on a plate, and Add to Home. */
@Composable
private fun SizePage(
    kind: WidgetKind,
    size: WidgetSize?,
    preview: WidgetState<WidgetData>,
    viewer: RequestViewer,
    onSize: (WidgetSize) -> Unit,
    onBack: () -> Unit,
    onAdd: (WidgetKind, WidgetSize) -> Unit,
) {
    val palette = OmnibusTheme.palette
    // The chevron and the label are one button.
    Row(
        Modifier.minimumInteractiveComponentSize().clickable(role = Role.Button, onClick = onBack),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_reader_chevron_left), contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.home_edit_add_back), style = uiTextStyle(15, FontWeight.SemiBold, palette.accent))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(kind.title()), style = displayTextStyle(26, palette.ink0, FontWeight.SemiBold), modifier = Modifier.semantics { heading() })
        Text(stringResource(kind.description()), style = uiTextStyle(12, FontWeight.Normal, palette.ink2))
    }
    size?.let { LivePreview(kind, it, preview, viewer) }
    Column(
        Modifier.fillMaxWidth().background(palette.ink0.copy(alpha = 0.04f), RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = stringResource(R.string.home_edit_size_eyebrow, stringResource(kind.title())).uppercase(),
            style = monoLabelStyle(9.5.sp, palette.ink2),
        )
        SizeChoices(kind, selected = size, onPick = onSize, style = SizeTileStyle.AddPage)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .background(palette.accent, CircleShape)
            .clickable(role = Role.Button) { size?.let { chosen -> onAdd(kind, chosen) } }
            .testTag(HomeSheetTags.ADD_TO_HOME),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.home_edit_add_to_home), style = uiTextStyle(15, FontWeight.SemiBold, palette.accentInk))
    }
}

/** The widget as it will sit on Home at [size], drawn from [state], in an area up to 360 wide and 236 tall, shrunk only as far as it takes to fit. It takes no touch or focus. */
@Composable
private fun LivePreview(kind: WidgetKind, size: WidgetSize, state: WidgetState<WidgetData>, viewer: RequestViewer) {
    val item = HomeItem(kind, size)
    val cell = PreviewCell
    val width = cell * size.columns + HomeGutter * (size.columns - 1)
    val rowsHeight = cell * size.rows + HomeGutter * (size.rows - 1)
    val height = if (item.isHero()) minOf(HeroSlotHeight, rowsHeight) else rowsHeight
    BoxWithConstraints(Modifier.fillMaxWidth().height(PreviewArea.height).testTag(HomeSheetTags.PREVIEW), contentAlignment = Alignment.Center) {
        val scale = minOf(1f, minOf(maxWidth, PreviewArea.width) / width, PreviewArea.height / height)
        Box(Modifier.requiredSize(width, height).scale(scale).focusProperties { canFocus = false }.clearAndSetSemantics {}) {
            HomeWidget(item, state, viewer, HomeIntents())
        }
        // On top, so no touch reaches the widget; it consumes nothing, so a drag from here still scrolls the sheet.
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

/** The cell a preview is drawn on, which is what a phone gives. */
private val PreviewCell = 116.dp
private val PreviewArea = DpSize(360.dp, 236.dp)
