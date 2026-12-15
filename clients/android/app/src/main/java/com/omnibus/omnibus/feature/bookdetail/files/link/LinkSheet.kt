package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius

/** The width from which the sheet is a centred dialog, where the shell's navigation rail appears. */
private val CENTERED_MIN_WIDTH = 600.dp

/** The widest the centred dialog gets. */
private val DIALOG_MAX_WIDTH = 560.dp

/** The drag handle with Material's padding around it. */
private val DRAG_HANDLE_HEIGHT = 49.dp

/** The tallest each form gets, as a share of the window. */
private const val SHEET_MAX_HEIGHT = 0.9f
private const val DIALOG_MAX_HEIGHT = 0.8f

/**
 * The Position sync sheet: a bottom sheet in a compact window, and a centred dialog from [CENTERED_MIN_WIDTH]. Above it
 * sits only the question that asks before a changed choice is dropped. Internal so tests can force either form.
 *
 * @param onRequestClose Called when the reader tries to close it by a swipe, the scrim or Back.
 * @param onClosed Called once it has gone.
 */
@Composable
internal fun LinkSheet(
    state: FormatLinkUIState,
    actions: LinkSheetActions,
    onRequestClose: () -> Unit,
    onClosed: () -> Unit,
    centered: Boolean = LocalWindowInfo.current.containerDpSize.width >= CENTERED_MIN_WIDTH,
) {
    if (centered) {
        LinkDialog(state, actions, onRequestClose, onClosed)
    } else {
        LinkBottomSheet(state, actions, onRequestClose, onClosed)
    }
    if (state.confirmingDiscard) DiscardChoiceDialog(actions.onDiscard, actions.onKeepChoosing)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkBottomSheet(
    state: FormatLinkUIState,
    actions: LinkSheetActions,
    onRequestClose: () -> Unit,
    onClosed: () -> Unit,
) {
    val palette = OmnibusTheme.palette
    // The sheet state keeps the lambda it was created with, so it reads the latest state through these.
    val current by rememberUpdatedState(state)
    val requestClose by rememberUpdatedState(onRequestClose)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            // A hide the ViewModel asked for goes ahead. Any other has to be allowed by it first.
            if (target != SheetValue.Hidden || current.closing || !(current.busy || current.choiceChanged)) {
                true
            } else {
                requestClose()
                false
            }
        },
    )
    LaunchedEffect(state.closing) {
        if (state.closing) {
            sheetState.hide()
            onClosed()
        }
    }
    // The cap goes on the content, because a height on the sheet itself lifts it off the bottom of the window. So what
    // the sheet adds around the content comes off it.
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val maxHeight = LocalWindowInfo.current.containerDpSize.height * SHEET_MAX_HEIGHT - DRAG_HANDLE_HEIGHT - navigationBar
    ModalBottomSheet(
        onDismissRequest = onRequestClose,
        sheetState = sheetState,
        sheetGesturesEnabled = !state.busy,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl),
        containerColor = palette.bg1,
        contentColor = palette.ink0,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 36.dp, height = 5.dp, color = palette.line2) },
    ) {
        LinkSheetContent(state, actions, Modifier.heightIn(max = maxHeight))
    }
}

/** The centred form. A dialog has no slide to wait for, so it is gone as soon as it closes. */
@Composable
private fun LinkDialog(
    state: FormatLinkUIState,
    actions: LinkSheetActions,
    onRequestClose: () -> Unit,
    onClosed: () -> Unit,
) {
    LaunchedEffect(state.closing) { if (state.closing) onClosed() }
    val windowHeight = LocalWindowInfo.current.containerDpSize.height
    Dialog(onDismissRequest = onRequestClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LinkDialogCard(state, actions, Modifier.heightIn(max = windowHeight * DIALOG_MAX_HEIGHT))
    }
}

/** The dialog's card, without its window, so a screenshot can render it. */
@Composable
internal fun LinkDialogCard(state: FormatLinkUIState, actions: LinkSheetActions, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Surface(
        modifier = modifier.widthIn(max = DIALOG_MAX_WIDTH).fillMaxWidth().testTag(LinkTestTags.DIALOG),
        shape = RoundedCornerShape(Radius.xl),
        color = palette.bg1,
        contentColor = palette.ink0,
        border = BorderStroke(0.5.dp, palette.line2),
    ) {
        LinkSheetContent(state, actions, Modifier.padding(horizontal = 8.dp, vertical = 14.dp))
    }
}

/** Asks before a changed choice is dropped. Dismissing it keeps the choice. */
@Composable
private fun DiscardChoiceDialog(onDiscard: () -> Unit, onKeep: () -> Unit) {
    val palette = OmnibusTheme.palette
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.book_detail_link_discard_title)) },
        text = { Text(stringResource(R.string.book_detail_link_discard_message)) },
        confirmButton = {
            TextButton(
                onClick = onDiscard,
                modifier = Modifier.heightIn(min = 48.dp).testTag(LinkTestTags.DISCARD),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.bad),
            ) { Text(stringResource(R.string.book_detail_link_discard_confirm)) }
        },
        dismissButton = {
            TextButton(
                onClick = onKeep,
                modifier = Modifier.heightIn(min = 48.dp).testTag(LinkTestTags.KEEP_CHOOSING),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.ink0),
            ) { Text(stringResource(R.string.book_detail_link_discard_keep)) }
        },
        containerColor = palette.bg2,
        titleContentColor = palette.ink0,
        textContentColor = palette.ink1,
    )
}
