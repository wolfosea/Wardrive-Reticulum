package net.reticulum.wardrive.offline

import java.io.File
import java.util.Locale

/** How much room map tiles take on this phone, and how to say so. */
object OfflineStorage {
    /** MapLibre keeps downloaded regions and the browse cache in one SQLite file, plus journal/WAL siblings. */
    fun databaseFiles(resourcesDir: File): List<File> =
        listOf("mbgl-offline.db", "mbgl-offline.db-journal", "mbgl-offline.db-wal", "mbgl-offline.db-shm").map { File(resourcesDir, it) }

    /** Bytes in the tile database files plus the saved offline styles folder. */
    fun usedBytes(resourcesDir: File, stylesDir: File): Long =
        databaseFiles(resourcesDir).sumOf { if (it.isFile) it.length() else 0L } + folderBytes(stylesDir)

    fun folderBytes(dir: File): Long =
        if (!dir.isDirectory) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun deleteStyles(stylesDir: File) {
        if (stylesDir.isDirectory) stylesDir.deleteRecursively()
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0)
        return when {
            b < 1024 -> "$b B"
            b < 1024L * 1024 -> String.format(Locale.ROOT, "%.0f KB", b / 1024.0)
            b < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", b / (1024.0 * 1024))
            else -> String.format(Locale.ROOT, "%.2f GB", b / (1024.0 * 1024 * 1024))
        }
    }

    fun summary(usedBytes: Long, regionGroups: Int): String {
        val regions = if (regionGroups == 1) "1 downloaded area" else "$regionGroups downloaded areas"
        return "${formatBytes(usedBytes)} used by map tiles ($regions)"
    }
}
