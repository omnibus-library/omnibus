package com.omnibus.omnibus.feature.home.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.feature.home.HomeArrangement
import com.omnibus.omnibus.feature.home.HeroCardHeight
import com.omnibus.omnibus.feature.home.boxOf
import com.omnibus.omnibus.feature.home.cells
import com.omnibus.omnibus.feature.home.contentHeight
import com.omnibus.omnibus.feature.home.gapBoxes
import com.omnibus.omnibus.feature.home.isHero
import com.omnibus.omnibus.feature.home.widgets.WidgetCardRadius
import com.omnibus.omnibus.feature.home.widgets.title
import com.omnibus.omnibus.feature.home.widgets.widgetTag
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import kotlin.math.roundToInt

/** A widget picked up by a long press: [topLeft] is where its box is drawn, in pixels from the grid's corner. */
internal data class Lifted(val item: HomeItem, val topLeft: Offset)

/**
 * What edit mode adds to the grid: an outline and a − badge on each widget, a tap that opens its size sheet and a long
 * press that lifts it. Nothing moves or rotates, as on the Pixel launcher, and nothing reflows while a widget is held.
 */
internal class GridEditing(
    val onTap: (HomeItem) -> Unit,
    val onRemove: (HomeItem) -> Unit,
    val lifted: Lifted?,
    /** Where the lifted widget lands if it is let go, or null when it lands nowhere. */
    val target: Placement?,
    val onLift: (HomeItem, topLeft: Offset) -> Unit,
    val onLiftMove: (delta: Offset) -> Unit,
    /** Lets go of the lifted widget, which moves it onto [target] when there is one. */
    val onDrop: () -> Unit,
    /** Puts the lifted widget back, as when the system takes the gesture away. Nothing moves. */
    val onCancelLift: () -> Unit,
    /** The cell a widget moves to when a reader who can't drag asks for it earlier or [later], or null when there is none. */
    val moveTarget: (HomeItem, later: Boolean) -> Placement?,
    /** Moves a widget onto [Placement]'s cells. */
    val onMoveTo: (Placement) -> Unit,
    /** The widget whose size sheet is open, which keeps an accent outline while the sheet covers the rest. */
    val sized: WidgetKind? = null,
    /** Whether the hero is showing its card, which its outline wraps; a hero still loading or empty fills its whole cell. */
    val heroCardShown: (HomeItem) -> Boolean = { true },
)

/** The test tag of a widget's − badge, by kind. */
internal fun badgeTag(item: HomeItem): String = "home-badge-${item.kind.key}"

/**
 * Home's widgets laid out as [arrangement] says: one run of square cells, or pages side by side with the leading
 * pages stacked down the leading half and the trailing pages down the trailing half. It is as tall as its content and
 * holds no scroll of its own, so the caller scrolls it and both halves move together.
 *
 * @param editing Set in edit mode. [HomeItem]s that [isEditable] says no to, such as the empty + slot, get no chrome.
 * @param content Draws one widget. The grid gives it exactly the size of its cells.
 */
@Composable
internal fun HomeGrid(
    arrangement: HomeArrangement,
    modifier: Modifier = Modifier,
    editing: GridEditing? = null,
    isEditable: (HomeItem) -> Boolean = { true },
    content: @Composable (HomeItem) -> Unit,
) {
    val cells = remember(arrangement) { arrangement.cells() }
    val height = remember(arrangement) { arrangement.contentHeight() }
    val palette = OmnibusTheme.palette
    val slotFill = palette.ink0.copy(alpha = 0.04f)
    val slotDashes = palette.ink0.copy(alpha = 0.35f)
    val lifted = editing?.lifted
    val landing = remember(arrangement, editing?.target) {
        editing?.target?.let { target -> arrangement.boxOf(target)?.let { box -> target to box } }
    }
    // Edit mode shows every run of empty cells as a dashed slot, and the cells the lifted widget would take as a stronger one.
    val gaps = remember(arrangement, lifted?.item, editing?.target) {
        if (editing == null) emptyList() else arrangement.gapBoxes(lifted?.item, editing.target)
    }
    val targetDashes = palette.ink0.copy(alpha = 0.8f)
    Layout(
        content = {
            cells.forEach { cell ->
                key(cell.item) {
                    // The widget is drawn from one place whether or not it is being edited, so toggling edit mode keeps its state.
                    val chrome = editing?.takeIf { isEditable(cell.item) }
                    // In edit mode a screen reader meets one node per widget, which changes its size, not the widget's own.
                    val semantics = when (chrome) {
                        null -> Modifier
                        else -> Modifier.editSemantics(cell.item, chrome)
                    }
                    Box {
                        Box(semantics.fillMaxSize()) { content(cell.item) }
                        if (chrome != null) EditChrome(cell.item, with(LocalDensity.current) { Offset(cell.left.toPx(), cell.top.toPx()) }, chrome)
                    }
                }
            }
        },
        modifier = modifier.drawBehind {
            // Decoration only: no semantics node, and nothing here takes a touch.
            gaps.forEach { box ->
                drawSlot(Offset(box.left.toPx(), box.top.toPx()), Size(box.width.toPx(), box.height.toPx()), CornerRadius(WidgetCardRadius.toPx()), slotFill, slotDashes, 1.5.dp.toPx())
            }
            // Where the lifted widget will land if it is let go.
            val (target, box) = landing ?: return@drawBehind
            val hero = target.item.isHero() && editing?.heroCardShown?.invoke(target.item) == true
            val radius = CornerRadius((if (hero) Radius.lg else WidgetCardRadius).toPx())
            val slotSize = Size(box.width.toPx(), (if (hero) HeroCardHeight else box.height).toPx())
            drawSlot(Offset(box.left.toPx(), box.top.toPx()), slotSize, radius, slotFill, targetDashes, 2.dp.toPx())
        },
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { index, measurable ->
            val cell = cells[index]
            measurable.measure(Constraints.fixed(cell.width.roundToPx(), cell.height.roundToPx()))
        }
        layout(constraints.maxWidth, height.roundToPx()) {
            placeables.forEachIndexed { index, placeable ->
                val cell = cells[index]
                if (cell.item == lifted?.item) {
                    placeable.place(IntOffset(lifted.topLeft.x.roundToInt(), lifted.topLeft.y.roundToInt()), zIndex = 1f)
                } else {
                    placeable.place(cell.left.roundToPx(), cell.top.roundToPx())
                }
            }
        }
    }
}

/** A dashed slot: a faint fill under a dashed outline [strokeWidth] wide, which is the Drop Slot look the gaps and the target share. */
private fun DrawScope.drawSlot(topLeft: Offset, size: Size, radius: CornerRadius, fill: Color, dashes: Color, strokeWidth: Float) {
    drawRoundRect(color = fill, topLeft = topLeft, size = size, cornerRadius = radius)
    drawRoundRect(
        color = dashes,
        topLeft = topLeft,
        size = size,
        cornerRadius = radius,
        style = Stroke(strokeWidth, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
    )
}

/**
 * Replaces what a screen reader finds in a widget with one node: the widget's name, a click that opens its size sheet and,
 * where an empty cell before or after the widget fits it, an action that moves it there. It keeps the widget's test tag.
 */
@Composable
private fun Modifier.editSemantics(item: HomeItem, editing: GridEditing): Modifier {
    val name = stringResource(item.kind.title())
    val change = stringResource(R.string.home_edit_change_size)
    val earlier = stringResource(R.string.home_edit_move_earlier)
    val later = stringResource(R.string.home_edit_move_later)
    return clearAndSetSemantics {
        testTag = widgetTag(item.kind)
        contentDescription = name
        onClick(label = change) {
            editing.onTap(item)
            true
        }
        customActions = listOfNotNull(
            CustomAccessibilityAction(earlier) {
                editing.moveTarget(item, false)?.let(editing.onMoveTo)
                true
            }.takeIf { editing.moveTarget(item, false) != null },
            CustomAccessibilityAction(later) {
                editing.moveTarget(item, true)?.let(editing.onMoveTo)
                true
            }.takeIf { editing.moveTarget(item, true) != null },
        )
    }
}

@Composable
private fun EditChrome(item: HomeItem, topLeft: Offset, grid: GridEditing) {
    // The gesture coroutines outlive a recomposition, so they read the latest callbacks rather than the ones they started with.
    val editing by rememberUpdatedState(grid)
    val cellTopLeft by rememberUpdatedState(topLeft)
    val palette = OmnibusTheme.palette
    // The hero's outline wraps its card, not the dots under it, but only once it has a card to wrap.
    val hero = item.isHero() && editing.heroCardShown(item)
    val corners = RoundedCornerShape(if (hero) Radius.lg else WidgetCardRadius)
    val isLifted = editing.lifted?.item == item
    val isSized = editing.sized == item.kind
    val outline = if (isSized) palette.accent else palette.ink0.copy(alpha = 0.45f)
    val name = stringResource(item.kind.title())
    val removeLabel = stringResource(R.string.home_edit_remove, name)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                if (isLifted) {
                    scaleX = LIFT_SCALE
                    scaleY = LIFT_SCALE
                    shadowElevation = 12.dp.toPx()
                    shape = corners
                    clip = false
                }
            },
    ) {
        // A surface over the whole cell, so a tap opens its sizes instead of the widget's own action.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(item) { detectTapGestures(onTap = { editing.onTap(item) }) }
                .pointerInput(item) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { editing.onLift(item, cellTopLeft) },
                        onDrag = { change, amount ->
                            change.consume()
                            editing.onLiftMove(amount)
                        },
                        onDragEnd = editing.onDrop,
                        onDragCancel = editing.onCancelLift,
                    )
                },
        )
        Box((if (hero) Modifier.fillMaxWidth().height(HeroCardHeight) else Modifier.fillMaxSize()).border(if (isSized) 2.dp else 1.5.dp, outline, corners))
        if (!isLifted) {
            // A 48dp target at the widget's top left, inside its bounds where a finger can reach it, under the disc that is
            // drawn over the corner.
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(BadgeTouchSize)
                    .clickable(role = Role.Button) { editing.onRemove(item) }
                    .semantics { contentDescription = removeLabel }
                    .testTag(badgeTag(item)),
            ) {
                // A bg3 disc inside a bg0 ring, so it reads on the widget and on the page.
                Box(
                    Modifier
                        .offset(BadgeOffset, BadgeOffset)
                        .size(BadgeSize)
                        .background(palette.bg0, CircleShape)
                        .padding(BadgeRing)
                        .background(palette.bg3, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(width = 10.dp, height = 2.dp).background(palette.ink0, CircleShape))
                }
            }
        }
    }
}

/** The − badge: a 22dp disc whose top left sits 7dp outside the widget's, with a 48dp target inside the widget. */
private val BadgeSize = 22.dp
private val BadgeRing = 2.dp
private val BadgeOffset = (-7).dp
private val BadgeTouchSize = 48.dp

private const val LIFT_SCALE = 1.04f
