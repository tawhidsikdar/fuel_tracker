package app.fueltracker.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.Lead
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.data.DistanceUnit
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.theme.Accent
import app.fueltracker.ui.theme.LocalFuelColors

/** What a tile shows: a big [value], a small [unit] beside it and a [note] underneath. */
data class TileText(val value: String, val unit: String, val note: String, val warn: Boolean)

/**
 * The oil change and service tiles. The reminder's leading measure (km or days) is the big number and the other
 * goes in the note ("or in 41 days"), unless [fixedNote] is given (the oil tile's interval). Anything within the
 * "due soon" limits or overdue gets the warning style; overdue reads "Due now".
 */
fun reminderTileText(state: ReminderState?, fixedNote: String?, distanceUnit: DistanceUnit): TileText {
    val km = state?.kmLeft
    val days = state?.daysLeft
    if (state == null || (km == null && days == null)) return TileText(Format.DASH, "", fixedNote.orEmpty(), false)
    val warn = state.state != DueState.OK
    val unit = Format.distanceLabel(distanceUnit)
    val kmText = km?.let { Format.distance(it, distanceUnit) }
    val leadsWithDays = days != null && (state.lead == Lead.DAYS || km == null)
    val other = if (leadsWithDays) kmText?.let { "or in $it $unit" } else days?.let { "or in $it days" }
    val note = fixedNote ?: other.orEmpty()
    return when {
        state.state == DueState.DUE -> TileText("Due now", "", note, warn)
        leadsWithDays -> TileText(days.toString(), "days to go", note, warn)
        else -> TileText(kmText.orEmpty(), "$unit to go", note, warn)
    }
}

/** A dashboard tile: label, big value with unit, note. Warning style adds the tint, an orange outline and a bold note. */
@Composable
fun Tile(
    label: String,
    text: TileText,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fuel = LocalFuelColors.current
    Surface(
        onClick = onClick,
        modifier = modifier.testTag("tile-$label"),
        shape = RoundedCornerShape(16.dp),
        color = if (text.warn) fuel.warningTint else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(2.dp, if (text.warn) Accent else Color.Transparent),
    ) {
        Column(Modifier.defaultMinSize(minHeight = 92.dp).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                Text(text.value, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp))
                if (text.unit.isNotEmpty()) {
                    Text(
                        text.unit,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            if (text.note.isNotEmpty()) {
                Text(
                    text.note,
                    fontSize = 12.sp,
                    fontWeight = if (text.warn) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (text.warn) fuel.warningText else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
