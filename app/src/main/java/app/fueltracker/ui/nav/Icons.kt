package app.fueltracker.ui.nav

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private fun icon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    ).build()

object TabIcons {
    val Gauge = icon("Gauge") {
        moveTo(3f, 17f); arcTo(9f, 9f, 0f, false, true, 21f, 17f)
        moveTo(12f, 17f); lineTo(16f, 10f)
    }
    val List = icon("List") {
        moveTo(9f, 6f); lineTo(20f, 6f)
        moveTo(9f, 12f); lineTo(20f, 12f)
        moveTo(9f, 18f); lineTo(20f, 18f)
        moveTo(4f, 6f); lineTo(4.01f, 6f)
        moveTo(4f, 12f); lineTo(4.01f, 12f)
        moveTo(4f, 18f); lineTo(4.01f, 18f)
    }
    val Bars = icon("Bars") {
        moveTo(6f, 20f); lineTo(6f, 12f)
        moveTo(12f, 20f); lineTo(12f, 5f)
        moveTo(18f, 20f); lineTo(18f, 9f)
    }
    val Bell = icon("Bell") {
        moveTo(6f, 16f); lineTo(6f, 11f); arcTo(6f, 6f, 0f, false, true, 18f, 11f); lineTo(18f, 16f)
        lineTo(20f, 18f); lineTo(4f, 18f); close()
        moveTo(10f, 21f); lineTo(14f, 21f)
    }
    val Gear = icon("Gear") {
        // Hub, rim and eight teeth.
        moveTo(15f, 12f); arcTo(3f, 3f, 0f, true, true, 9f, 12f); arcTo(3f, 3f, 0f, true, true, 15f, 12f)
        moveTo(19f, 12f); arcTo(7f, 7f, 0f, true, true, 5f, 12f); arcTo(7f, 7f, 0f, true, true, 19f, 12f)
        moveTo(19.00f, 12.00f); lineTo(21.50f, 12.00f)
        moveTo(16.95f, 16.95f); lineTo(18.72f, 18.72f)
        moveTo(12.00f, 19.00f); lineTo(12.00f, 21.50f)
        moveTo(7.05f, 16.95f); lineTo(5.28f, 18.72f)
        moveTo(5.00f, 12.00f); lineTo(2.50f, 12.00f)
        moveTo(7.05f, 7.05f); lineTo(5.28f, 5.28f)
        moveTo(12.00f, 5.00f); lineTo(12.00f, 2.50f)
        moveTo(16.95f, 7.05f); lineTo(18.72f, 5.28f)
    }
}
