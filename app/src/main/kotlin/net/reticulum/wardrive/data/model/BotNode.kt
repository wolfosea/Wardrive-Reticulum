package net.reticulum.wardrive.data.model

/** A wardrive bot discovered via its `wardrive.collector` announce. */
data class BotNode(
    val collectorHash: String,
    val displayName: String?,
    val hopCount: Int,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    // From the most recent successful ping. Kept until the next ping, independent of the
    // transient ping-status line, which clears itself a while after each attempt.
    val lastPingRssi: Int? = null,
    val lastPingSnr: Float? = null,
    // When the above stats were captured — used to grey them out once they're too old
    // (or predate an app restart) to still represent current RF conditions.
    val lastPingAtMs: Long? = null,
)
