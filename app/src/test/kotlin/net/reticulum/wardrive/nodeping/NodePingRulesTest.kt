package net.reticulum.wardrive.nodeping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NodePingRulesTest {
    private val lat = -33.87
    private val lon = 151.21

    @Test fun nothingIsSharedUntilHomeIsSet() {
        assertTrue(NodePingRules.withheld(lat, lon, null, null, 500))
    }

    @Test fun pointsNearHomeStayOnThePhone() {
        // 0.001 degrees of latitude is about 111 m.
        assertTrue(NodePingRules.withheld(lat + 0.004, lon, lat, lon, 500))
        assertFalse(NodePingRules.withheld(lat + 0.006, lon, lat, lon, 500))
    }

    @Test fun theRadiusHasAFloor() {
        assertTrue(NodePingRules.withheld(lat + 0.0015, lon, lat, lon, 0))
    }

    @Test fun hashesAreCleanedAndChecked() {
        val hash = "0123456789abcdef0123456789abcdef"
        assertEquals(hash, NodePingRules.cleanHash("<${hash.uppercase()}>\n"))
        assertNull(NodePingRules.cleanHash(hash.drop(1)))
        assertNull(NodePingRules.cleanHash("g".repeat(32)))
    }

    @Test fun resultFollowsWhoReplied() {
        assertEquals(PingResult.NONE, NodePingRules.result(nodeReplied = false, internetReplied = false))
        assertEquals(PingResult.RF, NodePingRules.result(nodeReplied = true, internetReplied = false))
        assertEquals(PingResult.INTERNET, NodePingRules.result(nodeReplied = false, internetReplied = true))
    }

    @Test fun heardOnlyWhenNothingAnswered() {
        assertEquals(PingResult.HEARD, NodePingRules.result(false, false, nodeHeard = true))
        assertEquals(PingResult.RF, NodePingRules.result(true, false, nodeHeard = true))
        assertEquals(PingResult.HEARD, NodePingRules.resultOf(NET_HEARD, replied = false))
    }

    @Test fun replyWaitFitsInsideTheAutoPingTime() {
        assertEquals(7, NodePingRules.replyWait(30, 10))
        assertEquals(27, NodePingRules.replyWait(30, 30))
        assertEquals(20, NodePingRules.replyWait(20, 60))
    }

    @Test fun squaresTakeTheBestResult() {
        assertEquals(PingResult.RF, NodePingRules.best(listOf(PingResult.NONE, PingResult.RF, PingResult.HEARD)))
        assertEquals(NodePingRules.square(-33.87, 151.21), NodePingRules.square(-33.8701, 151.2101))
    }

    @Test fun nodesThatAnsweredAndNearOnesArePingedBeforeFarOnes() {
        val ready = listOf("far1", "far2", "far3", "mine", "near")
        val hops = { h: String -> if (h == "near") 1 else 4 }
        val got = NodePingRules.targets(ready, mapOf("mine" to 1L), 0, hops = hops)
        assertEquals("mine", got.first())
        assertEquals(true, "near" in got || got.size == NodePingRules.TARGETS_PER_PING)
    }

    @Test fun internetInterfacesAreSpotted() {
        val on = mapOf("interfaces" to listOf(mapOf("type" to "TCPClientInterface", "status" to true)))
        val off = mapOf("interfaces" to listOf(mapOf("type" to "ColumbaRNodeInterface", "status" to true)))
        assertEquals(true, NodePingRules.hasInternetOn(on))
        assertEquals(false, NodePingRules.hasInternetOn(off))
    }

    @Test
    fun theSharedInstanceLinkIsNotInternet() {
        val stats = mapOf(
            "interfaces" to listOf(
                mapOf("name" to "Shared Instance[37428]", "type" to "TCPServerInterface", "status" to true),
                mapOf("name" to "TCPInterface[Shared Instance/127.0.0.1:37428]", "type" to "TCPClientInterface", "status" to true),
            ),
        )
        assertEquals(false, NodePingRules.hasInternetOn(stats))
    }

    @Test
    fun repeatersComeFromRadioPathsOnly() {
        val far = ByteArray(16) { 0x22 }
        val repeater = ByteArray(16) { 0x11 }
        fun row(via: ByteArray, on: String) = mapOf("hash" to far, "via" to via, "interface" to on)
        val table = listOf(
            row(repeater, "RNodeInterface[RNode 3]"),
            row(ByteArray(16) { 0x33 }, "BackboneInterface[hub]"),
            row(far, "RNodeInterface[RNode 3]"),
        )
        val found = NodePingRules.radioRepeaters(table)
        assertEquals(1, found.size)
        assertEquals("917fee821d7848b2d11723354c98662d", NodePingRules.probeHashFor(found[0]))
    }

    private fun hash(c: Char) = c.toString().repeat(32)

    @Test fun candidatesPutTheTypedNodeFirstAndSkipTheInternetOne() {
        val got = NodePingRules.candidates(
            manual = hash('a'),
            known = setOf(hash('b'), hash('c'), hash('d'), hash('a'), "junk"),
            internet = hash('d'),
            lastReply = mapOf(hash('c') to 5L),
        )
        assertEquals(listOf(hash('a'), hash('c'), hash('b')), got)
    }

    @Test fun everyNodeGetsATurn() {
        val items = listOf(1, 2, 3, 4, 5)
        assertEquals(items.toSet(), (0..4).flatMap { NodePingRules.takeTurns(items, it, 2) }.toSet())
        assertEquals(listOf(1, 2), NodePingRules.takeTurns(listOf(1, 2), 7, 3))
    }

    @Test fun targetsKeepRepliersAndTryOneOther() {
        val ready = listOf("a", "b", "c", "d", "e")
        val got = NodePingRules.targets(ready, mapOf("d" to 2L, "e" to 1L), turn = 0)
        assertEquals(listOf("d", "e", "a"), got)
    }

    @org.junit.Test fun askingPutsOnesThatWorkedFirst() {
        val asks = NodePingRules.askAbout(listOf("a"), listOf("a", "b", "c", "d"), 0)
        org.junit.Assert.assertEquals("a", asks.first())
        org.junit.Assert.assertEquals(3, asks.size)
        org.junit.Assert.assertEquals(asks.size, asks.distinct().size)
    }

    @org.junit.Test fun answererIsTheRepeaterOnTheRouteOrTheRadioItself() {
        val dest = "ab".repeat(16)
        org.junit.Assert.assertEquals(dest, NodePingRules.answerer(dest, null))
        org.junit.Assert.assertEquals(dest, NodePingRules.answerer(dest, ByteArray(16) { 0xab.toByte() }))
        val via = ByteArray(16) { 1 }
        org.junit.Assert.assertEquals(NodePingRules.probeHashFor(via), NodePingRules.answerer(dest, via))
    }

    @org.junit.Test fun nearbyMapRadiosGiveAddressesAndFarOnesDoNot() {
        val id = "01".repeat(16)
        val near = NodePingRules.MapRadio(-33.87, 151.21, "ab".repeat(16), id)
        val far = NodePingRules.MapRadio(-20.0, 140.0, "cd".repeat(16), null)
        org.junit.Assert.assertEquals(
            listOf(NodePingRules.probeHashFor(ByteArray(16) { 1 }), "ab".repeat(16)),
            NodePingRules.nearbyAddresses(listOf(far, near), -33.87, 151.21),
        )
    }
}
