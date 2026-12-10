package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import com.omnibus.omnibus.feature.bookdetail.BookDetailMessage
import com.omnibus.omnibus.feature.bookdetail.BookDetailDestination
import com.omnibus.omnibus.R
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import android.os.Build
import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.omnibus.omnibus.feature.bookdetail.BookDetailSection
import com.omnibus.omnibus.feature.bookdetail.BookDetailSectionContext
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.quotecard.QuoteCardSheet
import com.omnibus.omnibus.feature.quotecard.passageShareIntent

/**
 * The Highlights tab. It renders nothing for a book with no uniqueIdentifier, before it creates its ViewModel, so such a
 * book needs no Hilt. Each row's menu opens the book at the highlight, makes a quote card, copies or shares the passage,
 * recolours it, or asks to delete it; a change that doesn't take comes back as a message on the page.
 */
internal object HighlightsSection : BookDetailSection {

    @Composable
    override fun Content(context: BookDetailSectionContext, modifier: Modifier) {
        if (context.book.uniqueIdentifier.isNullOrBlank()) return
        val viewModel = hiltViewModel<HighlightsViewModel, HighlightsViewModel.Factory>(
            key = "highlights-${context.book.uuid}",
            creationCallback = { it.create(context.book.uuid, context.book.hasEpub, context.book.hasPdf) },
        )
        LaunchedEffect(context.reloadKey) { viewModel.reload(context.reloadKey) }
        val state by viewModel.uiState.collectAsState()
        val androidContext = LocalContext.current
        val clipboard = LocalClipboard.current
        val scope = rememberCoroutineScope()
        var quotedPassage by rememberSaveable { mutableStateOf<String?>(null) }
        val handlers = remember(viewModel, context.tabs) { viewModel.handlers(scrollTo = context.tabs::scrollToElement) }
        // Back closes an open search before it leaves the page.
        BackHandler(enabled = (state.content as? HighlightsUIContent.Loaded)?.search != null) { viewModel.closeSearch() }
        val failures = mapOf(
            HighlightsMessage.RecolorFailed to stringResource(R.string.book_detail_highlights_recolor_failed),
            HighlightsMessage.DeleteFailed to stringResource(R.string.book_detail_highlights_delete_failed),
        )
        val latestFailures by rememberUpdatedState(failures)
        val copyLabel = stringResource(R.string.book_detail_highlights_copy_label)
        val copiedText = stringResource(R.string.book_detail_highlights_copied)
        LaunchedEffect(viewModel) {
            viewModel.messages.collect { context.onShowMessage(BookDetailMessage(latestFailures.getValue(it))) }
        }
        HighlightsContent(
            state,
            handlers,
            modifier = modifier,
            rowActions = { row ->
                HighlightRowActions(
                    row,
                    onOpenInBook = { context.onNavigate(BookDetailDestination.Reader(context.book.uuid, startCfi = it)) },
                    onQuoteCard = { quotedPassage = it },
                    onCopy = { passage ->
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(copyLabel, passage))) }
                        // From Android 13 the system confirms a copy itself.
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            context.onShowMessage(BookDetailMessage(copiedText))
                        }
                    },
                    onShare = { androidContext.startActivity(passageShareIntent(it)) },
                    onRecolor = { viewModel.recolor(row.id, it) },
                    onDelete = { viewModel.askDelete(row.id) },
                )
            },
        )
        quotedPassage?.let {
            QuoteCardSheet(it, context.book.coverIdentity(), onDismiss = { quotedPassage = null })
        }
    }
}

/** What the tab's controls ask of [this]. */
internal fun HighlightsViewModel.handlers(scrollTo: ((LayoutCoordinates) -> Unit)? = null) = HighlightsHandlers(
    onRetry = ::retry,
    onToggleChapter = ::toggleChapter,
    onToggleFold = ::toggleFold,
    onJump = ::jumpToChapter,
    onJumpHandled = ::jumpHandled,
    onView = ::setView,
    onSort = ::setSort,
    onColor = ::setColor,
    onOpenSearch = ::openSearch,
    onQuery = ::setQuery,
    onScope = ::setScope,
    onCloseSearch = ::closeSearch,
    onClearQuery = ::clearQuery,
    onConfirmDelete = ::confirmDelete,
    onCancelDelete = ::cancelDelete,
    scrollTo = scrollTo,
)
