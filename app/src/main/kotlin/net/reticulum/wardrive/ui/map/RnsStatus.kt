package net.reticulum.wardrive.ui.map

enum class RnsDot { GREEN, ORANGE, GRAY }

data class RnsStatus(val label: String, val dot: RnsDot)

/**
 * What the map's status chip says about Reticulum.
 *
 * During a session it describes the app's own connection to the shared instance (Sideband/Columba).
 * Between sessions the app deliberately has no connection, so "disconnected" would be misleading: it
 * says whether a shared instance is reachable instead. Every state uses the same "Shared instance ..."
 * wording so the chip reads consistently as it moves from ready to connected. [sharedInstanceAvailable] is null until the first check.
 */
fun rnsStatus(
    sessionActive: Boolean,
    connected: Boolean,
    sharedInstance: Boolean,
    sharedInstanceAvailable: Boolean?,
): RnsStatus = when {
    sessionActive -> when {
        !connected -> RnsStatus("Shared instance disconnected", RnsDot.GRAY)
        sharedInstance -> RnsStatus("Shared instance connected", RnsDot.GREEN)
        else -> RnsStatus("Shared instance connecting…", RnsDot.ORANGE)
    }
    sharedInstanceAvailable == true -> RnsStatus("Shared instance ready", RnsDot.GREEN)
    sharedInstanceAvailable == false -> RnsStatus("No shared instance", RnsDot.GRAY)
    else -> RnsStatus("Checking RNS…", RnsDot.GRAY)
}
