package net.reticulum.wardrive.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineRegionMetaTest {
    private val meta = OfflineRegionMeta("Moscow \"centre\"", 55.752, 37.6175, 25, 0, 14, "https://tiles.openfreemap.org/styles/liberty", "g1", 1_790_000_000_123L)

    @Test
    fun roundTripsThroughTheRegionMetadataBytes() {
        assertEquals(meta, OfflineRegionMeta.decode(meta.encode()))
    }

    @Test
    fun unreadableMetadataDecodesToNullInsteadOfCrashing() {
        assertNull(OfflineRegionMeta.decode(null))
        assertNull(OfflineRegionMeta.decode("garbage".toByteArray()))
        assertNull(OfflineRegionMeta.decode("{\"name\":\"x\"}".toByteArray()))
    }
}
