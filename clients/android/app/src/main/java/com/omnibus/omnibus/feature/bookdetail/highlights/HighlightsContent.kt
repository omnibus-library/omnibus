package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.ui.components.StateActionButton
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** What the reader asks of the Highlights tab. */
@Immutable
internal class HighlightsHandlers(
    val onRetry: () -> Unit = {},
    val onToggleChapter: (RowKey) -> Unit = {},
    val onToggleFold: () -> Unit = {},
    val onJump: (Int) -> Unit = {},
    val onJumpHandled: () -> Unit = {},
    val onView: (HighlightsView) -> Unit = {},
    val onSort: (HighlightSort) -> Unit = {},
    val onColor: (HighlightColor?) -> Unit = {},
    val onOpenSearch: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onScope: (SearchScope) -> Unit = {},
    val onCloseSearch: () -> Unit = {},
    val onClearQuery: () -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onCancelDelete: () -> Unit = {},
    val scrollTo: ((LayoutCoordinates) -> Unit)? = null,
)

/**
 * The Highlights tab: the heading with its count, then the content for the state: the map and the By chapter list, or one
 * plain list. Rows compose a page at a time as the reader scrolls, because the host is a plain scrolling column.
 * [rowActions] fills each row's footer; the default draws nothing.
 */
@Composable
internal fun HighlightsContent(
    state: HighlightsUIState,
    handlers: HighlightsHandlers,
    modifier: Modifier = Modifier,
    rowActions: @Composable RowScope.(HighlightRowModel) -> Unit = {},
) {
    val palette = OmnibusTheme.palette
    val content = state.content
    val rows = (content as? HighlightsUIContent.Loaded)?.rows.orEmpty()

    Column(modifier.fillMaxWidth().testTag(HighlightsTestTags.SECTION)) {
        val search = (content as? HighlightsUIContent.Loaded)?.search
        if (search != null) {
            SearchField(search.query, handlers.onQuery, handlers.onCloseSearch, handlers.onClearQuery)
            ScopeChips(search.scope, handlers.onScope, Modifier.padding(top = 12.dp))
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    stringResource(R.string.book_detail_highlights_heading),
                    style = displayTextStyle(size = 30, color = palette.ink0, weight = FontWeight.SemiBold),
                    modifier = Modifier
                        .alignByBaseline()
                        .semantics { heading() }
                        .testTag(HighlightsTestTags.HEADING),
                )
                if (content is HighlightsUIContent.Loaded && content.total > 0) {
                    Text(
                        content.total.toString(),
                        style = uiTextStyle(size = 17, weight = FontWeight.Medium, color = palette.ink2),
                        modifier = Modifier
                            .alignByBaseline()
                            .padding(start = 4.dp)
                            .testTag(HighlightsTestTags.COUNT),
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = handlers.onOpenSearch, modifier = Modifier.testTag(HighlightsTestTags.SEARCH_OPEN)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tab_search),
                            contentDescription = stringResource(R.string.book_detail_highlights_search_open),
                            tint = palette.ink1,
                        )
                    }
                }
            }
        }

        when (content) {
            HighlightsUIContent.Loading -> Unit
            HighlightsUIContent.Failed -> {
                Text(
                    stringResource(R.string.book_detail_highlights_failed),
                    style = uiTextStyle(size = 16, weight = FontWeight.Normal, color = palette.ink1),
                    modifier = Modifier.padding(top = 8.dp).testTag(HighlightsTestTags.FAILED),
                )
                StateActionButton(
                    label = stringResource(R.string.book_detail_highlights_retry),
                    onClick = handlers.onRetry,
                    modifier = Modifier.padding(top = 12.dp).testTag(HighlightsTestTags.RETRY),
                )
            }
            is HighlightsUIContent.Loaded -> {
                content.deleting?.let { DeleteHighlightDialog(it.inFlight, handlers.onConfirmDelete, handlers.onCancelDelete) }
                if (content.total == 0) {
                    Text(
                        stringResource(R.string.book_detail_highlights_empty),
                        style = uiTextStyle(size = 16, weight = FontWeight.Normal, color = palette.ink1)
                            .copy(lineHeight = 1.45.em),
                        modifier = Modifier.padding(top = 8.dp).testTag(HighlightsTestTags.EMPTY),
                    )
                } else {
                    if (content.structureFailed) {
                        Text(
                            stringResource(R.string.book_detail_highlights_structure_failed),
                            style = uiTextStyle(size = 14, weight = FontWeight.Normal, color = palette.ink2),
                            modifier = Modifier.padding(top = 8.dp).testTag(HighlightsTestTags.STRUCTURE_FAILED),
                        )
                    }
                    val map = content.map
                    val searching = content.search?.query?.isNotBlank() == true
                    if (map != null) BookMapCard(map, handlers.onJump, Modifier.padding(top = 12.dp, bottom = 12.dp))
                    ColorFilters(content.color, handlers.onColor, Modifier.padding(top = if (map == null) 12.dp else 0.dp))
                    if (map != null && !searching) {
                        ViewControls(content.view, content.sort, handlers.onView, handlers.onSort, Modifier.padding(vertical = 12.dp))
                    }
                    when {
                        searching && rows.isEmpty() -> NoMatches(content.search?.query.orEmpty(), handlers.onClearQuery)
                        map == null -> HighlightsList(rows, state.nowMillis, rowActions)
                        content.view == HighlightsView.Chapters || searching ->
                            ChapterRows(map, state.nowMillis, content.jump, handlers, rowActions)
                        else -> HighlightsList(
                            rows,
                            state.nowMillis,
                            rowActions,
                            jump = content.jump as? JumpTarget.Card,
                            onJumpHandled = handlers.onJumpHandled,
                            scrollTo = handlers.scrollTo,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Brings [target] into view. With [scrollTo], the page scrolls it to just under its pinned strip, clear of the action
 * bar and the bottom bars; without it, or before [target] is placed, the nearest scroll area brings it into view.
 */
internal suspend fun bringIntoView(
    target: LayoutCoordinates?,
    scrollTo: ((LayoutCoordinates) -> Unit)?,
    fallback: BringIntoViewRequester,
) {
    if (scrollTo != null && target != null && target.isAttached) scrollTo(target) else fallback.bringIntoView()
}

/** What a search that matched nothing says, and the way to clear it. */
@Composable
private fun NoMatches(query: String, onClear: () -> Unit) {
    val palette = OmnibusTheme.palette
    Text(
        stringResource(R.string.book_detail_highlights_no_matches, query),
        style = uiTextStyle(size = 16, weight = FontWeight.Normal, color = palette.ink1),
        modifier = Modifier.padding(top = 16.dp).testTag(HighlightsTestTags.NO_MATCHES),
    )
    StateActionButton(
        label = stringResource(R.string.book_detail_highlights_search_clear),
        onClick = onClear,
        modifier = Modifier.padding(top = 12.dp).testTag(HighlightsTestTags.CLEAR_SEARCH),
    )
}

/**
 * The rows, composed a page at a time. When the end of the composed rows comes within one window height of the bottom
 * of the window, the next page is composed. Scrolling the page moves the sentinel, so composition follows the reader.
 * A [jump] composes up to its card, then scrolls it into view.
 */
@Composable
internal fun HighlightsList(
    rows: List<HighlightRowModel>,
    nowMillis: Long,
    rowActions: @Composable RowScope.(HighlightRowModel) -> Unit,
    jump: JumpTarget.Card? = null,
    onJumpHandled: () -> Unit = {},
    scrollTo: ((LayoutCoordinates) -> Unit)? = null,
) {
    var shown by rememberSaveable { mutableIntStateOf(HIGHLIGHTS_PAGE) }
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height.takeIf { it > 0 }
        ?: with(density) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
    val requester = remember { BringIntoViewRequester() }
    val target = remember { mutableStateOf<LayoutCoordinates?>(null) }

    LaunchedEffect(jump) {
        if (jump == null) return@LaunchedEffect
        val index = rows.indexOfFirst { it.id == jump.id }
        if (index >= 0) {
            shown = maxOf(shown, index + 1)
            // The card is composed by the next frame and laid out by the one after.
            withFrameNanos {}
            withFrameNanos {}
            bringIntoView(target.value, scrollTo, requester)
        }
        // A jump to a card that isn't listed is answered too, so the same jump can be asked for again.
        onJumpHandled()
    }
    rows.take(shown).forEach { row ->
        key(row.id) {
            HighlightRow(
                row,
                nowMillis,
                // Only the card being jumped to reports where it is, so scrolling doesn't run a callback per row.
                modifier = if (row.id == jump?.id) {
                    Modifier.bringIntoViewRequester(requester).onGloballyPositioned { target.value = it }
                } else {
                    Modifier
                },
                actions = { rowActions(row) },
            )
        }
    }
    if (shown < rows.size) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .testTag(HighlightsTestTags.MORE)
                .onGloballyPositioned { coordinates ->
                    if (coordinates.isAttached && coordinates.positionInWindow().y <= windowHeightPx * 2f) {
                        shown = nextShownCount(shown, rows.size)
                    }
                },
        )
    }
}
