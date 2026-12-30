package net.reticulum.wardrive.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BotNodeDao {
    @Query("SELECT * FROM bot_nodes ORDER BY hopCount ASC")
    fun observeAll(): Flow<List<BotNodeEntity>>

    @Query("SELECT * FROM bot_nodes WHERE collectorHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): BotNodeEntity?

    @Upsert
    suspend fun upsert(node: BotNodeEntity)

    @Query("DELETE FROM bot_nodes WHERE collectorHash = :hash")
    suspend fun deleteByHash(hash: String)

    @Query("UPDATE bot_nodes SET lastPingRssi = :rssi, lastPingSnr = :snr, lastPingAtMs = :atMs WHERE collectorHash = :hash")
    suspend fun updatePingStats(hash: String, rssi: Int?, snr: Float?, atMs: Long)
}
