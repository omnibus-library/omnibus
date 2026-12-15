package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.bookdetail.BookDetailSection
import com.omnibus.omnibus.feature.bookdetail.BookDetailSectionContext
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/**
 * The Files tab's link row, and the Position sync sheet it opens. It renders nothing, and creates no ViewModel, for a
 * book whose formats can't be linked.
 */
internal object FormatLinkSection : BookDetailSection {

    @Composable
    override fun Content(context: BookDetailSectionContext, modifier: Modifier) {
        if (!offersLink(context.book)) return
        val viewModel = hiltViewModel<FormatLinkViewModel, FormatLinkViewModel.Factory>(
            creationCallback = { it.create(context.book.uuid) },
        )
        val state by viewModel.uiState.collectAsState()
        LaunchedEffect(viewModel, context.reloadKey) { viewModel.load() }
        LinkRow(state.row, onClick = viewModel::open, modifier = modifier.padding(top = Spacing.screen))
        if (state.open) {
            LinkSheet(
                state = state,
                actions = remember(viewModel) { viewModel.sheetActions() },
                onRequestClose = viewModel::requestClose,
                onClosed = viewModel::closed,
            )
        }
    }
}

/** The sheet's taps, as this ViewModel takes them. */
internal fun FormatLinkViewModel.sheetActions() = LinkSheetActions(
    onClose = ::requestClose,
    onRetry = ::load,
    onPickSequence = ::pickSequence,
    onPickNarrations = ::pickNarrations,
    onPickNarration = ::pickNarration,
    onConfirm = ::confirm,
    onFollowChange = ::setFollow,
    onAskToUnlink = ::askToUnlink,
    onKeepLinked = ::keepLinked,
    onUnlink = ::unlink,
    onDiscard = ::discard,
    onKeepChoosing = ::keepChoosing,
)

/** The row: whether the formats are linked, and the way into the sheet. */
@Composable
internal fun LinkRow(state: LinkRowState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.bg1)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(LinkTestTags.ROW)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(
                    when (state) {
                        LinkRowState.Offer -> R.string.book_detail_link_row_offer
                        LinkRowState.Linked -> R.string.book_detail_link_row_linked
                        LinkRowState.Check -> R.string.book_detail_link_row_check
                    },
                ),
                style = uiTextStyle(16, FontWeight.SemiBold, palette.ink0),
            )
            Text(
                text = stringResource(
                    when (state) {
                        LinkRowState.Offer -> R.string.book_detail_link_row_offer_detail
                        LinkRowState.Linked -> R.string.book_detail_link_row_linked_detail
                        LinkRowState.Check -> R.string.book_detail_link_row_check_detail
                    },
                ),
                style = uiTextStyle(14, FontWeight.Normal, palette.ink1),
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_reader_chevron_right),
            contentDescription = null,
            tint = palette.ink1,
            modifier = Modifier.padding(start = Spacing.md).size(20.dp),
        )
    }
}
