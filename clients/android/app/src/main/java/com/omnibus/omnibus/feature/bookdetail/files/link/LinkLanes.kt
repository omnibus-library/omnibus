package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.audiobook.PlaybackTimeFormat
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The sign for a place that is worked out rather than known. */
private const val ESTIMATE_MARK = "≈"

private val LANE_HEIGHT = 30.dp
private val LANE_GAP = 22.dp

/** How far a marker sticks out of its lane, above and below. */
private val MARKER_OVERHANG = 4.dp
private val MARKER_WIDTH = 2.dp

/** One marker's name and value, as the list under the lanes shows it. */
private data class PlaceText(val name: String, val value: String, val dashed: Boolean = false)

/**
 * The ebook over the audiobook, each as long as the whole book, with the reader's places marked on them and listed
 * underneath. To a screen reader the drawing is one item that says what the list says.
 */
@Composable
internal fun LinkLanes(preview: LinkPreview, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val ebookLabel = ebookLabelText(preview.ebookLabel)
    val audioLabel = audioLabelText(preview.audioLabel)
    val noPlaces = stringResource(R.string.book_detail_link_no_places)
    val places = placeTexts(preview)
    val spoken = buildList {
        add(ebookLabel)
        add(audioLabel)
        places.forEach { add(stringResource(R.string.book_detail_link_a11y_place, it.name, it.value)) }
    }.joinToString(". ")

    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = spoken }
                .testTag(LinkTestTags.LANES),
        ) {
            LaneLabel(ebookLabel, Modifier.padding(bottom = 6.dp))
            LaneCanvas(preview.ebook) { width ->
                preview.reading?.let { marker(it * width, palette.accent) }
            }
            EstimateGap(preview.mapped?.at, palette)
            LaneCanvas(preview.audio) { width ->
                preview.listened?.let { marker(it.at * width, palette.accent) }
                preview.mapped?.let { marker(it.at * width, palette.accent, dashed = true) }
            }
            LaneLabel(audioLabel, Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(Spacing.md))
        if (preview.hasPlaces) {
            places.forEach { PlaceRow(it) }
        } else {
            Text(
                text = noPlaces,
                style = uiTextStyle(14, FontWeight.Normal, palette.ink1),
                modifier = Modifier.padding(vertical = Spacing.xs),
            )
        }
    }
}

@Composable
private fun LaneLabel(text: String, modifier: Modifier) {
    Text(text, style = uiTextStyle(13, FontWeight.Normal, OmnibusTheme.palette.ink2), modifier = modifier)
}

/** A lane's ground, chapter ticks and file boundaries, then [markers], which gets the lane's width. */
@Composable
private fun LaneCanvas(lane: Lane, markers: DrawScope.(width: Float) -> Unit) {
    val palette = OmnibusTheme.palette
    Canvas(Modifier.fillMaxWidth().height(LANE_HEIGHT)) {
        val corner = CornerRadius(8.dp.toPx())
        val hairline = 1.dp.toPx()
        drawRoundRect(palette.bg2, cornerRadius = corner)
        lane.ticks.forEach { at ->
            val x = (at * size.width).toFloat()
            // A tick on the very edge would sit on the outline.
            if (x < hairline * 2 || x > size.width - hairline * 2) return@forEach
            drawLine(
                palette.ink2.copy(alpha = 0.6f), Offset(x, 8.dp.toPx()), Offset(x, size.height - 8.dp.toPx()), hairline,
            )
        }
        lane.boundaries.forEach { at ->
            val x = (at * size.width).toFloat()
            drawLine(palette.bg1, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
        }
        drawRoundRect(
            palette.line2,
            topLeft = Offset(hairline / 2, hairline / 2),
            size = Size(size.width - hairline, size.height - hairline),
            cornerRadius = corner,
            style = Stroke(hairline),
        )
        markers(size.width)
    }
}

/** A marker [x] pixels along the lane. [dashed] is for a place that is only worked out. */
private fun DrawScope.marker(x: Double, color: Color, dashed: Boolean = false) {
    val stroke = MARKER_WIDTH.toPx()
    val at = x.toFloat().coerceIn(stroke / 2, size.width - stroke / 2)
    drawLine(
        color = color,
        start = Offset(at, -MARKER_OVERHANG.toPx()),
        end = Offset(at, size.height + MARKER_OVERHANG.toPx()),
        strokeWidth = stroke,
        cap = if (dashed) StrokeCap.Butt else StrokeCap.Round,
        pathEffect = if (dashed) dashes() else null,
    )
}

private fun DrawScope.dashes() = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.5.dp.toPx()))

/** The space between the lanes, with "≈" over the mapped marker. */
@Composable
private fun EstimateGap(at: Double?, palette: OmnibusPalette) {
    val measurer = rememberTextMeasurer()
    val style = uiTextStyle(13, FontWeight.Normal, palette.ink0)
    Canvas(Modifier.fillMaxWidth().height(LANE_GAP)) {
        if (at == null) return@Canvas
        val text = measurer.measure(ESTIMATE_MARK, style)
        val left = (at * size.width).toFloat() - text.size.width / 2f
        drawText(
            text,
            topLeft = Offset(
                left.coerceIn(0f, size.width - text.size.width),
                size.height - MARKER_OVERHANG.toPx() - text.size.height + 2.dp.toPx(),
            ),
        )
    }
}

@Composable
private fun PlaceRow(place: PlaceText) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Canvas(Modifier.size(MARKER_WIDTH, 14.dp)) {
            drawLine(
                color = palette.accent,
                start = Offset(size.width / 2, 0f),
                end = Offset(size.width / 2, size.height),
                strokeWidth = size.width,
                pathEffect = if (place.dashed) dashes() else null,
            )
        }
        Text(place.name, style = uiTextStyle(14, FontWeight.Normal, palette.ink1), modifier = Modifier.weight(1f))
        Text(place.value, style = uiTextStyle(14, FontWeight.SemiBold, palette.ink0))
    }
}

@Composable
private fun placeTexts(preview: LinkPreview): List<PlaceText> = buildList {
    preview.readingPercent?.let {
        add(
            PlaceText(
                stringResource(R.string.book_detail_link_reading),
                stringResource(R.string.book_detail_link_reading_value, it),
            ),
        )
    }
    preview.mapped?.let {
        add(
            PlaceText(
                stringResource(R.string.book_detail_link_mapped),
                stringResource(R.string.book_detail_link_mapped_value, PlaybackTimeFormat.hoursMinutes(it.seconds)),
                dashed = true,
            ),
        )
    }
    preview.listened?.let {
        add(PlaceText(stringResource(R.string.book_detail_link_listened), PlaybackTimeFormat.hoursMinutes(it.seconds)))
    }
}

@Composable
private fun ebookLabelText(label: EbookLabel): String = when (label) {
    is EbookLabel.Chapters -> pluralStringResource(R.plurals.book_detail_link_ebook_chapters, label.count, label.count)
    EbookLabel.PercentOfText -> stringResource(R.string.book_detail_link_ebook_percent)
}

@Composable
private fun audioLabelText(label: AudioLabel): String {
    val length = PlaybackTimeFormat.hoursMinutes(label.seconds)
    return when (label) {
        is AudioLabel.OneFile -> stringResource(R.string.book_detail_link_audio_one, length)
        is AudioLabel.Files -> stringResource(R.string.book_detail_link_audio_files, label.count, length)
        is AudioLabel.Narration -> stringResource(R.string.book_detail_link_audio_narration, label.name, length)
    }
}
