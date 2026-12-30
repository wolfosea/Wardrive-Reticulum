package net.reticulum.wardrive.data.model

data class WardriveSettings(
    val botHashes: List<String> = emptyList(),
    val botAddressMode: BotAddressMode = BotAddressMode.MANUAL,
    val activeBotHash: String = "",
    val announceIntervalSecs: Int = 30,
    val sendMode: SendMode = SendMode.NODE,
    val sharedInstancePort: Int = 37428,
    val mapStyleUrl: String = "https://tiles.openfreemap.org/styles/liberty",
    val smartUpdates: Boolean = true,
    val smartUpdatesMinDistanceMeters: Int = 20,
    /**
     * Seconds between probes in firmware-responder mode. Each probe and its reply take ~0.3 s of
     * channel airtime at SF8, so 1 s would keep the channel ~31% busy; 10 s is ~3%.
     */
    val responderIntervalSecs: Int = 10,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val botMapUrl: String = "",
    val beaconFeedbackEnabled: Boolean = true,
    /** Played when a probe or beacon goes out: a system sound's URI, [BuiltInBeeps.OUTGOING], or empty for none. */
    val beaconSoundUri: String = BuiltInBeeps.OUTGOING,
    /** Played when a reply comes in: a system sound's URI, [BuiltInBeeps.INCOMING], or empty for none. */
    val replySoundUri: String = BuiltInBeeps.INCOMING,
    /** Played when a probe times out unanswered (firmware-responder mode): a system sound's URI, [BuiltInBeeps.NO_REPLY], or empty for none. */
    val noReplySoundUri: String = BuiltInBeeps.NO_REPLY,
    val beaconVibrate: Boolean = false,
    val pingTimeoutSecs: Int = 30,
    val pathRequestTimeoutSecs: Int = 15,
    // Advanced/expert-only: enables real downlink RSSI/SNR for probe mode by querying the
    // shared instance's authenticated RPC control port directly (see docs/RPC_KEY.md for how
    // to obtain this value — it isn't derivable without root access to the shared instance's
    // own private transport identity, so this is not something most users will configure).
    val sharedInstanceRpcKey: String = "",
    val sharedInstanceRpcPort: Int = 37429,
) {
    /** Bot collector hashes actually used for packet/probe sends, resolved per [botAddressMode]. */
    fun effectiveBotHashes(): List<String> = when (botAddressMode) {
        BotAddressMode.AUTOMATIC -> activeBotHash.trim().takeIf { it.isNotBlank() }?.let { listOf(it) } ?: emptyList()
        BotAddressMode.MANUAL -> botHashes
    }
}

/**
 * ANNOUNCE/PACKET/PROBE talk to a Python bot through the shared instance. RESPONDER talks to RNodes
 * running the firmware wardrive responder instead: no bot, and the measurements are stored on the
 * phone. Kept last so stored settings (which hold the enum name) stay valid.
 */
enum class SendMode { ANNOUNCE, PACKET, PROBE, RESPONDER, NODE }

/** Human-readable name for the mode picker and notifications. */
val SendMode.label: String
    get() = when (this) {
        SendMode.ANNOUNCE -> "Announce"
        SendMode.PACKET -> "Packet"
        SendMode.PROBE -> "Probe"
        SendMode.RESPONDER -> "Firmware responder"
        SendMode.NODE -> "Wardrive"
    }

enum class ThemeMode { LIGHT, DARK, SYSTEM }

enum class BotAddressMode { MANUAL, AUTOMATIC }
