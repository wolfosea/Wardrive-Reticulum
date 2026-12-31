package net.reticulum.wardrive.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import net.reticulum.wardrive.nodeping.NET_UNCONFIRMED

/**
 * One row of the Sessions list: a session id with the rows that share its [source]. Imported rows
 * that happen to carry a recorded session's id form their own entry instead of being merged in.
 */
data class SessionSummary(
    val session: Int,
    val source: Int,
    val sampleCount: Int,
    val repliedCount: Int,
    /** Link tests nobody answered: neither replies nor losses. */
    val unconfirmedCount: Int,
    val startMs: Long,
    val endMs: Long,
)

/** Database access for the local wardrive samples: store what the engine produces, read it back for the map. */
@Dao
interface WardriveSampleDao {
    /** Returns the new row id, or -1 if an identical (session, seq, responder) reply was already stored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sample: WardriveSampleEntity): Long

    /**
     * Fills in the downlink of an already stored reply. The row is written the moment the reply
     * arrives and the downlink follows when the RPC lookup returns, so a slow lookup never delays the
     * sample and a failed one costs only the downlink.
     */
    @Query(
        "UPDATE wardrive_samples SET dlRssiDbm = :rssiDbm, dlSnrDb = :snrDb " +
            "WHERE session = :session AND seq = :seq AND responderId = :responderId",
    )
    suspend fun setDownlink(session: Int, seq: Int, responderId: Int, rssiDbm: Int, snrDb: Double?): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(samples: List<WardriveSampleEntity>): List<Long>

    /**
     * True when an unanswered probe with this key is already stored. The unique index cannot catch these
     * (a NULL responderId never collides), so an import checks them here to stay idempotent.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM wardrive_samples WHERE session = :session AND seq = :seq AND responderId IS NULL)")
    suspend fun unansweredExists(session: Int, seq: Int): Boolean

    /** Probes a responder answered, for the heatmap. [responderId] null means "any responder". */
    @Query(
        "SELECT * FROM wardrive_samples " +
            "WHERE responderId IS NOT NULL AND timestampMs BETWEEN :fromMs AND :toMs " +
            "AND (:responderId IS NULL OR responderId = :responderId) " +
            "ORDER BY timestampMs",
    )
    suspend fun replied(fromMs: Long, toMs: Long, responderId: Int?): List<WardriveSampleEntity>

    /** Probes nobody answered: coverage holes. */
    @Query(
        "SELECT * FROM wardrive_samples " +
            "WHERE responderId IS NULL AND net <> $NET_UNCONFIRMED AND timestampMs BETWEEN :fromMs AND :toMs " +
            "ORDER BY timestampMs",
    )
    suspend fun unanswered(fromMs: Long, toMs: Long): List<WardriveSampleEntity>

    /** Every stored sample, oldest first, for export. */
    @Query("SELECT * FROM wardrive_samples ORDER BY timestampMs")
    suspend fun all(): List<WardriveSampleEntity>

    /** The newest [limit] samples, newest first, kept up to date as new ones arrive. */
    @Query("SELECT * FROM wardrive_samples ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<WardriveSampleEntity>>

    /** Distinct responders seen so far, so the map can offer a per-responder filter. */
    @Query("SELECT DISTINCT responderId FROM wardrive_samples WHERE responderId IS NOT NULL ORDER BY responderId")
    fun observeResponders(): Flow<List<Int>>

    /** Every session on the phone, newest first, for the Sessions screen. */
    @Query(
        "SELECT session, source, COUNT(*) AS sampleCount, " +
            "SUM(CASE WHEN responderId IS NOT NULL THEN 1 ELSE 0 END) AS repliedCount, " +
            "SUM(CASE WHEN net = $NET_UNCONFIRMED THEN 1 ELSE 0 END) AS unconfirmedCount, " +
            "MIN(timestampMs) AS startMs, MAX(timestampMs) AS endMs " +
            "FROM wardrive_samples GROUP BY session, source ORDER BY startMs DESC",
    )
    fun observeSessionSummaries(): Flow<List<SessionSummary>>

    /**
     * The rows of one session, oldest first, for export and upload. [source] is part of the key so a
     * recorded session can never pick up imported rows that share its id.
     */
    @Query("SELECT * FROM wardrive_samples WHERE session = :session AND source = :source ORDER BY timestampMs, seq")
    suspend fun forSession(session: Int, source: Int): List<WardriveSampleEntity>

    /** Removes one session's rows from this phone. Same key as [forSession]. Returns how many went. */
    @Query("DELETE FROM wardrive_samples WHERE session = :session AND source = :source")
    suspend fun deleteSession(session: Int, source: Int): Int

    @Query("SELECT COUNT(*) FROM wardrive_samples")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM wardrive_samples WHERE timestampMs < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long): Int

    @Query("DELETE FROM wardrive_samples")
    suspend fun deleteAll()

    @Query("DELETE FROM wardrive_samples WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** This phone's own answered node pings since [fromMs], for skipping squares already covered. */
    @Query("SELECT * FROM wardrive_samples WHERE net > 0 AND source = 0 AND responderId IS NOT NULL AND timestampMs >= :fromMs")
    suspend fun answeredSince(fromMs: Long): List<WardriveSampleEntity>

    /** Node pings for the map, kept up to date. */
    @Query("SELECT * FROM wardrive_samples WHERE net > 0 ORDER BY timestampMs DESC LIMIT 5000")
    fun observeNodePings(): Flow<List<WardriveSampleEntity>>

    /**
     * This phone's own node pings that have not been dealt with by the live map yet. Unconfirmed ones stay
     * on the phone: the map has no such result, and would count them as unanswered or refuse them.
     */
    @Query("SELECT * FROM wardrive_samples WHERE net > 0 AND net <> $NET_UNCONFIRMED AND shared = 0 AND source = 0 ORDER BY timestampMs LIMIT :limit")
    suspend fun unshared(limit: Int): List<WardriveSampleEntity>

    @Query("UPDATE wardrive_samples SET shared = :state WHERE id IN (:ids)")
    suspend fun setShared(ids: List<Long>, state: Int)
}
