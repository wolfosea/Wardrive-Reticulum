package net.reticulum.wardrive.data.model

data class LogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val lat: Double,
    val lon: Double,
    val mode: SendMode,
    val acknowledged: Boolean? = null,
    /** Extra line for the log row, e.g. the signal a firmware responder reported. */
    val detail: String? = null,
    /** Reading from a firmware responder's reply, drawn as signal bars in the log. Null for other modes and for "no reply". */
    val rssiDbm: Int? = null,
    val snrDb: Double? = null,
    /** What the phone's own radio measured for the reply (downlink), when it could be obtained. */
    val dlRssiDbm: Int? = null,
    val dlSnrDb: Double? = null,
    /** Node pings: every radio tried. See HeardRadio. */
    val radios: String? = null,
) {
    /**
     * Stable list key. The timestamp alone is not unique for firmware-responder rows: two responders
     * answering the same probe share its send time.
     */
    val key: String get() = "$timestampMs/${mode.name}/${detail.orEmpty()}"
}
