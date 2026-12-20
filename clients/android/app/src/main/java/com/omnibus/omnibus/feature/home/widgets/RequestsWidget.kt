package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.omnibus.omnibus.feature.requests.RequestWording
import com.omnibus.omnibus.feature.requests.downloadPercent
import com.omnibus.omnibus.feature.requests.groupOfState
import com.omnibus.omnibus.feature.requests.list.color
import com.omnibus.omnibus.feature.requests.rememberRequestWording
import com.omnibus.omnibus.data.requests.RequestState
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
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

/** The newest [limit] of [listings], newest first: the viewer's own for [RequestScope.Mine], every reader's for Everyone. */
internal fun requestsListing(
    listings: List<RequestListing>,
    scope: RequestScope,
    viewer: RequestViewer,
    limit: Int,
): List<RequestListing> =
    listings.filter { scope == RequestScope.Everyone || it.request.userId == viewer.id }.take(limit)

/** How many requests a widget of [size] lists: one beside the pie at 3×1, two under it at 2×2 and up. */
private fun listRows(size: WidgetSize): Int = when {
    size.rows > 1 -> 2
    size == WidgetSize.ThreeByOne -> 1
    else -> 0
}

/** Where a listed request stands: the word for its group, with the download's percent while it runs, or the pick it waits on. */
internal fun requestStatus(listing: RequestListing, viewer: RequestViewer, wording: RequestWording): String {
    val request = listing.request
    return when (val group = groupOf(request, viewer)) {
        RequestGroupKey.NeedsYou -> wording.chooseAVersion.replaceFirstChar { it.uppercase() }
        RequestGroupKey.OnItsWay -> downloadPercent(request)?.let { "${groupLabel(group, wording)} · $it%" } ?: groupLabel(group, wording)
        else -> groupLabel(group, wording)
    }
}

/**
 * Requests: a pie of request counts with the total in the middle, from 2×1 beside a key naming each group and the scope
 * at the top right, at 3×1 with the newest request, and from 2×2 over a list of the newest and a Request a book button.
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
    val label = stringResource(if (scope == RequestScope.Mine) R.string.home_requests_scope_mine else R.string.home_requests_scope_everyone)
    Column(
        Modifier.fillMaxSize().clipToBounds().clickable(role = Role.Button, onClick = intents.onOpenRequests).padding(WidgetPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WidgetHeader(WidgetKind.Requests, onClick = null, label = label.takeIf { size != WidgetSize.OneByOne })
        when (size) {
            WidgetSize.OneByOne -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pie(slices, PieSmall, namesWidget = true, notInLegend = slices)
                Key(slices)
            }

            WidgetSize.TwoByOne -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Pie(slices, PieSmall, namesWidget = false)
                Legend(slices, columns = 2)
            }

            WidgetSize.ThreeByOne -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Pie(slices, PieSmall, namesWidget = false)
                Legend(slices, columns = 2)
                Spacer(Modifier.weight(1f))
                requestsListing(data.listings, scope, viewer, 1).firstOrNull()?.let { NewestRequest(it, viewer) }
            }

            WidgetSize.TwoByTwo, WidgetSize.ThreeByTwo -> {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                    Pie(slices, PieLarge, namesWidget = false)
                    Legend(slices, columns = if (size == WidgetSize.ThreeByTwo) 2 else 1)
                }
                RequestList(data, viewer, scope, intents, size)
            }
        }
    }
}

private val PieSmall = 62.dp
private val PieLarge = 80.dp

@Composable
private fun Pie(slices: List<PieSlice>, size: Dp, namesWidget: Boolean, modifier: Modifier = Modifier, notInLegend: List<PieSlice> = emptyList()) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    val total = slices.sumOf { it.count }
    val colors = slices.map { it.group.tone.color(palette) }
    // One node for the pie: the total, led by the widget's name where no header says it, then every group a key without words leaves out.
    val name = stringResource(R.string.home_widget_requests)
    val description = (
        listOfNotNull(name.takeIf { namesWidget }, total.toString()) +
            notInLegend.map { "${groupLabel(it.group, wording)} ${it.count}" }
        ).joinToString(", ")
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.toPx() * PIE_STROKE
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
                    size = Size(this.size.width - stroke, this.size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Butt),
                )
                start += sweep
            }
        }
        Text(total.toString(), style = displayTextStyle(if (size == PieLarge) 26 else 20, palette.ink0, FontWeight.SemiBold))
    }
}

private const val GAP_DEGREES = 3f
private const val PIE_STROKE = 0.14f

/** The groups named, "2 on its way", in [columns] columns filled top to bottom, so a long list reads down before it reads across. */
@Composable
private fun Legend(slices: List<PieSlice>, columns: Int) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    val perColumn = (slices.size + columns - 1) / columns.coerceAtLeast(1)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        slices.chunked(perColumn.coerceAtLeast(1)).forEach { column ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                column.forEach { slice ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(slice.group.tone.color(palette)))
                        Text(
                            text = "${slice.count} ${groupLabel(slice.group, wording).lowercase()}",
                            style = uiTextStyle(10.5.sp, FontWeight.Normal, palette.ink1),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/** The 1×1's key: a dot and a count for each group, with no words, since the pie's description names them. */
@Composable
private fun Key(slices: List<PieSlice>) {
    val palette = OmnibusTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        slices.forEach { slice ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(slice.group.tone.color(palette)))
                Text(slice.count.toString(), style = monoTextStyle(9.5.sp, palette.ink1), maxLines = 1)
            }
        }
    }
}

/** The newest request beside the pie at 3×1: a rule, its title, where it stands and, while it downloads, a progress bar. */
@Composable
private fun NewestRequest(listing: RequestListing, viewer: RequestViewer) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    val percent = downloadPercent(listing.request)
    Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Box(Modifier.fillMaxHeight().width(1.dp).background(palette.line))
        Column(Modifier.width(NewestWidth), verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            Text(listing.book.displayTitle, style = uiTextStyle(12, FontWeight.SemiBold, palette.ink0), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(requestStatus(listing, viewer, wording), style = uiTextStyle(10.5.sp, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (percent != null) {
                Box(Modifier.padding(top = 4.dp).width(86.dp).height(4.dp).clip(CircleShape).background(palette.bg3)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(percent / 100f).background(palette.accent))
                }
            }
        }
    }
}

private val NewestWidth = 96.dp

@Composable
private fun ColumnScope.RequestList(data: WidgetData.Requests, viewer: RequestViewer, scope: RequestScope, intents: HomeIntents, size: WidgetSize) {
    val palette = OmnibusTheme.palette
    val wording = rememberRequestWording()
    val rows = remember(data, viewer, scope) { requestsListing(data.listings, scope, viewer, listRows(size)) }
    Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { listing ->
            val needsPick = groupOf(listing.request, viewer) == RequestGroupKey.NeedsYou
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { intents.onOpenRequest(listing.book.uuid) },
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = listing.book.displayTitle,
                    style = uiTextStyle(12, FontWeight.SemiBold, palette.ink0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = requestStatus(listing, viewer, wording),
                    style = uiTextStyle(11, FontWeight.Normal, if (needsPick) palette.accent else palette.ink2),
                    maxLines = 1,
                )
            }
        }
    }
    Spacer(Modifier.weight(1f))
    if (viewer.canStart) RequestButton(intents.onAddRequest)
}

/** The full-width outlined pill that starts a request. */
@Composable
private fun RequestButton(onClick: () -> Unit) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(CircleShape)
            .border(1.dp, palette.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_reader_plus), contentDescription = null, tint = palette.ink1, modifier = Modifier.size(14.dp))
        Text(stringResource(R.string.requests_list_add), style = uiTextStyle(12, FontWeight.Medium, palette.ink1), maxLines = 1)
    }
}
