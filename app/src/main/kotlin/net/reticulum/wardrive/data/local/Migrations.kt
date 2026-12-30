package net.reticulum.wardrive.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The SQL that creates the wardrive_samples table, exactly as Room expects it for schema version 3 ([V3_STATEMENTS], which the 2 -> 3 migration runs)
 * and for the current version ([CURRENT_STATEMENTS]).
 * Kept free of Android types so MigrationsTest can compare it with the exported schema file
 * (app/schemas/.../3.json) and fail the build if the entity and the migration ever drift apart.
 */
object WardriveSamplesSchema {
    const val TABLE = "wardrive_samples"

    val V3_STATEMENTS = listOf(
        "CREATE TABLE IF NOT EXISTS `wardrive_samples` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`timestampMs` INTEGER NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, `accuracyM` REAL, " +
            "`provider` TEXT, `session` INTEGER NOT NULL, `seq` INTEGER NOT NULL, `responderId` INTEGER, " +
            "`ulRssiDbm` INTEGER, `ulSnrDb` REAL, `txPowerDbm` INTEGER, `rttMs` INTEGER, `dlRssiDbm` INTEGER, " +
            "`dlSnrDb` REAL)",
        "CREATE INDEX IF NOT EXISTS `index_wardrive_samples_timestampMs` ON `wardrive_samples` (`timestampMs`)",
        "CREATE INDEX IF NOT EXISTS `index_wardrive_samples_lat_lon` ON `wardrive_samples` (`lat`, `lon`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_wardrive_samples_session_seq_responderId` " +
            "ON `wardrive_samples` (`session`, `seq`, `responderId`)",
    )

    /** Version 4 adds `source` as the last column, so the table SQL is the v3 one with it appended. */
    val V4_STATEMENTS = listOf(
        V3_STATEMENTS[0].removeSuffix(")") + ", `source` INTEGER NOT NULL DEFAULT 0)",
    ) + V3_STATEMENTS.drop(1)

    /** Version 5 adds the two node-ping columns. */
    val V5_STATEMENTS = listOf(
        V4_STATEMENTS[0].removeSuffix(")") +
            ", `net` INTEGER NOT NULL DEFAULT 0, `shared` INTEGER NOT NULL DEFAULT 0)",
    ) + V4_STATEMENTS.drop(1)

    /** Version 6 adds the radios heard by each node ping. */
    val CURRENT_STATEMENTS = listOf(V5_STATEMENTS[0].removeSuffix(")") + ", `radios` TEXT)") + V5_STATEMENTS.drop(1)
}

/**
 * Version 2 -> 3: adds the wardrive_samples table. bot_nodes is left untouched.
 *
 * Wardrive samples are the user's own measurements, unlike the disposable bot-announce cache, so
 * future schema changes must add a real migration here rather than rely on a destructive fallback.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        WardriveSamplesSchema.V3_STATEMENTS.forEach { db.execSQL(it) }
    }
}

/**
 * Version 3 -> 4: marks where each sample came from. Every existing row is treated as recorded:
 * rows imported before this version cannot be told apart, so they stay shareable.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `wardrive_samples` ADD COLUMN `source` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 4 -> 5: node pings need to know their kind and whether they reached the shared map. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `wardrive_samples` ADD COLUMN `net` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `wardrive_samples` ADD COLUMN `shared` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `wardrive_samples` ADD COLUMN `radios` TEXT")
    }
}
