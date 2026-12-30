package net.reticulum.wardrive.rns

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import network.reticulum.common.DestinationDirection
import network.reticulum.common.DestinationType
import network.reticulum.destination.Destination
import network.reticulum.identity.Identity
import network.reticulum.transport.Transport
import network.reticulum.lxmf.DeliveryMethod
import network.reticulum.lxmf.LXMRouter
import network.reticulum.lxmf.LXMessage
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class BotStatus(
    val pointCount: Int = 0,
    val lastSeen: String = "never",
)

@Singleton
class WardriveLxmfManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var router: LXMRouter? = null
    private var lxmfIdentity: Identity? = null
    private var deliveryDest: Destination? = null
    private var scope: CoroutineScope? = null

    private val _botStatus = MutableStateFlow(BotStatus())
    val botStatus: StateFlow<BotStatus> = _botStatus.asStateFlow()

    private val _pingResult = MutableStateFlow<String?>(null)
    val pingResult: StateFlow<String?> = _pingResult.asStateFlow()

    fun start() {
        if (router != null) return
        val storageDir = File(context.filesDir, "lxmf").absolutePath
        val identityFile = File(context.filesDir, "reticulum/wardrive_lxmf_identity")
        lxmfIdentity = runCatching {
            if (identityFile.exists()) Identity.fromFile(identityFile.absolutePath)
            else Identity.create().also { it.toFile(identityFile.absolutePath) }
        }.getOrNull() ?: return

        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val r = runCatching {
            LXMRouter(identity = lxmfIdentity!!, storagePath = storageDir, autopeer = false).also { it.start() }
        }.getOrNull() ?: return

        deliveryDest = runCatching { r.registerDeliveryIdentity(lxmfIdentity!!) }.getOrNull()
        runCatching { deliveryDest?.announce() }

        r.registerDeliveryCallback { message ->
            val text = message.content ?: return@registerDeliveryCallback
            if (text.startsWith("Pong!")) {
                _pingResult.value = text
            } else {
                parseStatusResponse(text)
            }
        }
        router = r
    }

    fun stop() {
        router?.stop()
        router = null
        deliveryDest = null
        lxmfIdentity = null
        scope?.cancel()
        scope = null
    }

    suspend fun waitForBotPath(botHashHex: String, onProgress: (Int) -> Unit): Boolean {
        val botHash = runCatching { botHashHex.trim().hexToByteArray() }.getOrNull() ?: return false
        var waited = 0
        while (waited < 15) {
            if (Identity.recall(botHash) != null) return true
            runCatching { Transport.requestPath(botHash) }
            onProgress(waited)
            delay(1_000L)
            waited++
        }
        return Identity.recall(botHash) != null
    }

    fun pingBot(botHashHex: String) {
        sendCommand(botHashHex, "ping")
    }

    fun failPing(reason: String) {
        _pingResult.value = reason
    }

    fun queryBotStatus(botHashHex: String) {
        sendCommand(botHashHex, "status")
    }

    fun clearPingResult() {
        _pingResult.value = null
    }

    private fun sendCommand(botHashHex: String, command: String) {
        val r = router ?: return
        val src = deliveryDest ?: return
        val sc = scope ?: return
        val botHash = runCatching { botHashHex.trim().hexToByteArray() }.getOrNull() ?: return
        val botIdentity = Identity.recall(botHash) ?: return
        val botDest = Destination.create(
            identity = botIdentity,
            direction = DestinationDirection.OUT,
            type = DestinationType.SINGLE,
            appName = "lxmf",
            "delivery",
        )
        val msg = LXMessage.create(
            destination = botDest,
            source = src,
            title = "",
            content = command,
            desiredMethod = DeliveryMethod.DIRECT,
        )
        sc.launch {
            // Ensure a path to the LXMF delivery destination is known before sending
            if (!runCatching { Transport.hasPath(botDest.hash) }.getOrDefault(false)) {
                runCatching { Transport.requestPath(botDest.hash) }
                repeat(10) {
                    delay(500L)
                    if (runCatching { Transport.hasPath(botDest.hash) }.getOrDefault(false)) return@repeat
                }
            }
            runCatching { r.handleOutbound(msg) }
        }
    }

    private fun parseStatusResponse(text: String) {
        val count = Regex("""Points recorded:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val last = Regex("""Last beacon:\s*(.+)""").find(text)?.groupValues?.get(1)?.trim() ?: "never"
        _botStatus.value = BotStatus(pointCount = count, lastSeen = last)
    }
}

private fun String.hexToByteArray(): ByteArray {
    val s = replace("<", "").replace(">", "").replace(" ", "")
    check(s.length % 2 == 0) { "Odd-length hex string" }
    return ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
