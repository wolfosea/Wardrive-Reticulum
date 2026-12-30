package net.reticulum.wardrive.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import net.reticulum.wardrive.data.model.BotNode

/** Room-persisted counterpart of [BotNode] — survives app restarts, unlike the old in-memory list. */
@Entity(tableName = "bot_nodes")
data class BotNodeEntity(
    @PrimaryKey val collectorHash: String,
    val displayName: String?,
    val hopCount: Int,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val lastPingRssi: Int? = null,
    val lastPingSnr: Float? = null,
    val lastPingAtMs: Long? = null,
)

fun BotNodeEntity.toModel() = BotNode(
    collectorHash = collectorHash,
    displayName = displayName,
    hopCount = hopCount,
    firstSeenMs = firstSeenMs,
    lastSeenMs = lastSeenMs,
    lastPingRssi = lastPingRssi,
    lastPingSnr = lastPingSnr,
    lastPingAtMs = lastPingAtMs,
)
