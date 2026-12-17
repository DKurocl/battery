@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.family

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/** The wide Settings level track. The adjacent number supplies its spoken value. */
@Composable
fun FamilyLevel(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val fill = animateFloatAsState(fraction.coerceIn(0f, 1f),
        if (decorationOff) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Level")
    val track = MaterialTheme.colorScheme.primaryContainer
    Canvas(modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(14.dp)).clearAndSetSemantics {}) {
        val edge = size.width * fill.value.coerceIn(0f, 1f)
        drawRect(track)
        drawRect(color, size = Size(edge, size.height))
        val stop = size.width - 8.dp.toPx()
        if (stop - edge > 4.dp.toPx()) drawCircle(color, 2.dp.toPx(), Offset(stop, center.y))
    }
}

/** A compact brief over its source data. Loading never starts an indefinite animation. */
@Composable
fun FamilyBrief(heading: @Composable () -> Unit, modifier: Modifier = Modifier, loading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), color = Surfaces.card, shape = RoundedCornerShape(UiTokens.rowOuterCorner)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            heading()
            if (loading) {
                val cs = MaterialTheme.colorScheme
                val gradient = Brush.horizontalGradient(listOf(cs.primaryContainer, cs.tertiaryContainer, cs.secondaryContainer))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (width in listOf(1f, .62f)) {
                        Spacer(Modifier.fillMaxWidth(width).height(18.dp).background(gradient, RoundedCornerShape(3.dp)))
                    }
                }
            }
            content()
        }
    }
}

data class FamilyBar(val label: String, val description: String, val fraction: Float)

/** Directly selectable columns. Short labels have full spoken equivalents and a 48 dp target. */
@Composable
fun FamilyBars(items: List<FamilyBar>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cell = (maxWidth / items.size).coerceAtLeast(48.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
            items.forEachIndexed { i, item ->
                val active = selected == i
                Column(Modifier.width(cell).clip(RoundedCornerShape(8.dp))
                    .selectable(active, role = Role.RadioButton) {
                        if (!active) {
                            haptics.tick()
                            onSelect(i)
                        }
                    }.semantics { contentDescription = item.description }.padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().height(88.dp), contentAlignment = Alignment.BottomCenter) {
                        Spacer(Modifier.fillMaxWidth().height((88.dp * item.fraction.coerceIn(0f, 1f)).coerceAtLeast(2.dp))
                            .background(if (active) cs.primary else cs.secondaryContainer, RoundedCornerShape(5.dp)))
                    }
                    Text(item.label, Modifier.clearAndSetSemantics {}.padding(bottom = 4.dp),
                        color = if (active) cs.primary else cs.onSurfaceVariant,
                        style = if (active) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
