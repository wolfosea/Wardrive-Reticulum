package net.reticulum.wardrive.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun sumsTheDatabaseFilesAndTheStylesFolder() {
        val res = tmp.newFolder("res"); val styles = File(res, "offline_styles").apply { mkdirs() }
        File(res, "mbgl-offline.db").writeBytes(ByteArray(1000))
        File(res, "mbgl-offline.db-wal").writeBytes(ByteArray(200))
        File(res, "other.txt").writeBytes(ByteArray(5000))            // not ours: ignored
        File(styles, "a.json").writeBytes(ByteArray(30))
        File(styles, "b.json").writeBytes(ByteArray(70))
        assertEquals(1300L, OfflineStorage.usedBytes(res, styles))
    }

    @Test
    fun missingFilesCountAsZeroAndDeleteRemovesTheStyles() {
        val res = tmp.newFolder("empty"); val styles = File(res, "offline_styles")
        assertEquals(0L, OfflineStorage.usedBytes(res, styles))
        styles.mkdirs(); File(styles, "x.json").writeText("{}")
        OfflineStorage.deleteStyles(styles)
        assertFalse(styles.exists())
        OfflineStorage.deleteStyles(styles)                              // second time is harmless
    }

    @Test
    fun formatsSizesAndTheSummaryLine() {
        assertEquals("0 B", OfflineStorage.formatBytes(0))
        assertEquals("512 B", OfflineStorage.formatBytes(512))
        assertEquals("2 KB", OfflineStorage.formatBytes(2048))
        assertEquals("1.5 MB", OfflineStorage.formatBytes(1_572_864))
        assertEquals("2.00 GB", OfflineStorage.formatBytes(2L * 1024 * 1024 * 1024))
        assertEquals("1.5 MB used by map tiles (1 downloaded area)", OfflineStorage.summary(1_572_864, 1))
        assertEquals("0 B used by map tiles (0 downloaded areas)", OfflineStorage.summary(0, 0))
    }
}
