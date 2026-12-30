package net.reticulum.wardrive.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The 2 -> 3 migration is hand-written SQL, and Room refuses to open a database whose schema
 * differs from the entities. This compares that SQL with the schema file Room exports at build
 * time, so a change to WardriveSampleEntity that forgets the migration fails here, not on a phone.
 */
class MigrationsTest {
    private fun schemaFile(version: Int) = File("schemas/net.reticulum.wardrive.data.local.WardriveDatabase/$version.json")

    /** Every createSql of the wardrive_samples entity (the table, then its indices), with Room's placeholder resolved. */
    private fun exportedStatements(version: Int): List<String> {
        val schemaFile = schemaFile(version)
        assertTrue("schema file missing: ${schemaFile.absolutePath}", schemaFile.exists())
        val text = schemaFile.readText()
        val start = text.indexOf("\"tableName\": \"wardrive_samples\"")
        assertTrue("wardrive_samples not in the exported schema", start >= 0)
        // the entity block ends where the next entity (or the end of the entities array) begins
        val end = text.indexOf("\"tableName\"", start + 10).let { if (it < 0) text.length else it }
        return Regex("\"createSql\": \"(.*)\"").findAll(text.substring(start, end))
            .map { it.groupValues[1].replace("\${TABLE_NAME}", WardriveSamplesSchema.TABLE) }
            .toList()
    }

    @Test
    fun migrationSqlMatchesTheSchemaRoomExpects() {
        assertEquals(exportedStatements(3), WardriveSamplesSchema.V3_STATEMENTS)
    }

    @Test
    fun currentSchemaMatchesWhatRoomExports() {
        assertEquals(exportedStatements(6), WardriveSamplesSchema.CURRENT_STATEMENTS)
    }

    @Test
    fun threeToFourMigrationOnlyAddsTheSourceColumn() {
        val v3 = WardriveSamplesSchema.V3_STATEMENTS[0]
        val v4 = WardriveSamplesSchema.V4_STATEMENTS[0]
        assertEquals(v3.removeSuffix(")") + ", `source` INTEGER NOT NULL DEFAULT 0)", v4)
        assertEquals(WardriveSamplesSchema.V3_STATEMENTS.drop(1), WardriveSamplesSchema.V4_STATEMENTS.drop(1))
    }
}
