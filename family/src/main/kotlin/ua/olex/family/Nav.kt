package ua.olex.family

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One destination: a label and the icon that morphs for it (see [MorphIcons]). */
data class NavItem(val label: String, val icon: MorphIcon) {
    constructor(label: String, iconName: String) : this(label, MorphIcons.of(iconName))
}

private val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val accelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/**
 * The bottom bar, as the updated Google Play bar behaves (the owner's spec):
 *  - a press starts a translucent neutral ripple in the shape of the pill, spreading from the touch point, over a grey underlay;
 *  - the icon and label change colour at once; the coloured indicator then grows from the centre over
 *    the grey underlay, which fades; the previous tab's pill shrinks to its centre and goes. Pills never slide;
 *  - each icon morphs by itself ([MorphSymbol]); icon centres and text stay still;
 *  - 300 to 400 ms in all, interruptible, no jumps when tabs are switched quickly.
 * [floating] draws the same bar as a floating pill instead of a full-width bar.
 */
@Composable
fun FamilyNavBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, floating: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val tabs: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            items.forEachIndexed { i, item -> NavTab(item, selected == i, { onSelect(i) }, Modifier.weight(1f)) }
        }
    }
    if (floating) Surface(shape = RoundedCornerShape(36.dp), color = cs.surfaceContainerHigh, shadowElevation = 4.dp,
        modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) { tabs() }
    else Surface(color = cs.surfaceContainer) { Column { tabs(); Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) } }
}

@Composable
private fun NavTab(item: NavItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val still = LocalPowerSave.current
    val indicator = remember { Animatable(if (selected) 1f else 0f) }
    val underlay = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }
    val rippleAlpha = remember { Animatable(0f) }
    var pressX by remember { mutableFloatStateOf(0f) }
    var tabWidth by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(selected) {
        if (still) { indicator.snapTo(if (selected) 1f else 0f); underlay.snapTo(0f); return@LaunchedEffect }
        if (selected) {
            launch { underlay.animateTo(0f, tween(220)) }
            indicator.animateTo(1f, tween(360, easing = decelerate))
        } else indicator.animateTo(0f, tween(240, easing = accelerate))
    }
    val activate by rememberUpdatedState(onClick)
    val alreadySelected by rememberUpdatedState(selected)
    val powerSave by rememberUpdatedState(still)
    val progress = indicator.value
    val ink = lerp(cs.onSurfaceVariant, cs.onSecondaryContainer, progress)
    Column(modifier.fillMaxHeight().semantics(mergeDescendants = true) {
        role = Role.Tab
        this.selected = selected
        onClick { activate(); true }
    }
        .pointerInput(Unit) {
            detectTapGestures(onPress = { at ->
                pressX = at.x
                if (!powerSave) scope.launch {
                    launch { underlay.animateTo(1f, tween(90)) }
                    rippleAlpha.snapTo(1f); ripple.snapTo(0f); ripple.animateTo(1f, tween(320, easing = decelerate))
                }
                tryAwaitRelease()
                if (!still) scope.launch { launch { rippleAlpha.animateTo(0f, tween(200)) }; if (!alreadySelected) underlay.animateTo(0f, tween(200)) }
            }, onTap = { if (!alreadySelected) haptics.tick(); activate() })
        }.pointerInput(Unit) { tabWidth = size.width.toFloat() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(width = 64.dp, height = 32.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(width = 64.dp, height = 32.dp)) {
                val pill = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.height / 2f))) }
                // The grey underlay a press puts down; it fades as the coloured indicator arrives.
                if (underlay.value > 0.001f) drawRoundRect(cs.onSurface.copy(alpha = 0.10f * underlay.value), size = size, cornerRadius = CornerRadius(size.height / 2f))
                // The neutral ripple, from the touch point, in the pill's shape.
                if (rippleAlpha.value > 0.001f) clipPath(pill) {
                    val centre = Offset((pressX - (tabWidth - size.width) / 2f).coerceIn(0f, size.width), size.height / 2f)
                    drawCircle(cs.onSurface.copy(alpha = 0.14f * rippleAlpha.value), radius = size.width * 0.95f * ripple.value, center = centre)
                }
                // The coloured indicator grows from the middle (and shrinks back into it).
                if (progress > 0.001f) {
                    val w = size.width * progress.coerceAtMost(1f)
                    drawRoundRect(cs.secondaryContainer.copy(alpha = (progress * 3f).coerceAtMost(1f)), topLeft = Offset((size.width - w) / 2f, 0f), size = Size(w, size.height),
                        cornerRadius = CornerRadius(size.height / 2f))
                }
            }
            MorphSymbol(item.icon, selected, size = 24.dp, color = ink)
        }
        Spacer(Modifier.height(4.dp))
        Text(item.label, style = MaterialTheme.typography.labelMedium, color = lerp(cs.onSurfaceVariant, cs.onSurface, progress), maxLines = 1)
    }
}
