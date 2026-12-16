package app.fueltracker.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.fueltracker.ui.theme.Accent
import app.fueltracker.ui.theme.DarkPanel

private val LightTrack = Color(0xFFF0EFEC)

/** A 210 dp ring that fills clockwise from the top to [progress] (0..1); [content] sits in the middle. */
@Composable
fun RingGauge(
    progress: Float,
    description: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val track = if (isSystemInDarkTheme()) DarkPanel else LightTrack
    Box(modifier.size(210.dp).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(210.dp)) {
            // The mockup's 236-unit viewBox has an 18-unit stroke; scale it to 210 dp.
            val stroke = 18f / 236f * size.minDimension
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (sweep > 0f) {
                drawArc(Accent, -90f, sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        content()
    }
}
