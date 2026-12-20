package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.optionValue
import com.omnibus.omnibus.data.requests.RequestListing
import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.requests.RequestGroupKey
import com.omnibus.omnibus.feature.requests.groupLabel
import com.omnibus.omnibus.feature.requests.groupOf
import com.omnibus.omnibus.feature.requests.groupOfState
import com.omnibus.omnibus.feature.requests.itemLine
import com.omnibus.omnibus.feature.requests.list.color
import com.omnibus.omnibus.feature.requests.rememberRequestWording
import com.omnibus.omnibus.data.requests.RequestState
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** One slice of the pie: how many requests the Requests page files under [group]. */
internal data class PieSlice(val group: RequestGroupKey, val count: Long)

/**
 * The pie's slices from the summary, folded into the Requests page's groups, in its order, and without empty ones. Chosen
 * folds into On its way, and Cancelled is in no slice, so a reader with only cancelled requests has none.
 */
internal fun requestsPie(summary: RequestSummary, viewer: RequestViewer): List<PieSlice> {
    val counts = mapOf(
        RequestState.Looking to summary.looking,
        RequestState.Choose to summary.choose,
        RequestState.Chosen to summary.chosen,
        RequestState.OnItsWay to summary.onItsWay,
        RequestState.Ready to summary.ready,
        RequestState.Stuck to summary.stuck,
    )
    return counts.entries
        .groupBy({ groupOfState(it.key, viewer) }, { it.value })
        .map { (group, each) -> PieSlice(group, each.sum()) }
        .filter { it.count > 0 }
        .sortedBy { it.group }
}

/** The slices a legend has room to name, and the ones it doesn't, which the pie's description names instead. */
internal data class LegendSplit(val shown: List<PieSlice>, val dropped: List<PieSlice>)

/** Names every slice in the legend when [room] rows allow it, else the first [room] and leaves the rest to the pie's description. */
internal fun legendSplit(slices: List<PieSlice>, room: Int): LegendSplit = LegendSplit(slices.take(room), slices.drop(room))

/** The newest [limit] of [listings], newest first: the viewer's own for [RequestScope.Mine], every reader's for Everyone. */
internal fun requestsListing(
    listings: List<RequestListing>,
    scope: RequestScope,
    viewer: RequestViewer,
    limit: Int,
): List<RequestListing> =
    listings.filter { scope == RequestScope.Everyone || it.request.userId == viewer.id }.take(limit)

/** How many requests a widget of [size] lists under its counts. */
private fun listRows(size: WidgetSize): Int = if (size.rows > 1) 2 else 0

/**
 * Requests: a pie of request counts with the total in the middle. From 2×1 the header names the scope, and from 2×2 the
 * newest requests are listed, with Request a book for a reader who can start one.
 */
@Composable
internal fun RequestsWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    viewer: RequestViewer,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    WidgetFrame(
        kind = WidgetKind.Requests,
        size = item.size,
        state = state.map { it as WidgetData.Requests },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_requests_empty, intents.onOpenRequests),
        isEmpty = { requestsPie(it.summary, viewer).isEmpty() },
    ) { data -> RequestsContent(item, data, viewer, intents) }
}

@Composable
private fun RequestsContent(item: HomeItem, data: WidgetData.Requests, viewer: RequestViewer, intents: HomeIntents) {
    val size = item.size
    val scope = RequestScope.fromWire(item.optionValue())
    val slices = remember(data, viewer) { requestsPie(data.summary, viewer) }
    val split = legendSplit(slices, if (size == WidgetSize.OneByOne) 0 else LEGEND_ROWS)
    if (size == WidgetSize.OneByOne) {
        Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenRequests).padding(Spacing.md)) {
            Pie(slices, split.dropped, Modifier.fillMaxSize().aspectRatio(1f).align(Alignment.Center))
        }
        return
    }
    Column(Modifier.fillMaxSize().clipToBounds().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WidgetHeader(
            kind = WidgetKind.Requests,
            onClick = intents.onOpenRequests,
            trailing = stringResource(if (scope == RequestScope.Mine) R.string.home_requests_scope_mine else R.string.home_requests_scope_everyone),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Pie(slices, split.dropped, Modifier.size(if (size.rows > 1) 64.dp else 60.dp))
            Legend(split.shown)
        }
        if (size.rows > 1) RequestList(item, data, viewer, scope, intents)
    }
}

@Composable
private fun Pie(slices: List<PieSlice>, notInLegend: List<PieSlice>, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    val total = slices.sumOf { it.count }
    val colors = slices.map { it.group.tone.color(palette) }
    // One node for the pie: the widget's name, the total, and every group the legend has no room for.
    val description = (
        listOf(stringResource(R.string.home_widget_requests), total.toString()) +
            notInLegend.map { "${groupLabel(it.group, wording)} ${it.count}" }
        ).joinToString(", ")
    Box(modifier.clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 9.dp.toPx()
            val inset = stroke / 2
            val gap = if (slices.size > 1) GAP_DEGREES else 0f
            var start = -90f
            slices.forEachIndexed { index, slice ->
                val sweep = 360f * slice.count / total
                drawArc(
                    color = colors[index],
                    startAngle = start + gap / 2,
                    sweepAngle = (sweep - gap).coerceAtLeast(0.1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Butt),
                )
                start += sweep
            }
        }
        Text(total.toString(), style = uiTextStyle(18, FontWeight.SemiBold, palette.ink0))
    }
}

private const val GAP_DEGREES = 3f

@Composable
private fun Legend(slices: List<PieSlice>) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        slices.forEach { slice ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(slice.group.tone.color(palette)))
                Text(
                    text = "${groupLabel(slice.group, wording)} ${slice.count}",
                    style = uiTextStyle(11.5.sp, FontWeight.Normal, palette.ink2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val LEGEND_ROWS = 3

@Composable
private fun RequestList(item: HomeItem, data: WidgetData.Requests, viewer: RequestViewer, scope: RequestScope, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    val rows = remember(data, viewer, scope) { requestsListing(data.listings, scope, viewer, listRows(item.size)) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEach { listing ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { intents.onOpenRequest(listing.book.uuid) }
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = listing.book.displayTitle,
                    style = uiTextStyle(12.5.sp, FontWeight.Medium, palette.ink0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = itemLine(listing, groupOf(listing.request, viewer), wording),
                    style = uiTextStyle(11, FontWeight.Normal, palette.ink3),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (viewer.canStart) RequestButton(intents.onAddRequest)
}

@Composable
private fun RequestButton(onClick: () -> Unit) {
    val palette = OmnibusTheme.palette
    // The touch target is 48dp tall while the pill stays as drawn.
    Box(Modifier.minimumInteractiveComponentSize().clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.clip(CircleShape).background(palette.accent).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(
                text = stringResource(R.string.requests_list_add),
                style = uiTextStyle(12, FontWeight.SemiBold, palette.accentInk),
                maxLines = 1,
            )
        }
    }
}
