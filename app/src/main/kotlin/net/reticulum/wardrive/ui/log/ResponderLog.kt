package net.reticulum.wardrive.ui.log

import net.reticulum.wardrive.data.model.LogEntry
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.WardriveSample
import java.util.Locale

/** How many rows the log keeps, same cap as the legacy in-memory list. */
const val LOG_LIMIT = 500

/**
 * A firmware-responder measurement as a log row. A reply carries the reported RSSI/SNR (drawn as bars)
 * plus the responder and round-trip time as text; a probe nobody answered is a "no reply" row.
 */
fun WardriveSample.toLogEntry(): LogEntry = LogEntry(
    timestampMs = timestampMs,
    lat = lat,
    lon = lon,
    mode = SendMode.RESPONDER,
    acknowledged = replied,
    // RSSI and SNR are drawn as bars, so the text line only carries what the bars do not.
    detail = if (!replied) null else listOfNotNull(
        responderId?.let { "responder " + String.format(Locale.ROOT, "%08x", it) },
        rttMs?.let { "$it ms" },
    ).joinToString(" · ").ifEmpty { null },
    rssiDbm = ulRssiDbm,
    snrDb = ulSnrDb,
    dlRssiDbm = dlRssiDbm,
    dlSnrDb = dlSnrDb,
)

/**
 * The text line of a firmware-responder row, shown under the RSSI/SNR bars so it reads like the status
 * card ("Last reply: responder ... · ... ms"): "Reply: responder 2d9fc114 · 702 ms", or "No reply".
 */
fun LogEntry.responderLine(): String =
    if (acknowledged == true) detail?.let { "Reply: $it" } ?: "Reply" else "No reply"

/** Legacy bot-mode entries and firmware-responder entries in one oldest-first list, capped at [LOG_LIMIT]. */
fun mergeLog(legacy: List<LogEntry>, responder: List<LogEntry>): List<LogEntry> =
    (legacy + responder).sortedBy { it.timestampMs }.takeLast(LOG_LIMIT)
