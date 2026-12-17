package ua.olex.family

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Consecutive runs share a time axis, with empty space wherever the sensor missed a reading. */
@Composable
fun FamilyTrend(
    times: List<Long>,
    values: List<Double?>,
    runs: List<IntRange>,
    label: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    selected: Int = times.lastIndex,
    minRange: Double = 0.0,
    onInspect: ((Float) -> Unit)? = null,
    onStep: ((Int) -> Boolean)? = null,
) {
    val inspect by rememberUpdatedState(onInspect)
    val marker by rememberUpdatedState(selected)
    val touch = if (onInspect == null) Modifier else Modifier
        .pointerInput(Unit) {
            val pad = 8.dp.toPx()
            detectTapGestures { inspect?.invoke(((it.x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)) }
        }
        .pointerInput(Unit) {
            val pad = 8.dp.toPx()
            detectHorizontalDragGestures { change, _ ->
                inspect?.invoke(((change.position.x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f))
            }
        }
    Box(modifier.fillMaxWidth().height(108.dp).then(touch).semantics {
        contentDescription = label
        if (onStep != null) customActions = listOf(
            CustomAccessibilityAction("Previous reading") { onStep(-1) },
            CustomAccessibilityAction("Next reading") { onStep(1) },
        )
    }.drawWithCache {
        val valid = values.filterNotNull().filter { it.isFinite() }
        val low = valid.minOrNull() ?: 0.0
        val high = valid.maxOrNull() ?: low
        val span = maxOf(high - low, minRange, 1e-6)
        val center = (high + low) * 0.5
        val interval = if (times.isEmpty()) 0L else times.last() - times.first()
        val pad = 8.dp.toPx()
        val base = size.height - pad
        val width = size.width - 2 * pad
        fun x(i: Int) = if (interval == 0L) size.width / 2 else pad + width * ((times[i] - times.first()).toDouble() / interval).toFloat()
        fun point(i: Int) = Offset(x(i), size.height / 2 - (size.height - 2 * pad) * ((values[i]!! - center) / span).toFloat())
        val stroke = Path()
        val area = Path()
        val dots = ArrayList<Offset>()
        for (run in runs) {
            if (run.isEmpty()) continue
            val start = point(run.first)
            stroke.moveTo(start.x, start.y)
            area.moveTo(start.x, base)
            area.lineTo(start.x, start.y)
            if (run.first == run.last) dots.add(start)
            for (i in run.first + 1..run.last) {
                val next = point(i)
                stroke.lineTo(next.x, next.y)
                area.lineTo(next.x, next.y)
            }
            area.lineTo(x(run.last), base)
            area.close()
        }
        val shade = Brush.verticalGradient(listOf(accent.copy(alpha = .20f), accent.copy(alpha = .015f)))
        val pen = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val guides = listOf(pad, size.height / 2, base)
        onDrawBehind {
            for (y in guides) drawLine(accent.copy(alpha = .16f), Offset(pad, y), Offset(size.width - pad, y), 1.dp.toPx())
            drawPath(area, shade)
            drawPath(stroke, accent, style = pen)
            dots.forEach { drawCircle(accent, 3.dp.toPx(), it) }
            val i = marker
            if (i in times.indices) {
                if (inspect != null) drawLine(accent, Offset(x(i), pad), Offset(x(i), base), 1.5.dp.toPx())
                if (values[i]?.isFinite() == true) {
                    val p = point(i)
                    drawCircle(accent.copy(alpha = .18f), pad, p)
                    drawCircle(accent, 4.5.dp.toPx(), p)
                }
            }
        }
    })
}
