package net.reticulum.wardrive.session

import net.reticulum.wardrive.rns.MiniMsgPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPrerequisitesTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun everythingInOrderMeansReadyAndNoMessages() {
        val p = SessionPrerequisites(airplaneMode = false, bluetoothOn = true, rnode = RnodeLink.ONLINE)
        assertTrue(p.ready); assertTrue(p.blockers().isEmpty())
    }

    @Test
    fun eachProblemGetsItsOwnMessage() {
        val all = SessionPrerequisites(true, false, RnodeLink.OFFLINE).blockers()
        assertEquals(3, all.size)
        assertTrue(all[0].startsWith("Flight mode")); assertTrue(all[1].startsWith("Bluetooth")); assertTrue(all[2].contains("RNode"))
        assertEquals(1, SessionPrerequisites(true, true, RnodeLink.ONLINE).blockers().size)
        assertEquals(1, SessionPrerequisites(false, false, RnodeLink.ONLINE).blockers().size)
        assertTrue(SessionPrerequisites(false, true, RnodeLink.NONE).blockers().single().contains("no RNode interface"))
    }

    @Test
    fun anUnknownRnodeNeverBlocks() {
        assertTrue(SessionPrerequisites(false, true, RnodeLink.UNKNOWN).ready)
    }

    @Test
    fun rnodeStateIsReadFromInterfaceStats() {
        fun stats(vararg ifs: Map<String, Any?>) = mapOf("interfaces" to ifs.toList())
        val rnodeUp = mapOf("name" to "RNode LoRa", "type" to "RNodeInterface", "status" to true)
        val rnodeDown = mapOf("name" to "RNode LoRa", "type" to "RNodeInterface", "status" to false)
        val other = mapOf("name" to "TCP", "type" to "BackboneInterface", "status" to true)
        assertEquals(RnodeLink.ONLINE, SessionPrerequisites.rnodeLinkFrom(stats(other, rnodeUp)))
        assertEquals(RnodeLink.OFFLINE, SessionPrerequisites.rnodeLinkFrom(stats(other, rnodeDown)))
        assertEquals(RnodeLink.NONE, SessionPrerequisites.rnodeLinkFrom(stats(other)))
        assertEquals(RnodeLink.NONE, SessionPrerequisites.rnodeLinkFrom(stats()))
        assertEquals(RnodeLink.UNKNOWN, SessionPrerequisites.rnodeLinkFrom(null))
        assertEquals(RnodeLink.UNKNOWN, SessionPrerequisites.rnodeLinkFrom("nope"))
        assertEquals(RnodeLink.UNKNOWN, SessionPrerequisites.rnodeLinkFrom(mapOf("x" to 1)))
    }

    @Test
    fun aRealInterfaceStatsReplyFromReticulumDecodesToTheRightState() {
        // produced by RNS 1.5.4's own umsgpack: one connected RNodeInterface (with nil, bin, float and int fields) and one AutoInterface that is down
        val reply = hex("84aa696e7465726661636573928aa46e616d65aa524e6f6465204c6f5261aa73686f72745f6e616d65a5524e6f6465a474797065ae524e6f6465496e74657266616365a6737461747573c3a3727862cd04d2a374786263a7636c69656e7473c0a762697472617465cd04b0ab6e6f6973655f666c6f6f72cbc056a00000000000ae696661635f7369676e6174757265c402010283a46e616d65a178a474797065ad4175746f496e74657266616365a6737461747573c2a372786205a374786206a3727373c0")
        val decoded = MiniMsgPack.decodeValue(reply) as Map<*, *>
        assertEquals(RnodeLink.ONLINE, SessionPrerequisites.rnodeLinkFrom(decoded))
        val first = (decoded["interfaces"] as List<*>)[0] as Map<*, *>
        assertEquals(1234, first["rxb"]); assertEquals(-90.5, first["noise_floor"]); assertEquals(null, first["clients"])
        assertEquals(listOf<Byte>(1, 2), (first["ifac_signature"] as ByteArray).toList())
        assertEquals("RNode LoRa", first["name"])
        // a backbone interface that is down and only that: no RNode at all
        val noRnode = hex("81aa696e74657266616365739183a46e616d65d92841414141414141414141414141414141414141414141414141414141414141414141414141414141a474797065b14261636b626f6e65496e74657266616365a6737461747573c2")
        assertEquals(RnodeLink.NONE, SessionPrerequisites.rnodeLinkFrom(MiniMsgPack.decodeValue(noRnode)))
        assertEquals(RnodeLink.NONE, SessionPrerequisites.rnodeLinkFrom(MiniMsgPack.decodeValue(hex("81aa696e746572666163657390"))))
    }

    @Test
    fun theSimpleGetRequestIsByteIdenticalToReticulums() {
        assertEquals("81a3676574af696e746572666163655f7374617473", MiniMsgPack.encodeSimpleGet("interface_stats").joinToString("") { "%02x".format(it) })
    }

    @Test
    fun truncatedOrHostileRepliesFailCleanlyInsteadOfAllocatingOrCrashing() {
        for (bad in listOf("c4ff01", "dbffffffff00", "dcffff", "92", "81a3676574")) {
            try { MiniMsgPack.decodeValue(hex(bad)); assertFalse("accepted $bad", true) } catch (_: RuntimeException) { }
        }
    }
}
