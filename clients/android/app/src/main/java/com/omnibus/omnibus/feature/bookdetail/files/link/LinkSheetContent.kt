package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.audiobook.formatlink.AlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.feature.audiobook.PlaybackTimeFormat
import com.omnibus.omnibus.ui.components.ErrorStateView
import com.omnibus.omnibus.ui.components.FilledButton
import com.omnibus.omnibus.ui.components.InlineError
import com.omnibus.omnibus.ui.components.LoadingStateView
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the link row and the Position sync sheet. */
internal object LinkTestTags {
    const val ROW = "link-row"
    const val SHEET = "link-sheet"
    const val DIALOG = "link-dialog"
    const val CLOSE = "link-close"
    const val LOADING = "link-loading"
    const val ERROR = "link-error"
    const val LANES = "link-lanes"
    const val NOTE = "link-note"
    const val SEQUENCE = "link-sequence"
    const val NARRATIONS = "link-narrations"
    const val CONFIRM = "link-confirm"
    const val FOLLOW = "link-follow"
    const val ASK_UNLINK = "link-ask-unlink"
    const val KEEP = "link-keep"
    const val UNLINK = "link-unlink"
    const val FAILURE = "link-failure"
    const val OFFLINE = "link-offline"
    const val DISCARD = "link-discard"
    const val KEEP_CHOOSING = "link-keep-choosing"
    fun file(id: Long) = "link-file-$id"
}

/** What the sheet reports taps through. The section wires them to the ViewModel. */
internal class LinkSheetActions(
    val onClose: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onPickSequence: () -> Unit = {},
    val onPickNarrations: () -> Unit = {},
    val onPickNarration: (Long) -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onFollowChange: (Boolean) -> Unit = {},
    val onAskToUnlink: () -> Unit = {},
    val onKeepLinked: () -> Unit = {},
    val onUnlink: () -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onKeepChoosing: () -> Unit = {},
)

/** The opacity of an action that can't be used. */
private const val DISABLED_ALPHA = 0.45f

private val RADIO_SIZE = 20.dp

/** The sheet's body, without its window, so tests can render it. The title stays fixed and the rest scrolls. */
@Composable
internal fun LinkSheetContent(state: FormatLinkUIState, actions: LinkSheetActions, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier.fillMaxWidth().testTag(LinkTestTags.SHEET)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.book_detail_link_title),
                style = displayTextStyle(28.sp, palette.ink0, FontWeight.SemiBold),
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            CloseButton(enabled = !state.busy, onClick = actions.onClose)
        }
        when {
            state.alignment != null -> Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = Spacing.md),
            ) {
                if (state.askingUnlink) UnlinkQuestion(state, actions) else LinkBody(state, actions)
            }
            state.loadFailed -> Box(Modifier.fillMaxWidth().height(320.dp)) {
                ErrorStateView(
                    title = stringResource(R.string.book_detail_link_load_error_title),
                    message = stringResource(R.string.book_detail_link_load_error_message),
                    actionLabel = stringResource(R.string.book_detail_link_retry),
                    onRetry = actions.onRetry,
                    modifier = Modifier.testTag(LinkTestTags.ERROR),
                    background = palette.bg1,
                )
            }
            else -> Box(Modifier.fillMaxWidth().height(280.dp)) {
                LoadingStateView(
                    label = stringResource(R.string.book_detail_link_loading),
                    modifier = Modifier.testTag(LinkTestTags.LOADING),
                    background = palette.bg1,
                )
            }
        }
    }
}

@Composable
private fun CloseButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .testTag(LinkTestTags.CLOSE)
            .size(48.dp)
            .clip(CircleShape)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_reader_close),
            contentDescription = stringResource(R.string.book_detail_link_close),
            tint = OmnibusTheme.palette.ink0,
            modifier = Modifier.size(19.dp),
        )
    }
}

/** The intro, the preview, the choice, the note, then the actions. */
@Composable
private fun ColumnScope.LinkBody(state: FormatLinkUIState, actions: LinkSheetActions) {
    val palette = OmnibusTheme.palette
    val alignment = state.alignment ?: return
    val preview = remember(alignment, state.choice) { linkPreview(alignment, state.choice) }
    val syncing = alignment.link?.stale == false

    Text(
        text = stringResource(if (syncing) R.string.book_detail_link_intro_on else R.string.book_detail_link_intro_off),
        style = uiTextStyle(14, FontWeight.Normal, palette.ink1),
        modifier = Modifier.padding(top = 2.dp, bottom = 14.dp),
    )
    LinkLanes(preview)
    if (alignment.audioFiles.size > 1) AudioChoice(alignment.audioFiles, state, actions)
    NoteLine(preview.note, Modifier.padding(top = Spacing.md, bottom = Spacing.md))

    FilledButton(
        text = stringResource(
            if (state.saving == LinkAction.Confirm) R.string.book_detail_link_saving else R.string.book_detail_link_confirm,
        ),
        onClick = actions.onConfirm,
        enabled = state.canChange,
        modifier = Modifier.testTag(LinkTestTags.CONFIRM),
    )
    val failure = state.failure
    if (failure != null && (failure.action != LinkAction.Follow || state.follow == null)) FailureLine(failure)
    if (!state.isOnline) OfflineLine()
    state.follow?.let { FollowSwitch(it, state, actions.onFollowChange) }
    if (state.linked) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = Spacing.xs)
                .heightIn(min = 48.dp)
                .widthIn(min = 120.dp)
                .clip(RoundedCornerShape(Radius.md))
                .clickable(enabled = state.canChange, role = Role.Button, onClick = actions.onAskToUnlink)
                .testTag(LinkTestTags.ASK_UNLINK),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.book_detail_link_unlink),
                style = uiTextStyle(14, FontWeight.SemiBold, palette.badText),
                modifier = Modifier.alpha(if (state.canChange) 1f else DISABLED_ALPHA),
            )
        }
    }
}

/** How a book's several audio files fit together, and which one to sync when each is the whole book. */
@Composable
private fun AudioChoice(files: List<AlignedAudioFile>, state: FormatLinkUIState, actions: LinkSheetActions) {
    val palette = OmnibusTheme.palette
    val narration = state.choice as? LinkChoice.Narration
    Text(
        text = stringResource(R.string.book_detail_link_choice_title, files.size),
        style = uiTextStyle(15, FontWeight.SemiBold, palette.ink0),
        modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.xs).semantics { heading() },
    )
    Column(Modifier.selectableGroup()) {
        WayOption(
            title = stringResource(R.string.book_detail_link_sequence),
            detail = stringResource(R.string.book_detail_link_sequence_detail),
            selected = narration == null,
            enabled = !state.busy,
            onClick = actions.onPickSequence,
            tag = LinkTestTags.SEQUENCE,
        )
        WayOption(
            title = stringResource(R.string.book_detail_link_narrations),
            detail = stringResource(R.string.book_detail_link_narrations_detail),
            selected = narration != null,
            enabled = !state.busy,
            onClick = actions.onPickNarrations,
            tag = LinkTestTags.NARRATIONS,
        )
    }
    if (narration == null) return
    Column(Modifier.selectableGroup().padding(start = RADIO_SIZE + Spacing.md)) {
        files.forEach { file ->
            HorizontalDivider(thickness = 0.5.dp, color = palette.line)
            OptionRow(
                selected = file.id == narration.fileId,
                enabled = !state.busy,
                onClick = { actions.onPickNarration(file.id) },
                tag = LinkTestTags.file(file.id),
                alignment = Alignment.CenterVertically,
            ) {
                Text(file.name, style = uiTextStyle(14, FontWeight.Normal, palette.ink0), modifier = Modifier.weight(1f))
                Text(
                    PlaybackTimeFormat.hoursMinutes(file.seconds),
                    style = uiTextStyle(13, FontWeight.Normal, palette.ink2),
                )
            }
        }
    }
}

@Composable
private fun WayOption(
    title: String,
    detail: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    val palette = OmnibusTheme.palette
    OptionRow(selected, enabled, onClick, tag, Alignment.Top) {
        Column {
            Text(title, style = uiTextStyle(15, FontWeight.SemiBold, palette.ink0))
            Text(detail, style = uiTextStyle(14, FontWeight.Normal, palette.ink1))
        }
    }
}

/** A radio button and its [content], selected by a tap anywhere on the row. */
@Composable
private fun OptionRow(
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
    alignment: Alignment.Vertical,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .testTag(tag)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = alignment,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            modifier = Modifier.size(RADIO_SIZE),
            colors = RadioButtonDefaults.colors(selectedColor = palette.accent, unselectedColor = palette.ink2),
        )
        content()
    }
}

/** How exact a jump will be. The mark repeats the colour, so it is never told by colour alone. */
@Composable
private fun NoteLine(note: LinkNote, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val (mark, color) = when (note) {
        LinkNote.SyncPoints, is LinkNote.Matched -> "✓" to palette.ok
        LinkNote.FilesChanged -> "!" to palette.warn
        LinkNote.UnsavedChoice, LinkNote.MarksDontAlign, LinkNote.NoMarks -> "≈" to palette.warn
    }
    val text = when (note) {
        LinkNote.FilesChanged -> stringResource(R.string.book_detail_link_note_stale)
        LinkNote.UnsavedChoice -> stringResource(R.string.book_detail_link_note_unsaved)
        LinkNote.SyncPoints -> stringResource(R.string.book_detail_link_note_sync_points)
        is LinkNote.Matched -> stringResource(R.string.book_detail_link_note_matched, note.matched, note.chapters)
        LinkNote.MarksDontAlign -> stringResource(R.string.book_detail_link_note_unaligned)
        LinkNote.NoMarks -> stringResource(R.string.book_detail_link_note_no_marks)
    }
    Row(
        modifier.fillMaxWidth().testTag(LinkTestTags.NOTE).semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(mark, style = uiTextStyle(14, FontWeight.Bold, color), modifier = Modifier.clearAndSetSemantics {})
        Text(text, style = uiTextStyle(14, FontWeight.Normal, palette.ink1))
    }
}

@Composable
private fun OfflineLine() {
    Text(
        text = stringResource(R.string.book_detail_link_offline),
        style = uiTextStyle(13, FontWeight.Normal, OmnibusTheme.palette.ink2),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(LinkTestTags.OFFLINE),
    )
}

@Composable
private fun FollowSwitch(checked: Boolean, state: FormatLinkUIState, onChange: (Boolean) -> Unit) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm)
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = state.canChange, role = Role.Switch, onValueChange = onChange)
            .testTag(LinkTestTags.FOLLOW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.book_detail_link_follow),
            style = uiTextStyle(15, FontWeight.SemiBold, palette.ink0),
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = state.canChange,
            colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = palette.accentInk),
        )
    }
    Text(
        text = stringResource(R.string.book_detail_link_follow_detail),
        style = uiTextStyle(13, FontWeight.Normal, palette.ink2),
    )
    state.failure?.takeIf { it.action == LinkAction.Follow }?.let { FailureLine(it) }
}

@Composable
private fun FailureLine(failure: LinkFailure) {
    val text = when (failure.reason) {
        LinkFailureReason.BookChanged -> R.string.book_detail_link_failed_book_changed
        LinkFailureReason.NoAnswer -> when (failure.action) {
            LinkAction.Confirm -> R.string.book_detail_link_confirm_failed_no_answer
            LinkAction.Unlink -> R.string.book_detail_link_unlink_failed_no_answer
            LinkAction.Follow -> R.string.book_detail_link_follow_failed_no_answer
        }
        LinkFailureReason.Other -> when (failure.action) {
            LinkAction.Confirm -> R.string.book_detail_link_confirm_failed
            LinkAction.Unlink -> R.string.book_detail_link_unlink_failed
            LinkAction.Follow -> R.string.book_detail_link_follow_failed
        }
    }
    InlineError(
        message = stringResource(text),
        modifier = Modifier
            .padding(top = Spacing.sm)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(LinkTestTags.FAILURE),
    )
}

/** What unlinking does, asked in place of the sheet's body. */
@Composable
private fun UnlinkQuestion(state: FormatLinkUIState, actions: LinkSheetActions) {
    val palette = OmnibusTheme.palette
    val syncPoints = state.alignment?.link?.syncPoints ?: 0
    val unlinking = state.saving == LinkAction.Unlink
    Text(
        text = if (syncPoints > 0) {
            pluralStringResource(R.plurals.book_detail_link_unlink_sync_points, syncPoints, syncPoints)
        } else {
            stringResource(R.string.book_detail_link_unlink_question)
        },
        style = uiTextStyle(15, FontWeight.Normal, palette.ink0),
        modifier = Modifier.padding(top = Spacing.xs).semantics { liveRegion = LiveRegionMode.Polite },
    )
    state.failure?.let { FailureLine(it) }
    if (!state.isOnline) OfflineLine()
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = actions.onKeepLinked,
            enabled = !state.busy,
            shape = RoundedCornerShape(Radius.md),
            border = BorderStroke(0.5.dp, palette.line2),
            colors = ButtonDefaults.buttonColors(containerColor = palette.bg2, contentColor = palette.ink0),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(LinkTestTags.KEEP),
        ) {
            Text(stringResource(R.string.book_detail_link_keep), style = uiTextStyle(14, FontWeight.SemiBold, palette.ink0))
        }
        Button(
            onClick = actions.onUnlink,
            enabled = state.canChange,
            shape = RoundedCornerShape(Radius.md),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.bad,
                contentColor = palette.accentInk,
                disabledContainerColor = palette.bad.copy(alpha = DISABLED_ALPHA),
                disabledContentColor = palette.accentInk,
            ),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(LinkTestTags.UNLINK),
        ) {
            Text(
                stringResource(if (unlinking) R.string.book_detail_link_unlinking else R.string.book_detail_link_unlink),
                style = uiTextStyle(14, FontWeight.SemiBold, palette.accentInk),
            )
        }
    }
}
