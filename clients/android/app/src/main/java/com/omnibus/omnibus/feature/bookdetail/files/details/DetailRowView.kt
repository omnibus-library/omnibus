package com.omnibus.omnibus.feature.bookdetail.files.details

import android.content.ClipData
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.uiTextStyle

private const val VALUE_MAX_LINES = 2

/** How many lines a long row shows until it is expanded. */
internal const val COLLAPSED_LINES = 4
private val LabelValueGap = 16.dp

/**
 * One "label, value" row. Each of the value's lines is right-aligned on up to two lines of text and cut in the middle
 * when it is longer, and it can be selected; copying copies every line whole. A row of more than [COLLAPSED_LINES]
 * lines shows that many under a "View all" button, and starts collapsed whenever it is composed anew. The row reads to
 * TalkBack as one item, "label, value", with every line whatever is shown; the button is a control of its own.
 */
@Composable
internal fun DetailRowView(item: DetailItem, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val lineColor = palette.line
    val collapsible = item.lines.size > COLLAPSED_LINES
    var expanded by rememberSaveable(item.row) { mutableStateOf(false) }
    val visible = if (collapsible && !expanded) item.lines.take(COLLAPSED_LINES) else item.lines

    Column(
        modifier
            .fillMaxWidth()
            .drawBehind {
                val rule = 1.dp.toPx()
                drawRect(lineColor, topLeft = Offset(0f, size.height - rule), size = Size(size.width, rule))
            },
    ) {
        DetailRowContent(item, visible)
        if (collapsible) {
            ExpandToggle(
                label = if (expanded) {
                    stringResource(R.string.book_detail_details_files_show_fewer)
                } else {
                    pluralStringResource(R.plurals.book_detail_details_files_view_all, item.lines.size, item.lines.size)
                },
                onClick = { expanded = !expanded },
                modifier = Modifier.align(Alignment.End).testTag(BookDetailsTestTags.toggle(item.row)),
            )
        }
    }
}

/** The label and the [visible] lines of [item]'s value, merged into one TalkBack item that reads every line. */
@Composable
private fun DetailRowContent(item: DetailItem, visible: List<String>) {
    val palette = OmnibusTheme.palette
    val label = stringResource(item.row.labelRes())
    val description = stringResource(R.string.book_detail_details_row_description, label, item.lines.joinToString(", "))
    val labelStyle = uiTextStyle(15.sp, FontWeight.Normal, palette.ink1)
    val valueStyle = uiTextStyle(15.sp, FontWeight.Medium, palette.ink0).copy(textAlign = TextAlign.End)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .testTag(BookDetailsTestTags.row(item.row))
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        // The value gets what the label and the gap leave, so the cut is made against the width it will really have.
        val labelWidth = remember(label, labelStyle, density) {
            measurer.measure(label, labelStyle, maxLines = 1, softWrap = false).size.width
        }
        val valueWidth = (constraints.maxWidth - labelWidth - with(density) { LabelValueGap.roundToPx() }).coerceAtLeast(0)
        val shown = remember(visible, valueWidth, valueStyle, density) {
            visible.map { line ->
                fitMiddle(line) { candidate ->
                    !measurer.measure(
                        candidate,
                        valueStyle,
                        maxLines = VALUE_MAX_LINES,
                        constraints = Constraints(maxWidth = valueWidth),
                    ).hasVisualOverflow
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(LabelValueGap),
        ) {
            Text(label, style = labelStyle, maxLines = 1)
            // Several lines are copied whole too, so the copy is one name per line whatever the selection joins them with.
            val copiesWhole = shown != item.lines || item.lines.size > 1
            CopiesWholeValue(whole = item.value, enabled = copiesWhole, modifier = Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().testTag(BookDetailsTestTags.value(item.row))) {
                    shown.forEach { line ->
                        Text(
                            text = line,
                            style = valueStyle,
                            maxLines = VALUE_MAX_LINES,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** The text button under a long row that expands or collapses it. Its 48dp height is the touch target. */
@Composable
private fun ExpandToggle(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(label, style = uiTextStyle(15.sp, FontWeight.SemiBold, OmnibusTheme.palette.accentText))
    }
}

@StringRes
private fun DetailRow.labelRes(): Int = when (this) {
    DetailRow.Publisher -> R.string.book_detail_details_publisher
    DetailRow.Published -> R.string.book_detail_details_published
    DetailRow.Series -> R.string.book_detail_details_series
    DetailRow.Language -> R.string.book_detail_details_language
    DetailRow.Isbn -> R.string.book_detail_details_isbn
    DetailRow.Added -> R.string.book_detail_details_added
    DetailRow.Files -> R.string.book_detail_details_files
}

/**
 * A [SelectionContainer] whose Copy puts [whole] on the clipboard, for a value shown cut in the middle ([enabled]),
 * so a copied value is never the cut text with its ellipsis. The container copies through [LocalClipboard], so that
 * is what is wrapped; the menu that asks for the copy does not matter.
 */
@Composable
private fun CopiesWholeValue(
    whole: String,
    enabled: Boolean,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val wrapped = remember(clipboard, whole, enabled) { if (enabled) WholeValueClipboard(clipboard, whole) else clipboard }
    CompositionLocalProvider(LocalClipboard provides wrapped) {
        SelectionContainer(modifier, content = content)
    }
}

/** A [Clipboard] that stores [whole] whatever it is asked to store, and otherwise behaves as [delegate]. */
internal class WholeValueClipboard(
    private val delegate: Clipboard,
    private val whole: String,
) : Clipboard by delegate {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        delegate.setClipEntry(clipEntry?.let { ClipEntry(ClipData.newPlainText(null, whole)) })
    }
}
