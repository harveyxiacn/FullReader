package com.fullreader.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * A finger-following page turner: drag horizontally to peel/slide/cover the page, tap the
 * left/right quarter to advance one page with the same animation as a swipe, or jump here
 * programmatically (TOC, TTS auto-follow, progress slider) and it settles cleanly either way.
 *
 * ## Architecture
 * Everything funnels through one [Animatable] `t` in `-1f..1f`: `0` is "resting on the current
 * page", `+1` is "fully turned to the next page", `-1` is "fully turned to the previous page".
 * The live drag writes into it with [Animatable.snapTo] (no animation, 1:1 with the finger); a
 * release, a tap-zone turn, or an external `currentPage` jump all animate it with
 * [Animatable.animateTo]. Rendering (in [neighborModifierFor]/[baseModifierFor]) reads `t` purely
 * inside `graphicsLayer { }` / `drawWithContent { }` blocks, which Compose can re-run on every
 * frame of the animation *without recomposing* the (expensive) [content] lambda underneath — the
 * only thing allowed to trigger a real recomposition is which page indices are mounted, computed
 * once via `derivedStateOf` off the *sign* of `t` so it only fires on direction changes, not on
 * every pixel of drag.
 *
 * ## The CURL trade-off
 * The task brief allowed drawing the curl's mirrored "back of the page" either by capturing it
 * into a `GraphicsLayer` (`androidx.compose.ui.graphics.layer`) or with `drawWithContent` +
 * `Path` clipping + a canvas transform. This build targets compose-bom 2024.12.01, which resolves
 * to compose-ui **1.7.6** — decompiling that version's `ui` and `ui-graphics` artifacts confirms
 * `rememberGraphicsLayer()` does not exist yet (it landed later); `GraphicsLayer` itself is
 * present but only reachable via `DrawScope.record`, which needs the same missing plumbing to
 * obtain one inside a composable. So this file uses the second option: [ContentDrawScope.drawContent]
 * is invoked *twice* inside one `drawWithContent` — once normally (clipped to the unpeeled
 * region), once again wrapped in `withTransform { scale(-1f, 1f, pivot) }` (clipped to the peeled
 * region) to get a mirror reflection "for free" by replaying the same recorded draw ops with a
 * different canvas transform, with no extra composition or layer capture needed. The fold itself
 * is a *flat-fold* approximation, not a cylindrical curl: a diagonal crease sweeps from the page's
 * hinge edge to its anchor edge as the drag progresses, and only a bounded-width strip
 * ([CURL_FLAP_WIDTH_DP]) right at the crease is drawn as the mirrored/darkened "back of the
 * sheet" — beyond that strip the neighbour page is left to show through untouched, which reads
 * much closer to a real curl (paper rolling near the edge, next page open underneath) than
 * mirroring the *entire* revealed region would.
 */

/** Which page-turn animation [PageTurnPager] plays; `key` is the persisted [SettingsStore] value. */
enum class PageTurnStyle(val key: String, val label: String) {
    /** Flat-fold curl approximation: see the file-level KDoc for the math. */
    CURL("curl", "仿真"),

    /** The current page slides off intact while the next page sits still underneath it. */
    COVER("cover", "覆盖"),

    /** Both pages translate together, like a plain `HorizontalPager`. */
    SLIDE("slide", "平移"),

    /** No transform is animated; the page swaps the instant a turn is confirmed. */
    NONE("none", "无动画");

    companion object {
        /** Unknown/blank keys fall back to [CURL], matching `SettingsStore.ReaderSettings`'s default. */
        fun of(key: String): PageTurnStyle = entries.firstOrNull { it.key == key } ?: CURL
    }
}

// ---------------------------------------------------------------------------------- tuning

/** A drag past this fraction of the page width commits to turning, even without a fast fling. */
private const val TURN_THRESHOLD_FRACTION = 0.25f

/**
 * How far (as an *undamped* fraction of page width) the user must pull past the first/last page
 * before [PageTurnPager.onBeyondFirst]/`onBeyondLast` fires. Deliberately larger than a normal
 * page-turn drag: because the visible motion is rubber-banded down to [RUBBER_BAND_FACTOR], a
 * value this size still only reads as a firm, deliberate pull rather than a stray touch.
 */
private const val EDGE_TRIGGER_FRACTION = 0.5f

/** Rubber-band damping applied to the *visual* offset once the drag is past the first/last page. */
private const val RUBBER_BAND_FACTOR = 0.3f

/** Hard cap on how far the rubber-banded page can visually travel past its resting position. */
private const val RUBBER_BAND_CAP = 0.35f

/** Fling speed (screen-independent) past which a quick flick commits to a turn on its own. */
private const val FLING_VELOCITY_DP_PER_SEC = 400f

private const val TURN_DURATION_MS = 280

private const val COVER_SHADOW_WIDTH_DP = 16f
private const val COVER_SHADOW_ALPHA = 0.3f

private const val CURL_FLAP_WIDTH_DP = 90f
private const val CURL_SHADOW_WIDTH_DP = 24f
private const val CURL_SHADOW_ALPHA = 0.22f
private const val CURL_SKEW_RATIO = 0.05f
private const val CURL_DARKEN_ALPHA = 0.25f
private const val CURL_HIGHLIGHT_WIDTH_DP = 14f
private const val CURL_HIGHLIGHT_ALPHA = 0.32f

/** Max opacity dip applied to the page under style [PageTurnStyle.NONE] so a drag still feels live. */
private const val NONE_ALPHA_DIP = 0.12f

/** Confirmed turn: a `tween` with a decelerating curve reads as the page "settling into place". */
private val TurnSpec = tween<Float>(durationMillis = TURN_DURATION_MS, easing = FastOutSlowInEasing)

/** Cancelled drag / edge bounce: critically damped (no bounce ratio) so a page never wobbles. */
private val SpringBackSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow,
)

/**
 * Page-turn pager driven by a real drag gesture instead of `HorizontalPager`'s built-in fling.
 *
 * @param pageCount total pages in the current chapter/document.
 * @param currentPage page the caller wants shown; changing this from outside (TOC jump, TTS
 *   follow, progress slider) snaps or animates the pager to match — see the file-level KDoc.
 * @param onPageChange called when a turn *this component* performed settles on a new page. Never
 *   called for a change that arrived via [currentPage], so caller state and this component's
 *   internal page never fight each other in a feedback loop.
 * @param style which of the four turn animations to play; see [PageTurnStyle].
 * @param pageBackground painted behind every page so a rubber-banded edge or an in-progress curl
 *   never exposes a transparent gap.
 * @param enabled disables all gesture handling (e.g. while a modal sheet is open over the reader).
 * @param onTapCenter tap on the middle 50% of the screen — typically toggles the reader chrome.
 * @param onBeyondFirst drag/tap past page 0 towards "previous" — typically go to the previous chapter.
 * @param onBeyondLast drag/tap past the last page towards "next" — typically go to the next chapter.
 * @param content renders one page; called for at most two indices at any instant (the current
 *   page and, only while a turn is live, the single neighbour it is revealing) so an expensive
 *   layout is never paid for pages the user cannot see.
 */
@Composable
fun PageTurnPager(
    pageCount: Int,
    currentPage: Int,
    onPageChange: (Int) -> Unit,
    style: PageTurnStyle,
    pageBackground: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onTapCenter: () -> Unit = {},
    onBeyondFirst: () -> Unit = {},
    onBeyondLast: () -> Unit = {},
    content: @Composable (page: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // rememberUpdatedState so the long-lived pointerInput/LaunchedEffect coroutines below always
    // see the latest lambda/value without needing to restart (and lose in-flight gesture state)
    // whenever the caller recomposes with a new one.
    val pageCountState = rememberUpdatedState(pageCount)
    val styleState = rememberUpdatedState(style)
    val onPageChangeState = rememberUpdatedState(onPageChange)
    val onBeyondFirstState = rememberUpdatedState(onBeyondFirst)
    val onBeyondLastState = rememberUpdatedState(onBeyondLast)
    val onTapCenterState = rememberUpdatedState(onTapCenter)

    fun lastPage() = (pageCountState.value - 1).coerceAtLeast(0)

    var basePage by remember { mutableIntStateOf(currentPage.coerceIn(0, lastPage())) }
    val offset = remember { Animatable(0f) }
    // Undamped, unbounded live-drag distance (fraction of page width). Separate from `offset`
    // (the damped/clamped value actually rendered) so the edge-trigger threshold can tell a firm
    // pull from a light one even though the visual motion is rubber-banded down.
    var rawDrag by remember { mutableFloatStateOf(0f) }

    // Recomputed on every offset tick (cheap: a couple of comparisons), but its *output* only
    // changes on a direction flip or a page settling - that's what actually mounts/unmounts the
    // neighbour's `content()` call, so recomposition stays rare despite `offset` animating at 60fps.
    val neighborPage by remember {
        derivedStateOf {
            val last = lastPage()
            when {
                offset.value > 0f -> (basePage + 1).takeIf { it <= last }
                offset.value < 0f -> (basePage - 1).takeIf { it >= 0 }
                else -> null
            }
        }
    }

    // ---- settle helpers (suspend: only ever called from a coroutine) --------------------------

    /** Animates (or, for [PageTurnStyle.NONE], snaps) one page in [direction], then commits it. */
    suspend fun turn(direction: Int) {
        val target = (basePage + direction).coerceIn(0, lastPage())
        if (target == basePage) {
            offset.animateTo(0f, SpringBackSpec)
            rawDrag = 0f
            return
        }
        if (styleState.value == PageTurnStyle.NONE) {
            offset.snapTo(direction.toFloat())
        } else {
            offset.animateTo(direction.toFloat(), TurnSpec)
        }
        // The neighbour is now sitting exactly where the base page used to be, so swapping which
        // index is "base" and snapping `offset` back to 0 is a no-op visually.
        basePage = target
        offset.snapTo(0f)
        rawDrag = 0f
        onPageChangeState.value(target)
    }

    suspend fun tapPrevious() {
        if (basePage > 0) turn(-1) else onBeyondFirstState.value()
    }

    suspend fun tapNext() {
        if (basePage < lastPage()) turn(1) else onBeyondLastState.value()
    }

    /** Decides the outcome of a finished drag: commit a turn, bounce off an edge, or spring back. */
    suspend fun settleDrag(velocityXPxPerSec: Float) {
        val dragT = rawDrag
        val flingThresholdPx = with(density) { FLING_VELOCITY_DP_PER_SEC.dp.toPx() }
        // `t` grows positive towards "next"; VelocityTracker's raw x grows positive towards the
        // right, i.e. towards "previous" - flip the sign once here so both checks share one axis.
        val velocityT = -velocityXPxPerSec
        val passed = abs(dragT) >= TURN_THRESHOLD_FRACTION
        val flung = abs(velocityT) >= flingThresholdPx
        val direction = when {
            passed -> if (dragT > 0f) 1 else -1
            flung -> if (velocityT > 0f) 1 else -1
            else -> 0
        }
        when {
            direction > 0 && basePage < lastPage() -> turn(1)
            direction < 0 && basePage > 0 -> turn(-1)
            direction > 0 -> {
                if (dragT >= EDGE_TRIGGER_FRACTION) onBeyondLastState.value()
                offset.animateTo(0f, SpringBackSpec)
                rawDrag = 0f
            }
            direction < 0 -> {
                if (dragT <= -EDGE_TRIGGER_FRACTION) onBeyondFirstState.value()
                offset.animateTo(0f, SpringBackSpec)
                rawDrag = 0f
            }
            else -> {
                offset.animateTo(0f, SpringBackSpec)
                rawDrag = 0f
            }
        }
    }

    // ---- programmatic page changes (TOC / TTS follow / slider) --------------------------------
    LaunchedEffect(currentPage, pageCount) {
        val target = currentPage.coerceIn(0, lastPage())
        if (target == basePage) return@LaunchedEffect   // already in sync - likely our own echo
        val diff = target - basePage
        if (abs(diff) == 1) {
            offset.animateTo(diff.toFloat(), TurnSpec)
        }
        // A jump of more than one page (or the animateTo above finishing) both resolve the same
        // way: adopt the target as the new base and reset the transform. onPageChange is
        // deliberately never called here - this path only ever *reacts* to the caller's own state.
        basePage = target
        offset.snapTo(0f)
        rawDrag = 0f
    }

    // ---- gestures -------------------------------------------------------------------------------
    val dragModifier = if (enabled) {
        Modifier.pointerInput(Unit) {
            val velocityTracker = VelocityTracker()
            detectHorizontalDragGestures(
                onDragStart = { velocityTracker.resetTracking() },
                onDragEnd = {
                    val velocity = velocityTracker.calculateVelocity().x
                    scope.launch { settleDrag(velocity) }
                },
                onDragCancel = {
                    scope.launch {
                        offset.animateTo(0f, SpringBackSpec)
                        rawDrag = 0f
                    }
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    velocityTracker.addPointerInputChange(change)
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    // Positive dragAmount = finger moving right = towards "previous"; flip the
                    // sign so positive `t` always means "towards next", matching turn(+1).
                    rawDrag += -dragAmount / widthPx
                    val visual = visualOffset(rawDrag, basePage, lastPage())
                    scope.launch { offset.snapTo(visual) }
                },
            )
        }
    } else {
        Modifier
    }

    val tapModifier = if (enabled) {
        Modifier.pointerInput(Unit) {
            detectTapGestures { tap ->
                val w = size.width.toFloat().coerceAtLeast(1f)
                when {
                    tap.x < w * 0.25f -> scope.launch { tapPrevious() }
                    tap.x > w * 0.75f -> scope.launch { tapNext() }
                    else -> onTapCenterState.value()
                }
            }
        }
    } else {
        Modifier
    }

    // ---- render: background + at most one neighbour + the base page ---------------------------
    Box(
        modifier
            .fillMaxSize()
            .then(tapModifier)
            .then(dragModifier),
    ) {
        // Always-present backdrop so a rubber-banded edge or an in-progress curl never shows
        // through to a transparent gap when there is no real neighbour page to reveal.
        Box(Modifier.fillMaxSize().background(pageBackground))

        // pageCount can be transiently 0 (e.g. mid-repagination after a font-size change); match
        // HorizontalPager's own behaviour of showing nothing rather than composing a page 0 that
        // does not really exist.
        if (pageCount > 0) {
            val neighbor = neighborPage
            if (neighbor != null && styleState.value != PageTurnStyle.NONE) {
                key(neighbor) {
                    Box(Modifier.fillMaxSize().neighborModifierFor(styleState.value, offset)) {
                        content(neighbor)
                    }
                }
            }

            key(basePage) {
                Box(Modifier.fillMaxSize().baseModifierFor(styleState.value, offset)) {
                    content(basePage)
                }
            }
        }
    }
}

/**
 * Applies rubber-banding to a live drag once it is pulling past the first/last page: damp it down
 * ([RUBBER_BAND_FACTOR]) and cap it ([RUBBER_BAND_CAP]) so the page resists rather than sliding
 * away to nothing. [raw] itself is left unclamped by the caller so [EDGE_TRIGGER_FRACTION] can
 * still tell a firm pull from a light one.
 */
private fun visualOffset(raw: Float, basePage: Int, lastPage: Int): Float {
    val atFirstEdge = raw < 0f && basePage <= 0
    val atLastEdge = raw > 0f && basePage >= lastPage
    return if (atFirstEdge || atLastEdge) {
        (raw * RUBBER_BAND_FACTOR).coerceIn(-RUBBER_BAND_CAP, RUBBER_BAND_CAP)
    } else {
        raw.coerceIn(-1f, 1f)
    }
}

/** Transform applied to the *revealed* (neighbour) page slot; `null`/no-op unless [style] needs one. */
@Composable
private fun Modifier.neighborModifierFor(
    style: PageTurnStyle,
    offset: Animatable<Float, AnimationVector1D>,
): Modifier = when (style) {
    PageTurnStyle.SLIDE -> graphicsLayer {
        // Rests just off-screen on the side it will arrive from, then travels in lockstep with
        // the base page so the two never overlap or gap - the classic pager slide.
        val t = offset.value
        val dir = if (t >= 0f) 1f else -1f
        translationX = dir * size.width - t * size.width
    }
    PageTurnStyle.COVER, PageTurnStyle.CURL, PageTurnStyle.NONE -> this
}

/** Transform + decoration applied to the *current* (base) page slot for each [style]. */
@Composable
private fun Modifier.baseModifierFor(
    style: PageTurnStyle,
    offset: Animatable<Float, AnimationVector1D>,
): Modifier = when (style) {
    PageTurnStyle.SLIDE -> graphicsLayer { translationX = -offset.value * size.width }
    PageTurnStyle.COVER -> graphicsLayer { translationX = -offset.value * size.width }
        .coverShadowModifier(offset)
    PageTurnStyle.CURL -> curlModifier(offset)
    PageTurnStyle.NONE -> graphicsLayer {
        // No positional motion for NONE (the turn is instantaneous), just a faint live-drag cue.
        alpha = 1f - (NONE_ALPHA_DIP * abs(offset.value)).coerceIn(0f, NONE_ALPHA_DIP)
    }
}

/**
 * [PageTurnStyle.COVER]'s depth cue: a soft gradient along the base page's leading edge (the edge
 * moving into the space the neighbour is being revealed from), reading as a sheet lifting off the
 * stack right where it currently overlaps the page underneath.
 */
@Composable
private fun Modifier.coverShadowModifier(
    offset: Animatable<Float, AnimationVector1D>,
): Modifier = drawWithContent {
    drawContent()
    val t = offset.value
    if (t == 0f) return@drawWithContent
    val shadowW = COVER_SHADOW_WIDTH_DP.dp.toPx().coerceAtMost(size.width)
    val alpha = (COVER_SHADOW_ALPHA * abs(t)).coerceIn(0f, COVER_SHADOW_ALPHA)
    if (t > 0f) {
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Black.copy(alpha = alpha), Color.Transparent),
                startX = 0f,
                endX = shadowW,
            ),
            size = Size(shadowW, size.height),
        )
    } else {
        val left = size.width - shadowW
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = alpha)),
                startX = left,
                endX = size.width,
            ),
            topLeft = Offset(left, 0f),
            size = Size(shadowW, size.height),
        )
    }
}

/**
 * [PageTurnStyle.CURL]'s flat-fold approximation. See the file-level KDoc for why this shape was
 * chosen over a true cylindrical curl and why it avoids `GraphicsLayer`. [Path] instances are
 * hoisted via [remember] and rebuilt in place (`reset()` + `moveTo`/`lineTo`) every draw rather
 * than reallocated; the small number of [Brush] objects created per frame (their gradient
 * endpoints move with the drag, so they cannot be hoisted the same way) are the one allocation
 * this effect cannot avoid without a custom shader cache, which is not worth the complexity here.
 */
@Composable
private fun Modifier.curlModifier(
    offset: Animatable<Float, AnimationVector1D>,
): Modifier {
    val frontPath = remember { Path() }
    val flapPath = remember { Path() }
    return drawWithContent {
        val t = offset.value
        val w = size.width
        val h = size.height
        if (t == 0f || w <= 0f || h <= 0f) {
            // Degenerate: nothing to peel, or not laid out yet. Draw the page plainly rather
            // than risk a zero-size clip/transform.
            drawContent()
            return@drawWithContent
        }

        val isForward = t > 0f
        val progress = abs(t).coerceIn(0f, 1f)
        // The crease sweeps from the "hinge" edge (where the peel starts, progress = 0) to the
        // opposite "anchor" edge (progress = 1, at which point the caller has already committed
        // to the next page and this effect is about to be torn down anyway).
        val dir = if (isForward) 1f else -1f
        val hingeX = if (isForward) w else 0f
        val anchorX = if (isForward) 0f else w
        val baseFoldX = hingeX + (anchorX - hingeX) * progress
        // Diagonal skew peaks mid-drag and returns to zero at both ends (sin(0) = sin(pi) = 0),
        // so the crease reads as a straight edge exactly when there is nothing to distinguish it
        // from one (progress 0 or 1) and visibly diagonal only while a fold is actually forming.
        val skewPx = w * CURL_SKEW_RATIO * sin(progress * PI.toFloat())
        val topFoldX = (baseFoldX + skewPx).coerceIn(0f, w)
        val bottomFoldX = (baseFoldX - skewPx).coerceIn(0f, w)

        // ---- unpeeled front: normal content, clipped to the anchor side of the crease ----
        frontPath.reset()
        if (isForward) {
            frontPath.moveTo(0f, 0f)
            frontPath.lineTo(topFoldX, 0f)
            frontPath.lineTo(bottomFoldX, h)
            frontPath.lineTo(0f, h)
        } else {
            frontPath.moveTo(topFoldX, 0f)
            frontPath.lineTo(w, 0f)
            frontPath.lineTo(w, h)
            frontPath.lineTo(bottomFoldX, h)
        }
        frontPath.close()
        // clipPath's block receiver is DrawScope, a supertype of ContentDrawScope that does not
        // itself declare drawContent() - the enclosing drawWithContent's receiver must be named
        // explicitly here (Kotlin does not search outer implicit receivers for this).
        clipPath(frontPath) { this@drawWithContent.drawContent() }

        // ---- peeled flap: a bounded-width strip right at the crease, mirrored + darkened ----
        val distToHinge = abs(hingeX - baseFoldX)
        val flapW = min(CURL_FLAP_WIDTH_DP.dp.toPx(), distToHinge)
        if (flapW > 0.5f) {
            val topFlapOuter = (topFoldX + dir * flapW).coerceIn(0f, w)
            val bottomFlapOuter = (bottomFoldX + dir * flapW).coerceIn(0f, w)

            flapPath.reset()
            if (isForward) {
                flapPath.moveTo(topFoldX, 0f)
                flapPath.lineTo(topFlapOuter, 0f)
                flapPath.lineTo(bottomFlapOuter, h)
                flapPath.lineTo(bottomFoldX, h)
            } else {
                flapPath.moveTo(topFlapOuter, 0f)
                flapPath.lineTo(topFoldX, 0f)
                flapPath.lineTo(bottomFoldX, h)
                flapPath.lineTo(bottomFlapOuter, h)
            }
            flapPath.close()

            clipPath(flapPath) {
                // Mirror the page's own content across the crease - replaying the same recorded
                // draw ops with a flipped canvas transform reads as the paper's own back, with no
                // second composition or layer capture needed (see the file-level KDoc).
                withTransform({ scale(-1f, 1f, pivot = Offset(baseFoldX, h / 2f)) }) {
                    this@drawWithContent.drawContent()
                }
                drawRect(color = Color.Black.copy(alpha = CURL_DARKEN_ALPHA))
                val hlWidth = min(CURL_HIGHLIGHT_WIDTH_DP.dp.toPx(), flapW)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = CURL_HIGHLIGHT_ALPHA),
                            Color.Transparent,
                        ),
                        startX = if (isForward) baseFoldX else baseFoldX - hlWidth,
                        endX = if (isForward) baseFoldX + hlWidth else baseFoldX,
                    ),
                )
            }

            // ---- drop-shadow the flap casts onto whatever is beneath it (neighbour/background) ----
            val flapOuterX = (baseFoldX + dir * flapW).coerceIn(0f, w)
            val shadowW = min(CURL_SHADOW_WIDTH_DP.dp.toPx(), abs(hingeX - flapOuterX))
            if (shadowW > 0.5f) {
                val shadowLeft = if (isForward) flapOuterX else flapOuterX - shadowW
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = if (isForward) {
                            listOf(Color.Black.copy(alpha = CURL_SHADOW_ALPHA), Color.Transparent)
                        } else {
                            listOf(Color.Transparent, Color.Black.copy(alpha = CURL_SHADOW_ALPHA))
                        },
                        startX = shadowLeft,
                        endX = shadowLeft + shadowW,
                    ),
                    topLeft = Offset(shadowLeft, 0f),
                    size = Size(shadowW, h),
                )
            }
        }
        // else: the fold has collapsed to ~zero width (progress ~= 0); front already covers the
        // whole page and there is nothing left worth peeling.
    }
}

/**
 * Continuous vertical scrolling mode: every paginated chunk stacked in a [LazyColumn] instead of
 * flipped between. This is *not* a [PageTurnStyle] - Chinese novel readers treat "scroll" as a
 * distinct reading mode from page-turning, so it lives beside [PageTurnPager] rather than as a
 * fifth style inside it, sharing the same `pageCount`/`currentPage`/`content` contract so an
 * integrator can swap between the two without touching pagination.
 *
 * @param content same contract as [PageTurnPager.content]: called once per visible/near-visible
 *   page, keyed by page index so `LazyColumn` can recycle/dispose them like any other lazy list.
 */
@Composable
fun ScrollReader(
    pageCount: Int,
    currentPage: Int,
    onPageChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onTapCenter: () -> Unit = {},
    content: @Composable (page: Int) -> Unit,
) {
    val listState = rememberLazyListState()

    // Report the settled first-visible page upward. distinctUntilChanged means this only fires on
    // an actual page change, not once per scrolled pixel.
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index -> onPageChange(index) }
    }

    // External jump (TOC / TTS follow / slider): scroll there. Guarded so our own scroll above
    // doesn't bounce straight back into another scrollToItem call.
    LaunchedEffect(currentPage, pageCount) {
        val target = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (listState.firstVisibleItemIndex != target) {
            listState.scrollToItem(target)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onTapCenter() } },
    ) {
        items(count = pageCount, key = { it }) { page ->
            Box(Modifier.fillParentMaxSize()) {
                content(page)
            }
        }
    }
}
