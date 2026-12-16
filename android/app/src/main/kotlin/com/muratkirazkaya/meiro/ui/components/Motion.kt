package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The mock's motion (`docs/android/mock/index.html`): every duration and curve here is copied from its CSS, so a change
 * there is a change here. `ease` is CSS's default curve (`transition:.2s` with no curve).
 */
object Motion {
    /** `cubic-bezier(.2,0,0,1)`: the sheets, the full player and the page slide. */
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** CSS `ease`: `.scrim`, `.snack` and `.sw::after` name a time only. */
    val CssEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

    const val SHEET_MS = 280     // .sheet transform .28s
    const val SCRIM_MS = 200     // .scrim opacity .2s
    const val PLAYER_MS = 320    // .np transform .32s
    const val SNACK_MS = 200     // .snack .2s
    const val SWITCH_MS = 150    // .sw::after .15s
    const val PAGE_MS = 300      // navSlide (the mock's page slide)
    const val PAGE_FADE_IN_MS = 150
    const val PAGE_FADE_OUT_MS = 200
    const val TAB_SWIPE_MS = 200 // tabSlide (the mock's tab swipe)

    /** A closed sheet sits at translateY(105%). */
    const val SHEET_CLOSED = 1.05f

    /** What a let go settles with: critically damped, stiffness 500, started with the speed the finger had (no overshoot from rest). */
    const val SETTLE_DAMPING = 1f
    const val SETTLE_STIFFNESS = 500f

    /** The settle spring; [threshold] is how close to its target (in the animated value's own unit) it counts as there. */
    fun settleSpec(threshold: Float = 0.5f): SpringSpec<Float> = spring(SETTLE_DAMPING, SETTLE_STIFFNESS, threshold)

    fun <T> sheetSpec(): FiniteAnimationSpec<T> = tween(SHEET_MS, easing = Standard)
    fun <T> scrimSpec(): FiniteAnimationSpec<T> = tween(SCRIM_MS, easing = CssEase)
    fun <T> playerSpec(): FiniteAnimationSpec<T> = tween(PLAYER_MS, easing = Standard)
    fun <T> snackSpec(): FiniteAnimationSpec<T> = tween(SNACK_MS, easing = CssEase)
    fun <T> switchSpec(): FiniteAnimationSpec<T> = tween(SWITCH_MS, easing = CssEase)
    fun <T> pageSpec(): FiniteAnimationSpec<T> = tween(PAGE_MS, easing = Standard)

    // The page slide: the new page comes in from the right with a short fade; the one under it moves a quarter of the
    // width to the left and fades; Back runs it the other way. Switching the bottom bar's tabs does not animate (the
    // mock's 'tab' action re-renders at once).
    val pageEnter: EnterTransition = slideInHorizontally(pageSpec()) { it } + fadeIn(tween(PAGE_FADE_IN_MS, easing = androidx.compose.animation.core.LinearEasing))
    val pageExit: ExitTransition = slideOutHorizontally(pageSpec()) { -it / 4 } + fadeOut(tween(PAGE_FADE_OUT_MS, easing = androidx.compose.animation.core.LinearEasing))
    val pagePopEnter: EnterTransition = slideInHorizontally(pageSpec()) { -it / 4 } + fadeIn(tween(PAGE_FADE_IN_MS, easing = androidx.compose.animation.core.LinearEasing))
    val pagePopExit: ExitTransition = slideOutHorizontally(pageSpec()) { it } + fadeOut(tween(PAGE_FADE_OUT_MS, easing = androidx.compose.animation.core.LinearEasing))

    // The tab swipe (the mock's tabSlide): [dir] 1 is the next tab, which comes in from the right while the old one goes
    // out to the left; -1 the other way. 200 ms, the standard curve.
    // Settled with the same spring as every let go (the tab starts off screen, so there is no speed to carry in).
    private val tabSwipeSpec = spring(SETTLE_DAMPING, SETTLE_STIFFNESS, androidx.compose.ui.unit.IntOffset(1, 1))
    fun tabSwipeEnter(dir: Int): EnterTransition = slideInHorizontally(tabSwipeSpec) { dir * it }
    fun tabSwipeExit(dir: Int): ExitTransition = slideOutHorizontally(tabSwipeSpec) { -dir * it }
}

/**
 * How far a sheet and its scrim have come, 0 (closed) to 1 (open), and how far a finger has pulled the sheet down
 * ([drag], px, see [sheetDrag]) out of the sheet's [height]. Read in the draw phase only, so a slide does not recompose.
 */
class SheetProgress(val scrim: Animatable<Float, *>, val sheet: Animatable<Float, *>) {
    var drag by mutableFloatStateOf(0f)
    var height by mutableFloatStateOf(0f)
    /** The slide back up after a short pull; a new pull stops it. */
    internal var settling: Job? = null
    /** The current touch scrolled the sheet's list, so the list's leftover pull is not the sheet's (see [sheetDrag]). */
    internal var listMoved = false

    /** The scrim's share left by the pull: 1 at rest, 0 with the sheet pulled its whole height down. */
    val dragKeep: Float get() = if (height > 0f) (1f - drag / height).coerceIn(0f, 1f) else 1f
}

/**
 * A finger raising a sheet that is not open yet (a swipe up on the full player brings up the lyrics): how far up it is,
 * 0 (closed) to 1 (open), and whether a finger holds it. [SheetPresence] follows it while [active], and goes on from
 * wherever it was left when the finger lets go.
 */
class SheetPull {
    var share by mutableFloatStateOf(0f)
    var active by androidx.compose.runtime.mutableStateOf(false)
}

/** Null where a sheet is drawn on its own (the element comparison, previews): settled, open. */
val LocalSheetProgress = compositionLocalOf<SheetProgress?> { null }

/**
 * Keeps [content] for [value] drawn while the sheet slides in and, once [value] is null, while it slides out again
 * (a closing sheet must still be there to be seen). [content] gets the last non-null value. The sheet and the scrim
 * read their progress from [LocalSheetProgress]; touches are swallowed while it is closing.
 */
@Composable
fun <T : Any> SheetPresence(value: T?, pull: SheetPull? = null, pullValue: T? = null, content: @Composable (T) -> Unit) {
    val holder = remember { arrayOfNulls<Any>(1) }
    val pulling = pull?.active == true && pullValue != null
    @Suppress("UNCHECKED_CAST")
    if (value != null) holder[0] = value else if (pulling) holder[0] = pullValue
    val progress = remember { SheetProgress(Animatable(0f), Animatable(0f)) }
    val open = value != null
    // A finger raising the sheet: it follows, scrim and all.
    LaunchedEffect(pulling) {
        if (pulling) androidx.compose.runtime.snapshotFlow { pull!!.share }.collect { s ->
            progress.drag = 0f
            progress.scrim.snapTo(s); progress.sheet.snapTo(s)
        }
    }
    LaunchedEffect(open, pulling) {
        if (pulling) return@LaunchedEffect
        // A sheet closed by a pull goes on from where the finger left it; one that opens starts with no pull.
        if (open) { progress.settling?.cancel(); progress.drag = 0f }
        val target = if (open) 1f else 0f
        launch { progress.scrim.animateTo(target, Motion.scrimSpec()) }
        progress.sheet.animateTo(target, Motion.sheetSpec())
    }
    val visible by remember(open, pulling) { derivedStateOf { open || pulling || progress.sheet.value > 0f || progress.scrim.value > 0f } }
    @Suppress("UNCHECKED_CAST")
    val shown = holder[0] as T?
    if (shown != null && visible) {
        CompositionLocalProvider(LocalSheetProgress provides progress) {
            Box(
                Modifier.fillMaxSize().pointerInput(open) {
                    if (!open) awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                },
            ) { content(shown) }
        }
    }
}

/** The scrim's fade (`.scrim` opacity .2s), lighter as the sheet is pulled down. */
fun Modifier.sheetScrim(p: SheetProgress?): Modifier = if (p == null) this else graphicsLayer { alpha = p.scrim.value * p.dragKeep }

/** The sheet's slide (`.sheet` translateY(105%) to none in .28s) plus the pull. Put it after the sheet's size modifiers. */
fun Modifier.sheetSlide(p: SheetProgress?): Modifier =
    if (p == null) this else onSizeChanged { p.height = it.height.toFloat() }
        .graphicsLayer { translationY = (1f - p.sheet.value) * Motion.SHEET_CLOSED * size.height + p.drag }

/** Whether [route] is one of the bottom bar's four tabs. */
fun isTabRoute(route: String?): Boolean = Tab.entries.any { it.route == route }

/** What a push (not a tab switch) does to the page it opens and to the page under it; null: a tab switch, no motion. */
fun popEnter(from: String?, to: String?): EnterTransition = if (isTabRoute(from) && isTabRoute(to)) EnterTransition.None else Motion.pagePopEnter
fun popExit(from: String?, to: String?): ExitTransition = if (isTabRoute(from) && isTabRoute(to)) ExitTransition.None else Motion.pagePopExit
fun pushEnter(toRoute: String?): EnterTransition = if (isTabRoute(toRoute)) EnterTransition.None else Motion.pageEnter
fun pushExit(toRoute: String?): ExitTransition = if (isTabRoute(toRoute)) ExitTransition.None else Motion.pageExit

/** A tab swipe in [dir] (0: none) between two tabs slides; anything else is null (the page slide or no motion). */
fun swipeEnter(dir: Int, from: String?, to: String?): EnterTransition? = if (dir != 0 && isTabRoute(from) && isTabRoute(to)) Motion.tabSwipeEnter(dir) else null
fun swipeExit(dir: Int, from: String?, to: String?): ExitTransition? = if (dir != 0 && isTabRoute(from) && isTabRoute(to)) Motion.tabSwipeExit(dir) else null
