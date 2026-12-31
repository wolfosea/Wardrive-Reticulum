package net.reticulum.wardrive.nodeping

data class NodePingStatus(
    val sent: Int = 0,
    val replied: Int = 0,
    /** Pings that say something about coverage and got no answer. Never includes [unconfirmed] ones. */
    val lost: Int = 0,
    val message: String = "",
    /** This session's results, for the small counters on the map. */
    val net: Int = 0,
    val rf: Int = 0,
    val heardOnly: Int = 0,
    val none: Int = 0,
    val unconfirmed: Int = 0,
    /** The radios pinged this session, the most recent six, each with its latest result. */
    val radios: List<HeardRadio> = emptyList(),
    val lastRssiDbm: Int? = null,
    /** Phone uptime, in ms, of the last ping sent and of the next timed one. 0 when there is none. */
    val pingedAtMs: Long = 0,
    val nextPingAtMs: Long = 0,
    /** Auto-ping is holding back until you move away from where you already pinged. */
    val waitingToMove: Boolean = false,
) {
    /** The totals with one more finished ping in them. */
    fun counted(result: PingResult): NodePingStatus = copy(
        sent = sent + 1,
        net = net + if (result == PingResult.INTERNET) 1 else 0,
        rf = rf + if (result == PingResult.RF) 1 else 0,
        heardOnly = heardOnly + if (result == PingResult.HEARD) 1 else 0,
        none = none + if (result == PingResult.NONE) 1 else 0,
        unconfirmed = unconfirmed + if (result == PingResult.UNCONFIRMED) 1 else 0,
        replied = replied + if (result == PingResult.INTERNET || result == PingResult.RF) 1 else 0,
        lost = lost + if (result == PingResult.HEARD || result == PingResult.NONE) 1 else 0,
    )

    /** "3 replies of 5 pings", with unconfirmed link tests counted apart. */
    fun totals(): String =
        "$replied replies of ${sent - unconfirmed} pings" + if (unconfirmed > 0) ", $unconfirmed unconfirmed" else ""
}
