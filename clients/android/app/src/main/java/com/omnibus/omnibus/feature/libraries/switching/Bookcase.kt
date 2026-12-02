package com.omnibus.omnibus.feature.libraries.switching

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.feature.libraries.LibraryMonogram
import com.omnibus.omnibus.feature.libraries.Monogram
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import kotlin.time.Duration
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** One library's spine: its monogram and its height, fixed per library (see [SpineHeights]). */
data class BookcaseSpine(val libraryId: String, val monogram: Monogram, val height: Dp)

/** What the bookcase is doing: resting, or lifting one library's spine off and another's on. */
sealed interface BookcaseTransition {

    /** Nothing is moving; the raised spine stays raised. */
    data object Still : BookcaseTransition

    /** The current spine settles, then the new spine lifts. */
    data class Lift(val fromId: String, val toId: String) : BookcaseTransition

    // #371
    /** [libraryId]'s spine, just added, drops onto its slot from above. The raised spine stays raised. */
    data class DropIn(val libraryId: String) : BookcaseTransition

    // #374
    /** [libraryId]'s spine, being removed, fades off its shelf; then the spines after it on this shelf slide into its place. */
    data class FadeOut(val libraryId: String) : BookcaseTransition
}

// #371
/** How long a new library's spine takes to drop onto the shelf: half the lift. */
internal val BOOKCASE_DROP_IN: Duration = BookcaseGeometry.LIFT / 2

// #374
/** How long a removed spine takes to fade, then the gap to close: half the lift, a quarter each. */
internal val BOOKCASE_FADE_OUT: Duration = BookcaseGeometry.LIFT / 2

/**
 * The bookcase's content: every library's spine in list order, the raised library, and the transition.
 *
 * @property raisedLibraryId The library whose spine is raised when resting; during a lift, the target.
 */
data class BookcaseState(
    val spines: List<BookcaseSpine>,
    val raisedLibraryId: String?,
    val transition: BookcaseTransition,
)

/** Forces the reduced-motion path on or off in tests. Null reads the system's remove-animations setting. */
internal val LocalRemoveAnimations = staticCompositionLocalOf<Boolean?> { null }

/** Whether the system's remove-animations setting is on: the animator duration scale is zero. */
@Composable
internal fun removeAnimations(): Boolean = LocalRemoveAnimations.current
    ?: (Settings.Global.getFloat(LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f)

/** Test tag of one spine. It exists for tests only: the bookcase is decorative and has no semantics for TalkBack. */
internal fun bookcaseSpineTag(libraryId: String): String = "bookcase-spine-$libraryId"

/** The shelf's height: the tallest spine (112 dp) plus its raise (16 dp), over the plank (6 dp). */
private val SHELF_HEIGHT: Dp = 134.dp

private val PLANK_HEIGHT: Dp = 6.dp

private val MONOGRAM_SIZE: Dp = 24.dp

/**
 * The shelf of spines (#369): one spine per library, raised in accent when it is the active one. A lift settles the
 * raised spine, then raises the new one, in [BookcaseGeometry.LIFT]. Under remove-animations the lift is one step.
 * A fade-out fades the removed spine, then closes its gap on its shelf, in [BOOKCASE_FADE_OUT]; one step under
 * remove-animations (#374).
 *
 * Decorative: it has no text and no focus for TalkBack.
 */
@Composable
fun Bookcase(state: BookcaseState, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val instant = removeAnimations()
    val raises = remember { SpineRaises() }
    val drops = remember { SpineDrops() }
    val fades = remember { SpineFades() } // #374
    val shifts = remember { SpineShifts() } // #374

    LaunchedEffect(state, instant) {
        // Any transition other than a drop lands a drop that was cut short, so no spine is left in the air.
        val dropping = (state.transition as? BookcaseTransition.DropIn)?.libraryId
        state.spines.forEach { spine ->
            if (spine.libraryId != dropping) drops.of(spine.libraryId).snapTo(1f)
        }
        // #374: a fade-out's fade and shift end where they should; any other transition puts them back in place.
        if (state.transition !is BookcaseTransition.FadeOut) {
            state.spines.forEach { spine ->
                fades.of(spine.libraryId).snapTo(1f)
                shifts.of(spine.libraryId).snapTo(0f)
            }
        }
        when (val transition = state.transition) {
            BookcaseTransition.Still -> state.spines.forEach { spine ->
                raises.of(spine.libraryId).snapTo(if (spine.libraryId == state.raisedLibraryId) 1f else 0f)
            }
            is BookcaseTransition.Lift -> {
                val settle = raises.of(transition.fromId)
                val rise = raises.of(transition.toId)
                if (instant) {
                    settle.snapTo(0f)
                    rise.snapTo(1f)
                } else {
                    val half = (BookcaseGeometry.LIFT / 2).inWholeMilliseconds.toInt()
                    settle.animateTo(0f, tween(half))
                    rise.animateTo(1f, tween(half))
                }
            }
            is BookcaseTransition.DropIn -> {
                state.spines.forEach { spine ->
                    raises.of(spine.libraryId).snapTo(if (spine.libraryId == state.raisedLibraryId) 1f else 0f)
                }
                val drop = drops.of(transition.libraryId, 0f)
                drop.snapTo(0f)
                if (instant) {
                    drop.snapTo(1f)
                } else {
                    drop.animateTo(1f, tween(BOOKCASE_DROP_IN.inWholeMilliseconds.toInt()))
                }
            }
            // #374
            is BookcaseTransition.FadeOut -> {
                state.spines.forEach { spine ->
                    raises.of(spine.libraryId).snapTo(if (spine.libraryId == state.raisedLibraryId) 1f else 0f)
                }
                val index = state.spines.indexOfFirst { it.libraryId == transition.libraryId }
                // Only this shelf's spines are here (BookcaseViewport splits shelves); a shelf without the spine does nothing.
                val after = if (index < 0) emptyList() else state.spines.drop(index + 1)
                val fade = fades.of(transition.libraryId)
                if (instant) {
                    fade.snapTo(0f)
                    after.forEach { shifts.of(it.libraryId).snapTo(1f) }
                } else {
                    val quarter = (BOOKCASE_FADE_OUT / 2).inWholeMilliseconds.toInt()
                    if (index >= 0) fade.animateTo(0f, tween(quarter))
                    coroutineScope {
                        after.forEach { spine -> launch { shifts.of(spine.libraryId).animateTo(1f, tween(quarter)) } }
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier.widthIn(max = BookcaseGeometry.SHELF_MAX_WIDTH).fillMaxWidth()) {
        val slots = BookcaseGeometry.layout(state.spines.size, maxWidth)
        Box(Modifier.fillMaxWidth().height(SHELF_HEIGHT)) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = BookcaseGeometry.SHELF_MARGIN)
                    .fillMaxWidth()
                    .height(PLANK_HEIGHT)
                    .clip(RoundedCornerShape(3.dp))
                    .background(palette.ink3.copy(alpha = 0.4f)),
            )
            state.spines.forEachIndexed { index, spine ->
                key(spine.libraryId) {
                    val raise = raises.of(spine.libraryId, initialFraction(spine.libraryId, state))
                    val fraction = raise.value
                    val drop = drops.of(spine.libraryId, initialDrop(spine.libraryId, state)).value
                    // #374: read only during a fade-out, so the first frame after the spine leaves the list never draws a stale shift.
                    val fadingOut = state.transition as? BookcaseTransition.FadeOut
                    val shift = if (fadingOut != null) shifts.of(spine.libraryId).value else 0f
                    val fade = if (fadingOut?.libraryId == spine.libraryId) fades.of(spine.libraryId).value else 1f
                    val alpha = drop * fade
                    val placed = Modifier.offset(
                        x = slots[index].x - (BookcaseGeometry.SPINE_WIDTH + BookcaseGeometry.SPINE_GAP) * shift,
                        y = SHELF_HEIGHT - PLANK_HEIGHT - spine.height - BookcaseGeometry.RAISE * fraction -
                            (spine.height + BookcaseGeometry.RAISE) * (1f - drop),
                    )
                    Spine(
                        spine = spine,
                        fraction = fraction,
                        modifier = if (alpha < 1f) placed.graphicsLayer { this.alpha = alpha } else placed,
                    )
                }
            }
        }
    }
}

/** Where a spine starts before any animation: the resting raise, or, mid-lift, the spine that is leaving. */
private fun initialFraction(libraryId: String, state: BookcaseState): Float = when (val transition = state.transition) {
    BookcaseTransition.Still -> if (libraryId == state.raisedLibraryId) 1f else 0f
    is BookcaseTransition.Lift -> if (libraryId == transition.fromId) 1f else 0f
    // #371
    is BookcaseTransition.DropIn -> if (libraryId == state.raisedLibraryId) 1f else 0f
    // #374
    is BookcaseTransition.FadeOut -> if (libraryId == state.raisedLibraryId) 1f else 0f
}

// #371
/** Where a spine's drop starts: above its slot and transparent while it is dropping in, landed otherwise. */
private fun initialDrop(libraryId: String, state: BookcaseState): Float = when (val transition = state.transition) {
    BookcaseTransition.Still, is BookcaseTransition.Lift, is BookcaseTransition.FadeOut -> 1f
    is BookcaseTransition.DropIn -> if (libraryId == transition.libraryId) 0f else 1f
}

/** One spine. [fraction] is how raised it is: 0 on the shelf, 1 fully raised, in accent. */
@Composable
private fun Spine(spine: BookcaseSpine, fraction: Float, modifier: Modifier) {
    val palette = OmnibusTheme.palette
    val shape = RoundedCornerShape(3.dp)
    val raisedFill = palette.accent.copy(alpha = 0.18f).compositeOver(palette.bg0)
    Box(
        modifier
            .size(BookcaseGeometry.SPINE_WIDTH, spine.height)
            .clearAndSetSemantics { this[SemanticsProperties.TestTag] = bookcaseSpineTag(spine.libraryId) }
            .clip(shape)
            .background(lerp(palette.bg2, raisedFill, fraction))
            .border(1.dp, palette.accent.copy(alpha = fraction), shape),
    ) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .width(16.dp)
                .height(2.dp)
                .background(palette.accent.copy(alpha = 0.5f)),
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(3.dp)
                .background(palette.line2),
        )
        CompositionLocalProvider(LocalContentColor provides lerp(palette.ink2, palette.accentText, fraction)) {
            LibraryMonogram(
                monogram = spine.monogram,
                size = MONOGRAM_SIZE,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
            )
        }
    }
}

/** The raise of each spine, kept across recompositions so a lift animates from where the spine is. */
private class SpineRaises {
    private val raises = mutableMapOf<String, Animatable<Float, AnimationVector1D>>()

    fun of(libraryId: String, initial: Float = 0f): Animatable<Float, AnimationVector1D> =
        raises.getOrPut(libraryId) { Animatable(initial) }
}

// #371
/** The drop of each spine, 0 above its slot and 1 landed, kept across recompositions. */
private class SpineDrops {
    private val drops = mutableMapOf<String, Animatable<Float, AnimationVector1D>>()

    fun of(libraryId: String, initial: Float = 1f): Animatable<Float, AnimationVector1D> =
        drops.getOrPut(libraryId) { Animatable(initial) }
}

// #374
/** The fade of each spine, 1 on the shelf and 0 once a removed spine has faded, kept across recompositions. */
private class SpineFades {
    private val fades = mutableMapOf<String, Animatable<Float, AnimationVector1D>>()

    fun of(libraryId: String, initial: Float = 1f): Animatable<Float, AnimationVector1D> =
        fades.getOrPut(libraryId) { Animatable(initial) }
}

// #374
/** The slide of each spine after a removed one, 0 in its slot and 1 one slot to the left, kept across recompositions. */
private class SpineShifts {
    private val shifts = mutableMapOf<String, Animatable<Float, AnimationVector1D>>()

    fun of(libraryId: String, initial: Float = 0f): Animatable<Float, AnimationVector1D> =
        shifts.getOrPut(libraryId) { Animatable(initial) }
}
