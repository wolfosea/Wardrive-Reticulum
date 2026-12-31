package net.reticulum.wardrive.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import net.reticulum.wardrive.data.model.WardriveSample
import net.reticulum.wardrive.nodeping.NET_UNCONFIRMED

/**
 * One row of the local wardrive database: a probe the phone sent and what (if anything) the
 * firmware responder reported back. See [WardriveSample] for the meaning of each field.
 *
 * (session, seq, responderId) is unique so the same reply can never be stored twice. Rows for
 * unanswered probes have a null responderId, which SQLite treats as distinct, so they are not
 * deduplicated by that index (the engine only ever emits one per probe).
 */
@Entity(
    tableName = "wardrive_samples",
    indices = [
        Index(value = ["timestampMs"]),
        Index(value = ["lat", "lon"]),
        Index(value = ["session", "seq", "responderId"], unique = true),
    ],
)
data class WardriveSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float?,
    val provider: String?,
    val session: Int,
    val seq: Int,
    val responderId: Int?,
    val ulRssiDbm: Int?,
    val ulSnrDb: Double?,
    val txPowerDbm: Int?,
    val rttMs: Long?,
    val dlRssiDbm: Int?,
    val dlSnrDb: Double?,
    /**
     * Where the row came from: [SOURCE_RECORDED] by this phone's own session, [SOURCE_IMPORTED] from a
     * file. Only recorded rows may be shared to the community map; an imported file is somebody
     * else's data (or an old copy of your own) and would be republished under your token.
     */
    @ColumnInfo(defaultValue = "0") val source: Int = SOURCE_RECORDED,
    /** 0 for bot and firmware samples; for node pings, see NET_PINGED and the values after it. */
    @ColumnInfo(defaultValue = "0") val net: Int = 0,
    /** Live-map state of a node ping, see SHARE_PENDING. */
    @ColumnInfo(defaultValue = "0") val shared: Int = 0,
    /** Node pings: every radio tried, with its signal. See HeardRadio. */
    val radios: String? = null,
)

const val SOURCE_RECORDED = 0
const val SOURCE_IMPORTED = 1

fun WardriveSample.toEntity(source: Int = SOURCE_RECORDED) = WardriveSampleEntity(
    timestampMs = timestampMs,
    lat = lat,
    lon = lon,
    accuracyM = accuracyM,
    provider = provider,
    session = session,
    seq = seq,
    responderId = responderId,
    ulRssiDbm = ulRssiDbm,
    ulSnrDb = ulSnrDb,
    txPowerDbm = txPowerDbm,
    rttMs = rttMs,
    dlRssiDbm = dlRssiDbm,
    dlSnrDb = dlSnrDb,
    source = source,
)

fun WardriveSampleEntity.toModel() = WardriveSample(
    unconfirmed = net == NET_UNCONFIRMED,
    timestampMs = timestampMs,
    lat = lat,
    lon = lon,
    accuracyM = accuracyM,
    provider = provider,
    session = session,
    seq = seq,
    responderId = responderId,
    ulRssiDbm = ulRssiDbm,
    ulSnrDb = ulSnrDb,
    txPowerDbm = txPowerDbm,
    rttMs = rttMs,
    dlRssiDbm = dlRssiDbm,
    dlSnrDb = dlSnrDb,
)
