package net.reticulum.wardrive.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * How full a signal bar is for a reading. Same ranges as the Bots screen and the web map's gauges,
 * so a given RSSI/SNR looks the same everywhere: RSSI -110..-30 dBm, SNR -20..+10 dB.
 */
object SignalScale {
    const val RSSI_MIN_DBM = -110
    const val RSSI_MAX_DBM = -30
    const val SNR_MIN_DB = -20.0
    const val SNR_MAX_DB = 10.0

    fun rssiFraction(dbm: Int): Float =
        ((dbm - RSSI_MIN_DBM).toFloat() / (RSSI_MAX_DBM - RSSI_MIN_DBM)).coerceIn(0f, 1f)

    fun snrFraction(db: Double): Float =
        ((db - SNR_MIN_DB) / (SNR_MAX_DB - SNR_MIN_DB)).toFloat().coerceIn(0f, 1f)
}

/**
 * Caption colours for the two directions, taken from the RNode's own LEDs: transmitting is blue and
 * receiving is green. Uplink is the RNode transmitting our probe (blue); downlink is receiving its reply
 * (green). The LEDs are pure (0,0,255) and (0,255,0), which are hard to read as text, so these are the
 * nearest legible shades, with darker ones for a light background.
 */
object DirectionColors {
    fun uplink(onDarkBackground: Boolean): Color = if (onDarkBackground) Color(0xFF64B5F6) else Color(0xFF1E88E5)
    fun downlink(onDarkBackground: Boolean): Color = if (onDarkBackground) Color(0xFF9CCC65) else Color(0xFF689F38)
}

/** Red, yellow, green: the gradient every signal gauge in the app and on the web map uses. */
val SignalGradient = listOf(Color(0xFFCC3333), Color(0xFFCCCC33), Color(0xFF33AA33))

/**
 * A small horizontal gauge: the red→yellow→green gradient is drawn across the whole bar width but
 * only the left [fraction] of it is shown, so a weak reading is red and a strong one reaches green.
 * The value is written on top. A null [fraction] (no reading) is an empty bar showing "-".
 *
 * The unfilled part is a dim translucent track rather than a colour-matched mask, so it works on
 * any background, including the half-transparent status card over the map.
 */
@Composable
fun SignalMeter(
    label: String,
    valueText: String?,
    fraction: Float?,
    modifier: Modifier = Modifier,
    barWidth: Dp = 64.dp,
    barHeight: Dp = 14.dp,
    labelColor: Color = Color.Unspecified,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = labelColor,
            modifier = Modifier.padding(end = 3.dp),
        )
        Box(
            modifier = Modifier
                .width(barWidth)
                .height(barHeight)
                .border(1.dp, Color(0xFF888888)),
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(Color.Gray.copy(alpha = 0.25f))
                if (fraction != null && fraction > 0f) {
                    drawRect(
                        brush = Brush.horizontalGradient(SignalGradient, startX = 0f, endX = size.width),
                        topLeft = Offset.Zero,
                        size = Size(size.width * fraction, size.height),
                    )
                }
            }
            Text(
                text = valueText ?: "-",
                modifier = Modifier.align(Alignment.Center),
                // A light outline keeps the number readable over red, yellow, green and the grey track alike.
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(Color.Black, Offset(0f, 0f), 4f),
                ),
                color = Color.White,
            )
        }
    }
}

/**
 * An RSSI bar and an SNR bar side by side. With a [title] ("Uplink" / "Downlink") the row says which
 * direction it measures, and the bars are a little narrower so two titled rows fit the status card.
 */
@Composable
fun RssiSnrMeters(
    rssiDbm: Int?,
    snrDb: Double?,
    modifier: Modifier = Modifier,
    labelColor: Color = Color.Unspecified,
    title: String? = null,
    titleColor: Color = labelColor,
) {
    val barWidth = if (title != null) 56.dp else 64.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = titleColor,
                modifier = Modifier.width(52.dp),
            )
        }
        SignalMeter("RSSI", rssiDbm?.let { "$it dBm" }, rssiDbm?.let(SignalScale::rssiFraction), barWidth = barWidth, labelColor = labelColor)
        SignalMeter(
            "SNR",
            snrDb?.let { String.format(java.util.Locale.ROOT, "%.1f dB", it) },
            snrDb?.let(SignalScale::snrFraction),
            barWidth = barWidth,
            labelColor = labelColor,
        )
    }
}
