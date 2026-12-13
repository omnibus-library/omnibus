package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.labelRes
import com.omnibus.omnibus.ui.theme.tint
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The words on the control for [this] sort. */
internal val HighlightSort.labelRes: Int
    get() = when (this) {
        HighlightSort.Book -> R.string.book_detail_highlights_sort_book
        HighlightSort.Newest -> R.string.book_detail_highlights_sort_newest
        HighlightSort.Oldest -> R.string.book_detail_highlights_sort_oldest
        HighlightSort.Color -> R.string.book_detail_highlights_sort_color
        HighlightSort.Notes -> R.string.book_detail_highlights_sort_notes
    }

/**
 * One-tap colour filters: All, then the five colours, one chosen at a time. The only place colours are named, so each
 * chip is named for its colour to assistive technology.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorFilters(selected: HighlightColor?, onSelect: (HighlightColor?) -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.book_detail_highlights_filter_all), style = uiTextStyle(14, FontWeight.Medium, palette.ink0)) },
            leadingIcon = if (selected == null) ({ CheckIcon() }) else null,
            colors = chipColors(),
            border = chipBorder(selected == null),
            modifier = Modifier.testTag(HighlightsTestTags.COLOR_ALL),
        )
        HighlightColor.entries.forEach { color ->
            val name = stringResource(color.labelRes)
            FilterChip(
                selected = selected == color,
                onClick = { onSelect(color) },
                label = { Box(Modifier.size(14.dp).background(color.tint(), CircleShape)) },
                leadingIcon = if (selected == color) ({ CheckIcon() }) else null,
                colors = chipColors(),
                border = chipBorder(selected == color),
                modifier = Modifier.semantics { contentDescription = name }.testTag(HighlightsTestTags.colorChip(color)),
            )
        }
    }
}

@Composable
private fun CheckIcon() {
    Icon(
        painter = painterResource(R.drawable.ic_check),
        contentDescription = null,
        tint = OmnibusTheme.palette.ink0,
        modifier = Modifier.size(16.dp),
    )
}

@Composable
private fun chipColors() = OmnibusTheme.palette.let { palette ->
    FilterChipDefaults.filterChipColors(
        containerColor = palette.bg0,
        selectedContainerColor = palette.bg2,
        labelColor = palette.ink0,
        selectedLabelColor = palette.ink0,
    )
}

@Composable
private fun chipBorder(selected: Boolean) = FilterChipDefaults.filterChipBorder(
    enabled = true,
    selected = selected,
    borderColor = OmnibusTheme.palette.ink3,
    selectedBorderColor = OmnibusTheme.palette.ink3,
)

/** The By chapter / All switch, and beside the All list the sort menu, which wraps under the switch when it can't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ViewControls(
    view: HighlightsView,
    sort: HighlightSort,
    onView: (HighlightsView) -> Unit,
    onSort: (HighlightSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ViewSwitch(view, onView)
        if (view == HighlightsView.All) SortMenu(sort, onSort)
    }
}

@Composable
private fun ViewSwitch(view: HighlightsView, onView: (HighlightsView) -> Unit) {
    val palette = OmnibusTheme.palette
    SingleChoiceSegmentedButtonRow(Modifier.testTag(HighlightsTestTags.VIEW_SWITCH)) {
        listOf(
            Triple(HighlightsView.Chapters, R.string.book_detail_highlights_view_chapters, HighlightsTestTags.VIEW_CHAPTERS),
            Triple(HighlightsView.All, R.string.book_detail_highlights_view_all, HighlightsTestTags.VIEW_ALL),
        ).forEachIndexed { index, (segment, label, tag) ->
            SegmentedButton(
                selected = view == segment,
                onClick = { onView(segment) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = palette.bg2,
                    activeContentColor = palette.ink0,
                    activeBorderColor = palette.ink3,
                    inactiveContainerColor = palette.bg0,
                    inactiveContentColor = palette.ink2,
                    inactiveBorderColor = palette.ink3,
                ),
                modifier = Modifier.testTag(tag),
            ) {
                // The row sizes both segments by their min intrinsic width, a text's of which is its longest word.
                Text(
                    stringResource(label),
                    style = uiTextStyle(14, FontWeight.Medium, palette.ink0),
                    modifier = Modifier.width(IntrinsicSize.Max),
                )
            }
        }
    }
}

/** The sort control, labelled with the current sort, and the menu of the five orders with a check on the current one. */
@Composable
private fun SortMenu(sort: HighlightSort, onSort: (HighlightSort) -> Unit) {
    val palette = OmnibusTheme.palette
    val current = stringResource(sort.labelRes)
    MenuTrigger(
        label = current,
        color = palette.ink0,
        tag = HighlightsTestTags.SORT,
        description = stringResource(R.string.book_detail_highlights_sort_description, current),
        filled = true,
    ) { close ->
        HighlightSort.entries.forEach { option ->
            DropdownMenuItem(
                text = { Text(stringResource(option.labelRes), style = uiTextStyle(15, FontWeight.Normal, palette.ink0)) },
                leadingIcon = {
                    if (option == sort) CheckIcon() else Spacer(Modifier.size(16.dp))
                },
                onClick = {
                    close()
                    onSort(option)
                },
                modifier = Modifier.testTag(HighlightsTestTags.sortItem(option)).semantics { selected = option == sort },
            )
        }
    }
}

/**
 * A control that opens a menu: [label] and a chevron in [color], at least 48 dp tall, named [description] to assistive
 * technology as one button. [menu] fills the menu and gets a function that closes it. [filled] draws a pill behind it.
 */
@Composable
internal fun MenuTrigger(
    label: String,
    color: Color,
    tag: String,
    modifier: Modifier = Modifier,
    description: String = label,
    filled: Boolean = false,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val palette = OmnibusTheme.palette
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .then(if (filled) Modifier.background(palette.bg0, RoundedCornerShape(50)) else Modifier)
                .clickable(role = Role.Button) { expanded = true }
                .padding(horizontal = Spacing.md)
                .semantics(mergeDescendants = true) { contentDescription = description }
                .testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = uiTextStyle(14, FontWeight.Medium, color))
            Spacer(Modifier.width(Spacing.xs))
            Icon(
                painter = painterResource(R.drawable.ic_audiobook_player_chevron_down),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = palette.bg2,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
        ) {
            menu { expanded = false }
        }
    }
}

/** The search field that takes the heading's place: a back button, the query, and a clear button once there is one. */
@Composable
internal fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(palette.bg1, RoundedCornerShape(50))
            .padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag(HighlightsTestTags.SEARCH_BACK)) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.book_detail_highlights_search_back),
                tint = palette.ink0,
            )
        }
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = uiTextStyle(17, FontWeight.Normal, palette.ink0),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.weight(1f).focusRequester(focus).testTag(HighlightsTestTags.SEARCH_FIELD),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            stringResource(R.string.book_detail_highlights_search_hint),
                            style = uiTextStyle(17, FontWeight.Normal, palette.ink3),
                        )
                    }
                    field()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = onClear, modifier = Modifier.testTag(HighlightsTestTags.SEARCH_CLEAR)) {
                Icon(
                    painter = painterResource(R.drawable.ic_reader_close),
                    contentDescription = stringResource(R.string.book_detail_highlights_search_clear),
                    tint = palette.ink1,
                )
            }
        }
    }
}

/** What a search looks in: passages and notes, passages, or notes. One is chosen at a time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScopeChips(scope: SearchScope, onScope: (SearchScope) -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        listOf(
            Triple(SearchScope.Both, R.string.book_detail_highlights_scope_both, HighlightsTestTags.SCOPE_BOTH),
            Triple(SearchScope.Passages, R.string.book_detail_highlights_scope_passages, HighlightsTestTags.SCOPE_PASSAGES),
            Triple(SearchScope.Notes, R.string.book_detail_highlights_scope_notes, HighlightsTestTags.SCOPE_NOTES),
        ).forEach { (option, label, tag) ->
            FilterChip(
                selected = scope == option,
                onClick = { onScope(option) },
                label = { Text(stringResource(label), style = uiTextStyle(14, FontWeight.Medium, palette.ink0)) },
                leadingIcon = if (scope == option) ({ CheckIcon() }) else null,
                colors = chipColors(),
                border = chipBorder(scope == option),
                modifier = Modifier.testTag(tag),
            )
        }
    }
}
