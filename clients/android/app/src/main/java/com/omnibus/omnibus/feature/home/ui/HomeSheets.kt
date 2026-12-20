package com.omnibus.omnibus.feature.home.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.StatsFigure
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.option
import com.omnibus.omnibus.data.home.optionValue
import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.feature.home.AddableWidget
import com.omnibus.omnibus.feature.home.widgets.title
import com.omnibus.omnibus.feature.library.ui.labelRes
import com.omnibus.omnibus.feature.shell.RailBreakpoint
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlinx.coroutines.launch

/** Test tags for Home's sheets. */
internal object HomeSheetTags {
    const val SIZE_SHEET = "home-size-sheet"
    const val ADD_SHEET = "home-add-sheet"
    const val OPTIONS_ROW = "home-options-row"
    const val ADD_TO_HOME = "home-add-to-home"
    fun size(size: WidgetSize) = "home-size-${size.key}"
    fun addable(kind: WidgetKind) = "home-addable-${kind.key}"
}

/**
 * A sheet: a bottom sheet on a phone and a centred dialog from [RailBreakpoint] wide, as Add books does. [content] gets a
 * function that hides the sheet, then calls the action and closes it, so a bottom sheet slides away before it is dropped
 * and the caller's state is reset for the next time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeSheet(onClose: () -> Unit, tag: String, content: @Composable (hideThen: (() -> Unit) -> Unit) -> Unit) {
    val palette = OmnibusTheme.palette
    if (LocalWindowInfo.current.containerDpSize.width >= RailBreakpoint) {
        Dialog(onDismissRequest = onClose) {
            Column(
                Modifier.width(DIALOG_WIDTH).background(palette.bg0, RoundedCornerShape(Radius.xl)).testTag(tag),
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
        containerColor = palette.bg0,
        contentColor = palette.ink0,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 36.dp, height = 5.dp, color = palette.line2) },
    ) { content(hideThen) }
}

private val DIALOG_WIDTH = 480.dp

/**
 * The size sheet for [item]: one choice per size its kind allows, each previewed, the current one marked, and an Options
 * row for a widget with a setting. It offers no way to remove the widget, which the − badge does.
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
    HomeSheet(onClose, HomeSheetTags.SIZE_SHEET) { hideThen ->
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
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            text = stringResource(R.string.home_edit_size_title, stringResource(item.kind.title())),
            style = displayTextStyle(24, palette.ink0),
            modifier = Modifier.semantics { heading() },
        )
        SizeChoices(item.kind, selected = item.size, onPick = onResize)
        item.kind.option?.let { OptionsRow(item, onOption) }
    }
}

/** One preview and label for each size [kind] allows. [selected] is marked, and is read as selected by screen readers. */
@Composable
private fun SizeChoices(kind: WidgetKind, selected: WidgetSize?, onPick: (WidgetSize) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        kind.sizes.forEach { size -> SizeChoice(size, isSelected = size == selected, onPick = { onPick(size) }, Modifier.weight(1f)) }
    }
}

@Composable
private fun SizeChoice(size: WidgetSize, isSelected: Boolean, onPick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val shape = RoundedCornerShape(Radius.md)
    val label = stringResource(R.string.home_edit_size_label, size.columns, size.rows)
    val spoken = stringResource(R.string.home_edit_size_description, size.columns, size.rows)
    Column(
        modifier
            .clip(shape)
            .border(if (isSelected) 2.dp else 0.5.dp, if (isSelected) palette.accent else palette.line2, shape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onPick)
            .semantics { contentDescription = spoken }
            .padding(vertical = Spacing.sm)
            .testTag(HomeSheetTags.size(size)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.heightIn(min = 38.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(width = (size.columns * 12 + (size.columns - 1) * 3).dp, height = (size.rows * 12 + (size.rows - 1) * 3).dp)
                    .background(if (isSelected) palette.accent else palette.ink3, RoundedCornerShape(3.dp)),
            )
        }
        Text(label, style = uiTextStyle(12, if (isSelected) FontWeight.SemiBold else FontWeight.Normal, palette.ink0))
    }
}

/** The Options row: "Sort · Newest added ›", opening a menu of the setting's values. */
@Composable
private fun OptionsRow(item: HomeItem, onOption: (key: String, value: String) -> Unit) {
    val palette = OmnibusTheme.palette
    val option = item.kind.option ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable(role = Role.Button) { open = true }
                .padding(vertical = Spacing.md)
                .testTag(HomeSheetTags.OPTIONS_ROW),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_edit_option_row, optionTitle(item.kind), optionLabel(item.kind, item.optionValue().orEmpty())),
                style = uiTextStyle(15, FontWeight.Medium, palette.ink0),
                modifier = Modifier.weight(1f),
            )
            Icon(painterResource(R.drawable.ic_reader_chevron_right), contentDescription = null, tint = palette.ink3, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            option.values.forEach { value ->
                DropdownMenuItem(
                    text = { Text(optionLabel(item.kind, value)) },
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
private fun optionTitle(kind: WidgetKind): String = stringResource(
    when (kind) {
        WidgetKind.Requests -> R.string.home_option_scope
        WidgetKind.Library -> R.string.home_option_sort
        else -> R.string.home_option_figure
    },
)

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
 */
@Composable
internal fun HomeAddSheet(
    addable: List<AddableWidget>,
    onAdd: (WidgetKind, WidgetSize) -> Unit,
    onClose: () -> Unit,
) {
    var picked by rememberSaveable { mutableStateOf<WidgetKind?>(null) }
    var size by rememberSaveable { mutableStateOf<WidgetSize?>(null) }
    HomeSheet(onClose, HomeSheetTags.ADD_SHEET) { hideThen ->
        // Back from the size page returns to the list, instead of discarding the whole sheet.
        BackHandler(enabled = picked != null) { picked = null }
        HomeAddSheetContent(
            addable = addable,
            picked = picked,
            size = size,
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
 * the size page for [picked] once something is.
 */
@Composable
internal fun HomeAddSheetContent(
    addable: List<AddableWidget>,
    picked: WidgetKind?,
    size: WidgetSize?,
    onPick: (AddableWidget) -> Unit,
    onSize: (WidgetSize) -> Unit,
    onBack: () -> Unit,
    onAdd: (WidgetKind, WidgetSize) -> Unit,
) {
    val palette = OmnibusTheme.palette
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = Spacing.xl).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (picked == null) {
            Text(stringResource(R.string.home_edit_add_title), style = displayTextStyle(26, palette.ink0), modifier = Modifier.semantics { heading() })
            addable.forEach { widget ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button) { onPick(widget) }
                        .padding(vertical = Spacing.md)
                        .testTag(HomeSheetTags.addable(widget.kind)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(widget.kind.title()), style = uiTextStyle(16, FontWeight.Medium, palette.ink0), modifier = Modifier.weight(1f))
                    Icon(painterResource(R.drawable.ic_reader_chevron_right), contentDescription = null, tint = palette.ink3, modifier = Modifier.size(18.dp))
                }
            }
        } else {
            // The chevron and the label are one button.
            Row(
                Modifier.minimumInteractiveComponentSize().clickable(role = Role.Button, onClick = onBack),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_reader_chevron_left), contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.home_edit_add_back), style = uiTextStyle(15, FontWeight.Normal, palette.accent))
            }
            Text(stringResource(picked.title()), style = displayTextStyle(26, palette.ink0), modifier = Modifier.semantics { heading() })
            SizeChoices(picked, selected = size, onPick = onSize)
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(palette.accent, CircleShape)
                    .clickable(role = Role.Button) { size?.let { chosen -> onAdd(picked, chosen) } }
                    .padding(vertical = 14.dp)
                    .testTag(HomeSheetTags.ADD_TO_HOME),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.home_edit_add_to_home), style = uiTextStyle(15, FontWeight.SemiBold, palette.accentInk))
            }
        }
    }
}
