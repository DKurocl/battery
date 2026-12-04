package ua.olex.family

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Where every owner app moves between places, as Google's apps do (one answer, built once).
 *
 * [page] is the page for a place; `null` is the root (the tabs). [current] is where the user is, [backFrom] says where Back leads from
 * a place (`null` is the root) and [depth] orders places so a deeper one slides in from the end and a shallower one from the start.
 *
 * - Pages move on the shared axis (X): the page you leave slides a little toward the start and fades out, the next one slides in from
 *   the end and fades in; going back is the same in reverse.
 * - Predictive Back, as Android's back-to-previous: while the gesture is held the page shrinks to 90 % with rounded corners and follows
 *   the finger, the page before it already sits under a light shade. Letting go finishes it (shrinks further, fades); pulling back
 *   springs it home. The root is not handled here: the activity's own Back leaves the app.
 * - Each place keeps its own saved state (scroll, open sections) while it is out of sight, so Back returns to it as it was left.
 *
 * Pages drawn here get [LocalBackHost] true (this host handles Back) and [LocalPageEnter] none (the host moves them). The root gets
 * [LocalBackHost] false so tab pages that open pages of their own keep their own Back.
 */
@Composable
fun <K : Any> PageHost(
    current: K?,
    backFrom: (K?) -> K?,
    depth: (K?) -> Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    page: @Composable (K?) -> Unit,
) {
    val holder = rememberSaveableStateHolder()
    val pageFor: @Composable (K?) -> Unit = { shown ->
        holder.SaveableStateProvider(shown?.toString() ?: "root") {
            CompositionLocalProvider(LocalBackHost provides (shown != null)) { page(shown) }
        }
    }
    val drag = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    var fromRight by remember { mutableStateOf(false) }
    var skipSlide by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val still = LocalPowerSave.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    PredictiveBackHandler(enabled = current != null) { events ->
        var startY = Float.NaN
        try {
            events.collect { e ->
                fromRight = e.swipeEdge == BackEventCompat.EDGE_RIGHT
                if (startY.isNaN()) startY = e.touchY
                lift.snapTo(e.touchY - startY)
                drag.snapTo(e.progress)
            }
            // Committed: finish the shrink and fade, then show the page before it without a slide of its own.
            drag.animateTo(1.35f, tween(if (still) 1 else 180, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)))
            skipSlide = true
            onBack()
            drag.snapTo(0f); lift.snapTo(0f)
        } catch (c: CancellationException) {
            coroutineScope {
                launch { drag.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f)) }
                launch { lift.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f)) }
            }
            throw c
        }
    }
    LaunchedEffect(current) { if (skipSlide) { withFrameNanos { }; skipSlide = false } }
    val peeking = drag.value > 0f
    val slide = with(density) { 30.dp.roundToPx() }
    val margin = with(density) { 8.dp.toPx() }
    val maxLift = with(density) { 40.dp.toPx() }
    Box(modifier.fillMaxSize().background(Surfaces.page)) {
        CompositionLocalProvider(LocalPageEnter provides PageEnter.NONE) {
            // Under the page being pulled away: the one Back leads to.
            if (peeking) Box(Modifier.fillMaxSize()) {
                pageFor(backFrom(current))
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f * (1f - drag.value.coerceIn(0f, 1f)))))
            }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val p = drag.value.coerceAtLeast(0f)
                val pull = p.coerceAtMost(1f)
                val k = 1f - 0.1f * pull - (if (p > 1f) 0.2f * (p - 1f) else 0f)
                scaleX = k; scaleY = k
                // The scaled page leaves a gap at the edge it was pulled from, less the margin Android keeps.
                val room = (size.width * (1f - k) / 2f - margin).coerceAtLeast(0f)
                translationX = pull * room * (if (fromRight) -1f else 1f)
                translationY = (lift.value / maxLift).coerceIn(-1f, 1f) * (size.height / 20f) * pull
                alpha = if (p > 1f) (1f - (p - 1f) / 0.35f).coerceIn(0f, 1f) else 1f
                shape = RoundedCornerShape(with(density) { (28.dp.toPx() * pull).toDp() })
                clip = pull > 0f
            }.background(Surfaces.page)) {
                AnimatedContent(
                    targetState = current,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val forward = depth(targetState) > depth(initialState)
                        val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
                        if (still || skipSlide || depth(targetState) == depth(initialState)) EnterTransition.None togetherWith ExitTransition.None
                        else (slideInHorizontally(tween(300, 0, CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))) { sign * slide } +
                            fadeIn(tween(210, 90, LinearOutSlowInEasing))) togetherWith
                            (slideOutHorizontally(tween(300, 0, CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))) { -sign * slide } +
                                fadeOut(tween(90, 0, LinearEasing)))
                    },
                    label = "page",
                ) { shown -> pageFor(shown) }
            }
        }
    }
}
