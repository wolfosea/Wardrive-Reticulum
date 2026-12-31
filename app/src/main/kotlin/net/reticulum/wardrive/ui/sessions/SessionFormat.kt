package net.reticulum.wardrive.ui.sessions

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Text for the Sessions list. Kept free of Android so the formats are unit-tested. */
object SessionFormat {
    fun start(startMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale).withZone(zone).format(Instant.ofEpochMilli(startMs))

    /** "35 s", "42 min", "1 h 05 min". */
    fun duration(startMs: Long, endMs: Long): String {
        val s = ((endMs - startMs).coerceAtLeast(0)) / 1000
        return when {
            s < 60 -> "$s s"
            s < 3600 -> "${s / 60} min"
            else -> "${s / 3600} h ${"%02d".format(Locale.ROOT, (s % 3600) / 60)} min"
        }
    }

    /** "120 probes, 104 replies". [total] includes the [unconfirmed] ones, which are shown apart. */
    fun counts(total: Int, replied: Int, unconfirmed: Int = 0): String {
        val probes = total - unconfirmed
        return "$probes ${if (probes == 1) "probe" else "probes"}, $replied ${if (replied == 1) "reply" else "replies"}" +
            if (unconfirmed > 0) ", $unconfirmed unconfirmed" else ""
    }
}
