package net.reticulum.wardrive.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.reticulum.wardrive.heatmap.HeatCell
import net.reticulum.wardrive.ui.components.DirectionColors
import net.reticulum.wardrive.ui.components.RssiSnrMeters
import java.text.DateFormat
import java.util.Date

/** What a tapped heatmap spot measured: the same Uplink/Downlink bars as the status card, with the numbers. */
@Composable
fun SpotCard(spot: SelectedSpot, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = Color.Black.copy(alpha = 0.55f), shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 8.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(SpotText.title(spot), color = Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
            spot.uplink?.let { SpotDirection("Uplink", it, DirectionColors.uplink(true)) }
            spot.downlink?.let { SpotDirection("Downlink", it, DirectionColors.downlink(true)) }
        }
    }
}

@Composable
private fun SpotDirection(title: String, cell: HeatCell, titleColor: Color) {
    Column(modifier = Modifier.padding(end = 6.dp)) {
        RssiSnrMeters(
            rssiDbm = cell.rssiDbm, snrDb = cell.snrDb,
            title = title, titleColor = titleColor, labelColor = Color.White.copy(alpha = 0.8f),
        )
        Text(SpotText.detail(cell, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
    }
}

/** Wording for the spot card, kept free of Compose so it can be unit tested. */
object SpotText {
    fun title(spot: SelectedSpot): String = "Signal at this spot"

    fun detail(cell: HeatCell, format: DateFormat): String {
        val probes = if (cell.count == 1) "1 probe" else "${cell.count} probes (mean)"
        val whenText = if (cell.newestMs > 0) ", latest ${format.format(Date(cell.newestMs))}" else ""
        return "$probes$whenText"
    }
}
