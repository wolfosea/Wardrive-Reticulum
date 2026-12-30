package net.reticulum.wardrive.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

// exportSchema is on so the migration SQL in Migrations.kt can be checked against what Room expects
// (see MigrationsTest). Schemas are written to app/schemas/ and should be committed.
@Database(
    entities = [BotNodeEntity::class, WardriveSampleEntity::class],
    version = 6,
    exportSchema = true,
)
abstract class WardriveDatabase : RoomDatabase() {
    abstract fun botNodeDao(): BotNodeDao
    abstract fun wardriveSampleDao(): WardriveSampleDao
}
