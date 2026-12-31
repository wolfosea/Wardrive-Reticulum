package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.data.local.WardriveSampleEntity
import net.reticulum.wardrive.util.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPhase2Test {
    private val now = 1_800_000_000_000L
    private val withUplink = HeardRadio("aa".repeat(16), -90, 4.0, true, 1, -101, -6.5)

    private fun row(radios: List<HeardRadio>, result: PingResult = PingResult.RF) = PingRow.build(
        -33.87, 151.21, now, 1, 0, result,
        radios.firstOrNull { it.answered }?.let { Answered(it.hash, it.rssi, it.snr, 900L, true, it.ulRssi, it.ulSnr) }, radios,
    )

    @Test fun `stored radios keep uplink, with or without hops, and old text still reads`() {
        val noHops = withUplink.copy(hops = null)
        val plain = HeardRadio("bb".repeat(16), -80, 2.0, true)
        val list = listOf(withUplink, noHops, plain)
        assertEquals(list, HeardRadio.decode(HeardRadio.encode(list)))
        assertEquals("${plain.hash}|-80|2.0|1", HeardRadio.encode(listOf(plain)))
    }

    @Test fun `upload carries every radio that answered`() {
        val silent = HeardRadio("cc".repeat(16), null, null, false)
        val repeat = HeardRadio(REPEATER, -70, null, true)
        val p = PointPayload.of(row(listOf(withUplink, silent, repeat)), "me")
        assertEquals(-101, p["ulRssi"])
        assertEquals(-90, p["dlRssi"])
        val answers = p["answers"] as List<*>
        assertEquals(2, answers.size)
        assertEquals(mapOf("node" to "aaaaaaaa", "ulRssi" to -101, "ulSnr" to -6.5, "dlRssi" to -90, "dlSnr" to 4.0), answers[0])
        assertEquals(mapOf("dlRssi" to -70), answers[1])
    }

    @Test fun `a full batch stays under the server limit`() {
        val many = List(6) { HeardRadio("%032x".format(it), -128, -32.25, true, 1, -128, -32.25) }
        val body = MiniJson.toJson(mapOf("points" to List(100) { PointPayload.of(row(many), "\u00e9".repeat(24)) }))
        assertTrue("${body.length}", body.length < 64 * 1024)
    }

    @Test fun `a ping with no answers sends no signal fields`() {
        val p = PointPayload.of(row(emptyList(), PingResult.NONE), "me")
        assertFalse(p.keys.any { it.startsWith("ul") || it.startsWith("dl") || it == "answers" || it == "node" })
    }

    @Test fun `a targeted ping adds the repeater id and nothing else`() {
        val nonce = byteArrayOf(1, 2, 3, 4)
        val id = ByteArray(16) { 7 }
        assertEquals((LinkTest.ping(nonce) + id).toList(), LinkTest.ping(nonce, id).toList())
    }

    @Test fun `only a pong gives a nonce`() {
        val pong = byteArrayOf(1, 2, 9, 9, 9, 9) + ByteArray(20)
        assertEquals(listOf<Byte>(9, 9, 9, 9), LinkTest.nonceOf(pong)?.toList())
        assertNull(LinkTest.nonceOf(LinkTest.ping(byteArrayOf(1, 2, 3, 4))))
    }

    @Test fun `covered means a recent answer to this phone in this square`() {
        fun covered(r: WardriveSampleEntity, at: Long = now, target: String? = null) =
            Coverage.covered(listOf(r), -33.87, 151.21, at, target)
        val good = row(listOf(withUplink))
        assertTrue(covered(good))
        assertTrue(covered(good, target = withUplink.hash))
        assertFalse(covered(good, target = "dd".repeat(16)))
        assertFalse(covered(good, at = now + Coverage.RECENT_MS + 1))
        assertFalse(covered(good.copy(source = 1)))
        assertFalse(covered(good.copy(responderId = null)))
        assertFalse(covered(good.copy(lat = -33.9)))
    }
}
