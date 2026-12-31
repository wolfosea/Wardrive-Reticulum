package net.reticulum.wardrive.community

import net.reticulum.wardrive.data.model.WardriveSample
import net.reticulum.wardrive.export.ExportFormat
import net.reticulum.wardrive.export.SampleExporter
import net.reticulum.wardrive.ui.map.Ruler
import net.reticulum.wardrive.ui.map.RulerPoint

/** How much of a session's two ends to hold back, so a shared route does not start and finish at someone's door. */
data class PrivacyOptions(val trimRadiusM: Int = DEFAULT_TRIM_M) {
    companion object {
        const val DEFAULT_TRIM_M = 500
        const val MAX_TRIM_M = 5_000
    }
}

/** One file to send. [rows] counts the samples inside [body]. */
class PlannedBatch(val fileName: String, val body: ByteArray, val rows: Int)

/**
 * What would be sent for one session, and what was held back.
 * [trimmed] rows fell inside the privacy radius; [dropped] maps a reason to rows left out here: ones the
 * server would have rejected anyway, so a few bad fixes cannot sink a whole file, and unconfirmed link
 * tests, which it would take for coverage holes.
 */
class UploadPlan(
    val batches: List<PlannedBatch>,
    val trimmed: Int,
    val dropped: Map<String, Int>,
    val skippedReason: String?,
) {
    val rows: Int get() = batches.sumOf { it.rows }
}

/**
 * Turns the samples of one recorded session into the files the community server accepts. Pure: it
 * decides nothing about whether sharing is allowed (the caller only passes recorded rows) and never
 * touches the network. The limits mirror `overlay_validate.Limits` on the server; the server stays the
 * authority, this only avoids sending what is certain to be refused.
 */
object UploadPlanner {
    const val MAX_ROWS = 20_000
    const val MAX_SPAN_MS = 60L * 86_400_000
    const val MAX_AGE_MS = 366L * 86_400_000
    const val FUTURE_SLACK_MS = 5L * 60_000
    const val MAX_ACCURACY_M = 50f
    /** Below this a session is not worth a batch (and counts against the daily batch quota). */
    const val MIN_ROWS = 5
    /** The server refuses bodies over 4 MiB; stay clear of it. */
    const val MAX_BODY_BYTES = 3_500_000

    fun plan(samples: List<WardriveSample>, privacy: PrivacyOptions, nowMs: Long): UploadPlan {
        if (samples.isEmpty()) return UploadPlan(emptyList(), 0, emptyMap(), "Nothing to send")
        val ordered = samples.sortedWith(compareBy({ it.timestampMs }, { it.seq }))

        // The privacy zone is measured from the session's own first and last position, before anything is
        // dropped, so removing a bad first fix does not move the zone.
        val trimmed = ArrayList<WardriveSample>(ordered.size)
        var trimCount = 0
        val radius = privacy.trimRadiusM.coerceIn(0, PrivacyOptions.MAX_TRIM_M)
        val first = ordered.first().let { RulerPoint(it.lat, it.lon) }
        val last = ordered.last().let { RulerPoint(it.lat, it.lon) }
        for (s in ordered) {
            val p = RulerPoint(s.lat, s.lon)
            if (radius > 0 && (Ruler.distanceMeters(p, first) <= radius || Ruler.distanceMeters(p, last) <= radius)) {
                trimCount++
            } else {
                trimmed.add(s)
            }
        }

        val dropped = LinkedHashMap<String, Int>()
        val kept = trimmed.filter { s ->
            val reason = when {
                s.unconfirmed -> "unconfirmed"
                s.accuracyM != null && s.accuracyM > MAX_ACCURACY_M -> "accuracy"
                s.timestampMs > nowMs + FUTURE_SLACK_MS -> "time_future"
                s.timestampMs < nowMs - MAX_AGE_MS -> "time_old"
                else -> null
            }
            if (reason != null) dropped.merge(reason, 1, Int::plus)
            reason == null
        }
        if (kept.size < MIN_ROWS) {
            val left = samples.size - kept.size
            val why = if (left > 0) " ($left of ${samples.size} left out)" else ""
            return UploadPlan(emptyList(), trimCount, dropped, "Only ${kept.size} usable entries$why; at least $MIN_ROWS are needed to share a session")
        }

        val batches = ArrayList<PlannedBatch>()
        val chunks = splitBySpanAndRows(kept)
        chunks.forEachIndexed { i, chunk ->
            val name = SampleExporter.fileName(ExportFormat.GEOJSON, chunk.first().timestampMs)
                .removeSuffix(".geojson").let { if (chunks.size > 1) "$it-p${i + 1}" else it } + ".geojson"
            addBatch(name, chunk, batches)
        }
        return UploadPlan(batches, trimCount, dropped, null)
    }

    private fun splitBySpanAndRows(rows: List<WardriveSample>): List<List<WardriveSample>> {
        val out = ArrayList<List<WardriveSample>>()
        var cur = ArrayList<WardriveSample>()
        for (s in rows) {
            if (cur.isNotEmpty() && (cur.size >= MAX_ROWS || s.timestampMs - cur.first().timestampMs > MAX_SPAN_MS)) {
                out.add(cur)
                cur = ArrayList()
            }
            cur.add(s)
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    /** Serialises a chunk; one that comes out too big for the server is halved until it fits. */
    private fun addBatch(name: String, chunk: List<WardriveSample>, out: MutableList<PlannedBatch>) {
        val body = StringBuilder().also { SampleExporter.write(ExportFormat.GEOJSON, chunk, it) }
            .toString().toByteArray(Charsets.UTF_8)
        if (body.size <= MAX_BODY_BYTES || chunk.size < 2) {
            out.add(PlannedBatch(name, body, chunk.size))
            return
        }
        val mid = chunk.size / 2
        addBatch(name.removeSuffix(".geojson") + "a.geojson", chunk.subList(0, mid), out)
        addBatch(name.removeSuffix(".geojson") + "b.geojson", chunk.subList(mid, chunk.size), out)
    }
}
