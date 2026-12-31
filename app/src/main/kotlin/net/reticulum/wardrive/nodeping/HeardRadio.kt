package net.reticulum.wardrive.nodeping

import java.util.Locale

/** One radio a ping was sent to: what came back, and how strongly the phone's radio heard it. */
data class HeardRadio(val hash: String, val rssi: Int?, val snr: Double?, val answered: Boolean, val hops: Int? = null) {
    val name: String get() = hash.take(8)

    fun describe(): String = if (!answered) "$name: no reply" else {
        "$name: downlink RSSI ${rssi?.let { "$it dBm" } ?: "not given"}, SNR ${snr?.let { "$it dB" } ?: "not given"}" +
            (hops?.let { ", route $it ${if (it == 1) "hop" else "hops"}" } ?: "")
    }

    companion object {
        fun encode(list: List<HeardRadio>): String? = list.takeIf { it.isNotEmpty() }?.joinToString(";") {
            String.format(Locale.ROOT, "%s|%s|%s|%d", it.hash, it.rssi ?: "", it.snr ?: "", if (it.answered) 1 else 0) +
                (it.hops?.let { h -> "|$h" } ?: "")
        }

        fun decode(text: String?): List<HeardRadio> = text.orEmpty().split(";").mapNotNull { part ->
            val f = part.split("|")
            if (f.size !in 4..5) null else
                HeardRadio(f[0], f[1].toIntOrNull(), f[2].toDoubleOrNull(), f[3] == "1", f.getOrNull(4)?.toIntOrNull())
        }
    }
}

val PingResult.words: String
    get() = when (this) {
        PingResult.INTERNET -> "RF + internet"
        PingResult.RF -> "RF link"
        PingResult.HEARD -> "Heard only"
        PingResult.NONE -> "No signal"
        PingResult.UNCONFIRMED -> "Unconfirmed"
    }
