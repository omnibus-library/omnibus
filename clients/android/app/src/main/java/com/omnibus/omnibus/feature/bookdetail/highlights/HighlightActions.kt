package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.remote.formatOf
import com.omnibus.omnibus.feature.bookdetail.more.BookMoreMenuRow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.labelRes
import com.omnibus.omnibus.ui.theme.tint

/**
 * A row's footer actions: the ⋯ button and its menu, on every highlight. The menu holds Open in book, Make a quote card,
 * Copy, Share, the five colours with a check on the current one, and Delete. The text actions are disabled for a highlight
 * with no passage, and Open in book for one with no EPUB position (a PDF anchor, or none). Each callback gets what it
 * acts on; [onDelete] only asks, and the question is the tab's.
 */
@Composable
internal fun HighlightRowActions(
    row: HighlightRowModel,
    onOpenInBook: (String) -> Unit,
    onQuoteCard: (String) -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onRecolor: (HighlightColor) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = row.text
    val location = row.location?.takeIf { formatOf(it) == "epub" }
    var expanded by remember { mutableStateOf(false) }
    fun closing(action: () -> Unit) = {
        expanded = false
        action()
    }
    Box(modifier) {
        Box(
            Modifier
                .size(48.dp)
                .clickable(role = Role.Button) { expanded = true }
                .testTag(HighlightsTestTags.ACTIONS),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_book_detail_more_dots),
                contentDescription = stringResource(R.string.book_detail_highlights_actions),
                tint = OmnibusTheme.palette.ink1,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 6.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = OmnibusTheme.palette.bg2,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
        ) {
            BookMoreMenuRow(
                label = stringResource(R.string.book_detail_highlights_open_in_book),
                icon = R.drawable.ic_tab_library,
                enabled = location != null,
                subLabel = null,
                onClick = closing { location?.let(onOpenInBook) },
                modifier = Modifier.testTag(HighlightsTestTags.MENU_OPEN),
            )
            BookMoreMenuRow(
                label = stringResource(R.string.book_detail_highlights_quote_card),
                icon = R.drawable.ic_book_detail_more_quote,
                enabled = text != null,
                subLabel = null,
                onClick = closing { text?.let(onQuoteCard) },
                modifier = Modifier.testTag(HighlightsTestTags.MENU_QUOTE),
            )
            BookMoreMenuRow(
                label = stringResource(R.string.book_detail_highlights_copy),
                icon = R.drawable.ic_reader_copy,
                enabled = text != null,
                subLabel = null,
                onClick = closing { text?.let(onCopy) },
                modifier = Modifier.testTag(HighlightsTestTags.MENU_COPY),
            )
            BookMoreMenuRow(
                label = stringResource(R.string.book_detail_highlights_share),
                icon = R.drawable.ic_book_detail_more_export,
                enabled = text != null,
                subLabel = null,
                onClick = closing { text?.let(onShare) },
                modifier = Modifier.testTag(HighlightsTestTags.MENU_SHARE),
            )
            ColorRow(row.color) { color -> closing { onRecolor(color) }() }
            BookMoreMenuRow(
                label = stringResource(R.string.book_detail_highlights_delete),
                icon = R.drawable.ic_book_detail_more_delete,
                enabled = true,
                subLabel = null,
                onClick = closing(onDelete),
                modifier = Modifier.testTag(HighlightsTestTags.MENU_DELETE),
            )
        }
    }
}

/** The five colours as swatches, with a check on [current]; choosing one hands it over. */
@Composable
private fun ColorRow(current: HighlightColor, onChoose: (HighlightColor) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HighlightColor.entries.forEach { color ->
            val name = stringResource(color.labelRes)
            Box(
                Modifier
                    .size(32.dp)
                    .background(color.tint(), CircleShape)
                    .clickable(role = Role.RadioButton) { onChoose(color) }
                    .semantics { contentDescription = name; selected = color == current }
                    .testTag(HighlightsTestTags.swatch(color)),
                contentAlignment = Alignment.Center,
            ) {
                if (color == current) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = OmnibusTheme.palette.bg0,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Asks "Delete this passage?" with Cancel and Delete. While the delete is [inFlight] its buttons are disabled and the
 * scrim and back do nothing, so the question stays until the server answers.
 */
@Composable
internal fun DeleteHighlightDialog(inFlight: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val palette = OmnibusTheme.palette
    AlertDialog(
        onDismissRequest = { if (!inFlight) onCancel() },
        properties = DialogProperties(dismissOnBackPress = !inFlight, dismissOnClickOutside = !inFlight),
        icon = { Icon(painter = painterResource(R.drawable.ic_reader_delete), contentDescription = null) },
        title = { Text(stringResource(R.string.book_detail_highlights_delete_title)) },
        text = { Text(stringResource(R.string.book_detail_highlights_delete_message)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !inFlight,
                modifier = Modifier.heightIn(min = 48.dp).testTag(HighlightsTestTags.DELETE_CONFIRM),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.bad),
            ) {
                Text(stringResource(R.string.book_detail_highlights_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                enabled = !inFlight,
                modifier = Modifier.heightIn(min = 48.dp).testTag(HighlightsTestTags.DELETE_CANCEL),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.accentText),
            ) {
                Text(stringResource(R.string.book_detail_highlights_delete_cancel))
            }
        },
        containerColor = palette.bg2,
        iconContentColor = palette.bad,
        titleContentColor = palette.ink0,
        textContentColor = palette.ink1,
    )
}
