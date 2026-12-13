package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.labelRes
import com.omnibus.omnibus.ui.theme.tint
import com.omnibus.omnibus.ui.theme.uiTextStyle
import java.util.TimeZone

/**
 * What a row shows: its passage and note (blank text and note already trimmed to null), colour, chapter and date.
 * [location] is where the highlight sits in the book, which Open in book hands to the reader. [textMarks] and [noteMarks]
 * are the ranges of the passage and the raw note that a search matched.
 */
data class HighlightRowModel(
    val id: Long,
    val text: String?,
    val note: String?,
    val color: HighlightColor,
    val chapterNumber: Int?,
    val createdAtMillis: Long?,
    val location: String? = null,
    val textMarks: List<IntRange> = emptyList(),
    val noteMarks: List<IntRange> = emptyList(),
)

private val CardShape = RoundedCornerShape(12.dp)
private val RuleWidth = 4.dp
private val CardGap = 10.dp

/** The room text leaves at its end so it never runs under the card's rounded corner. */
private val TextEndInset = 12.dp

/**
 * One highlight as a card: a rounded surface with a colour rule on its start edge, the passage (or the other-device line),
 * the note and a footer, then a gap. [modifier] applies inside the card's clip. [actions] fills the footer's trailing end;
 * the Highlights list passes nothing, so no button is drawn.
 */
@Composable
internal fun HighlightRow(
    row: HighlightRowModel,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val palette = OmnibusTheme.palette
    val locale = LocalConfiguration.current.locales[0]
    val chapterPattern = stringResource(R.string.book_detail_highlights_chapter)
    val footer = remember(row.chapterNumber, row.createdAtMillis, nowMillis, locale, chapterPattern) {
        highlightFooter(
            chapterNumber = row.chapterNumber,
            createdAtMillis = row.createdAtMillis,
            nowMillis = nowMillis,
            locale = locale,
            timeZone = TimeZone.getDefault(),
            chapterLabel = { String.format(locale, chapterPattern, it) },
        )
    }
    val colorName = stringResource(row.color.labelRes)
    val rule = row.color.tint()
    val matchStyle = searchMatchStyle(palette)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = CardGap)
            .clip(CardShape)
            .then(modifier)
            .background(palette.bg1)
            .drawBehind {
                val width = RuleWidth.toPx()
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRect(rule, topLeft = Offset(left, 0f), size = Size(width, size.height))
            }
            .testTag(HighlightsTestTags.row(row.id))
            .semantics(mergeDescendants = true) {}
            .padding(start = RuleWidth + 14.dp, top = 14.dp, end = 4.dp),
    ) {
        val text = row.text
        if (text != null) {
            Text(
                marked(text, row.textMarks, matchStyle),
                style = displayTextStyle(size = 18, color = palette.ink0, weight = FontWeight.Medium)
                    .copy(fontStyle = FontStyle.Italic, lineHeight = 23.sp),
                modifier = Modifier.padding(end = TextEndInset).testTag(HighlightsTestTags.text(row.id)),
            )
        } else {
            Text(
                stringResource(R.string.book_detail_highlights_no_text),
                style = uiTextStyle(size = 15, weight = FontWeight.Normal, color = palette.ink1),
                modifier = Modifier.padding(end = TextEndInset).testTag(HighlightsTestTags.noText(row.id)),
            )
        }
        row.note?.let { note ->
            Text(
                marked(note, row.noteMarks, matchStyle),
                style = uiTextStyle(size = 15, weight = FontWeight.Normal, color = palette.ink1),
                modifier = Modifier.padding(top = 8.dp, end = TextEndInset).testTag(HighlightsTestTags.note(row.id)),
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(HighlightsTestTags.footerRow(row.id)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (footer != null) {
                Text(
                    footer,
                    style = uiTextStyle(size = 13, weight = FontWeight.Normal, color = palette.ink1),
                    modifier = Modifier.weight(1f).testTag(HighlightsTestTags.footer(row.id)),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            actions()
        }
        // Last, so the merged reading is the passage, note and footer, then the colour. On the card itself the
        // description would replace all of them.
        Box(Modifier.semantics { contentDescription = colorName })
    }
}

/** How a search match reads on a card: accent text, underlined, on a wash of the accent over the card. */
internal fun searchMatchStyle(palette: OmnibusPalette) = SpanStyle(
    color = palette.accentText,
    // The strongest wash that keeps the light theme's text at 4.5:1 once the fill is drawn in 8 bits.
    background = palette.accent.copy(alpha = 0.14f),
    textDecoration = TextDecoration.Underline,
)

/** [text] with [style] over each of [marks], the ranges a search matched. */
internal fun marked(text: String, marks: List<IntRange>, style: SpanStyle): AnnotatedString = AnnotatedString(
    text,
    marks.map { AnnotatedString.Range(style, it.first.coerceAtLeast(0), (it.last + 1).coerceAtMost(text.length)) },
)
