package net.reticulum.wardrive.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.reticulum.wardrive.probe.ResponderStatus
import net.reticulum.wardrive.ui.components.DirectionColors
import net.reticulum.wardrive.ui.components.RssiSnrMeters
import net.reticulum.wardrive.probe.ResponderStatusText

/** Live status of a firmware-responder session: counters, last measurement, and why nothing is being sent. */
@Composable
fun ResponderStatusCard(status: ResponderStatus, modifier: Modifier = Modifier) {
    Surface(
        color = Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Last downlink reading seen; cleared when there is no sample (no session).
            var heldDownlink by remember { mutableStateOf<Pair<Int, Double?>?>(null) }
            val latest = status.lastSample?.dlRssiDbm?.let { it to status.lastSample?.dlSnrDb }
            if (status.lastSample == null) heldDownlink = null else if (latest != null) heldDownlink = latest
            val shownDownlink = heldDownlink

            ResponderStatusText.lines(status).forEachIndexed { index, line ->
                Text(
                    text = line.text,
                    color = if (line.warning) Color(0xFFFFB74D) else Color.White,
                    style = if (index == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                    fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                )
                // Right under the counters: how good the last reply was, as red-to-green bars.
                if (index == 0) {
                    status.lastSample?.let { last ->
                        // Uplink: how the responder heard our probe. Downlink: how our radio heard its reply
                        // (only when the instance could supply it).
                        RssiSnrMeters(
                            rssiDbm = last.ulRssiDbm,
                            snrDb = last.ulSnrDb,
                            title = "Uplink",
                            titleColor = DirectionColors.uplink(onDarkBackground = true),   // the card is always dark
                            labelColor = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        // The downlink arrives a moment after its reply, so the newest sample has none for a
                        // beat. Keep showing the previous reading meanwhile, so the row updates in place
                        // instead of vanishing and reappearing with every packet.
                        if (shownDownlink != null) {
                            RssiSnrMeters(
                                rssiDbm = shownDownlink.first,
                                snrDb = shownDownlink.second,
                                title = "Downlink",
                                titleColor = DirectionColors.downlink(onDarkBackground = true),
                                labelColor = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
