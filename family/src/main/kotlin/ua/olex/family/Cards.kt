package ua.olex.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The one big card at the top of a page: what the page is about right now, in a container tone, corner 28 dp.
 * Everything else on the page is rows and [StatTile]s under it. Never a saturated slab: pass a container colour of the scheme.
 */
@Composable
fun HeroCard(modifier: Modifier = Modifier, container: Color = MaterialTheme.colorScheme.primaryContainer, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(UiTokens.outerCorner), color = container) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/**
 * One measured fact: a small grey label over a value in a card tone. Tiles sit two to a row, 2 dp apart, like rows.
 * [alert] turns the tile to the error container (a value to act on, always with words in [value] as well, never colour alone).
 */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, alert: Boolean = false, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(UiTokens.innerCorner)) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier.semantics(mergeDescendants = true) {}, shape = shape, color = if (alert) cs.errorContainer else Surfaces.card) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (alert) cs.onErrorContainer else cs.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, color = if (alert) cs.onErrorContainer else cs.onSurface)
        }
    }
}
