package net.reticulum.wardrive.session

/** Whether the RNode behind the shared instance (Sideband) is usable right now. */
enum class RnodeLink {
    /** An RNode interface exists and is online. */
    ONLINE,
    /** An RNode interface exists but is not connected. */
    OFFLINE,
    /** The shared instance has no RNode interface at all. */
    NONE,
    /** Could not be checked (no RPC key set, instance unreachable, old Reticulum). Never blocks a session. */
    UNKNOWN,
}

/**
 * Things that must be true before a session can start, and the words for the ones that are not.
 *
 * A session needs a position fix (which the phone does not get in Flight mode), Bluetooth (the RNode
 * is paired to Sideband over Bluetooth) and a connected RNode. The RNode check only blocks when it
 * could really be seen to fail; an unknown state is not a reason to refuse.
 */
data class SessionPrerequisites(
    val airplaneMode: Boolean,
    val bluetoothOn: Boolean,
    val rnode: RnodeLink,
) {
    fun blockers(): List<String> = buildList {
        if (airplaneMode) add("Flight mode is on. Turn it off: the phone gets no position fix while it is on.")
        if (!bluetoothOn) add("Bluetooth is off. Turn it on so your radio app can reach the RNode.")
        when (rnode) {
            RnodeLink.OFFLINE -> add("The RNode is not connected. Connect it in your radio app first.")
            RnodeLink.NONE -> add("Your radio app has no RNode interface. Add and connect one first.")
            RnodeLink.ONLINE, RnodeLink.UNKNOWN -> Unit
        }
    }

    val ready: Boolean get() = blockers().isEmpty()

    companion object {
        /** Reads the RNode state from a decoded `interface_stats` reply (a map with an `interfaces` list). */
        fun rnodeLinkFrom(stats: Any?): RnodeLink {
            val interfaces = (stats as? Map<*, *>)?.get("interfaces") as? List<*> ?: return RnodeLink.UNKNOWN
            val rnodes = interfaces.mapNotNull { it as? Map<*, *> }.filter {
                (it["type"] as? String)?.contains("RNode", ignoreCase = true) == true
            }
            if (rnodes.isEmpty()) return RnodeLink.NONE
            return if (rnodes.any { it["status"] == true }) RnodeLink.ONLINE else RnodeLink.OFFLINE
        }
    }
}
