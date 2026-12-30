package net.reticulum.wardrive.probe

import java.util.Locale

/** One line of the on-screen responder status. [warning] lines are drawn in a warning colour. */
data class StatusLine(val text: String, val warning: Boolean = false)

/** Turns a [ResponderStatus] into the text the status card shows. Kept free of Android so it is unit-tested. */
object ResponderStatusText {
    fun skipReason(reason: SkipReason): String = when (reason) {
        SkipReason.NO_FIX -> "Waiting for a GPS fix"
        SkipReason.STALE_FIX -> "GPS fix is too old"
        SkipReason.LOW_ACCURACY -> "GPS accuracy is too low"
        SkipReason.IMPLAUSIBLE_JUMP -> "Position jump rejected (possible GPS spoofing or jamming)"
        SkipReason.TOO_CLOSE -> "Waiting until you move"
    }

    /** A message for a manual probe that did not go out, or null when it did. */
    fun manualProbeMessage(result: ManualProbeResult): String? = when (result) {
        ManualProbeResult.Sent -> null
        is ManualProbeResult.Refused -> "Probe not sent: " + skipReason(result.reason).replaceFirstChar { it.lowercase() }
        ManualProbeResult.SendFailed -> "Probe could not be sent. Is your radio app running as the shared instance?"
    }

    fun lines(s: ResponderStatus): List<StatusLine> {
        val out = ArrayList<StatusLine>()

        // A probe only counts as "No reply" once its timeout has passed, so sent can exceed replied + lost.
        out += StatusLine("Sent ${s.sent} · Replied ${s.replied} · No reply ${s.lost}")
        if (s.paused) out += StatusLine("Paused · no probes are being sent", warning = true)

        // The RSSI/SNR of the last reply are drawn as bars by the card, so only the rest is text here.
        s.lastSample?.let { sample ->
            val who = sample.responderId?.let { "responder " + String.format(Locale.ROOT, "%08x", it) }
            val rtt = sample.rttMs?.let { "$it ms" }
            val detail = listOfNotNull(who, rtt).joinToString(" · ")
            if (detail.isNotEmpty()) out += StatusLine("Last reply: $detail")
        } ?: run {
            if (s.sent > 0 && s.replied == 0 && s.lost == 0) out += StatusLine("Waiting for a responder…")
        }

        if (s.responders.size > 1) out += StatusLine("${s.responders.size} responders heard")

        s.lastSkip?.let { out += StatusLine(skipReason(it), warning = true) }

        if (s.sendFailures > 0) {
            out += StatusLine("${s.sendFailures} probes could not be sent. Is your radio app running as the shared instance?", warning = true)
        }
        if (s.lost >= 3 && s.replied == 0) {
            out += StatusLine("No responder in range yet (or radio settings differ)", warning = true)
        }
        if (s.intervalMs > s.baseIntervalMs && s.intervalMs > 2_000) {
            out += StatusLine("Slowed to one probe every ${s.intervalMs / 1000} s (several late or lost replies in a row)", warning = true)
        }
        return out
    }
}
