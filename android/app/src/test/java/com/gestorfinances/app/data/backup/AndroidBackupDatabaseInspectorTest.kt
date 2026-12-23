package com.gestorfinances.app.data.backup

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.gestorfinances.app.data.db.GestorDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidBackupDatabaseInspectorTest {
    @Test
    fun budgetFieldsAreOnlyRequiredFromV24() {
        for ((table, column) in mapOf("budgets" to "saving_target_cents", "budget_versions" to "saving_target_cents",
            "templates" to "expected_refund_cents")) {
            assertFalse(column in BackupSchemaShape.requiredColumns(23)[table].orEmpty())
            assertTrue(column in BackupSchemaShape.requiredColumns(24).getValue(table))
        }
    }


    @Test
    fun aBackupFromBeforeAnObjectExistedIsStillComplete() {
        val v21 = BackupSchemaShape.REQUIRED_APP_OBJECTS - "budget_versions"
        assertTrue(BackupSchemaShape.hasRequiredObjects(v21, schemaVersion = 21))
        // The same shape claiming the current version is incomplete, and so is one missing an old table.
        assertFalse(BackupSchemaShape.hasRequiredObjects(v21, schemaVersion = 22))
        assertFalse(BackupSchemaShape.hasRequiredObjects(v21 - "budgets", schemaVersion = 21))
        assertFalse(BackupSchemaShape.hasRequiredObjects(v21, schemaVersion = null))
    }

    @Test
    fun requiredAppObjectsMatchesFreshlyCreatedSchema() {
        // Drift guard (matches MigrationTest's pattern): REQUIRED_APP_OBJECTS is a hand-maintained
        // last-line-of-defense list used to reject a backup file that declares the current schema
        // version but is structurally incomplete. If a future migration adds a table/view and this
        // list isn't updated, a genuinely corrupted backup could slip past validation — fail CI
        // instead by diffing the constant against what GestorDatabase.Schema.create() actually
        // produces.
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        GestorDatabase.Schema.create(driver)

        val actualObjects = mutableSetOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "SELECT name FROM sqlite_master WHERE type IN ('table','view')",
            mapper = { cursor ->
                while (cursor.next().value) {
                    actualObjects += cursor.getString(0)!!
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )

        assertEquals(
            "BackupSchemaShape.REQUIRED_APP_OBJECTS is out of sync with the tables/" +
                "views a fresh GestorDatabase.Schema.create() actually produces — update the " +
                "REQUIRED_APP_OBJECTS constant (and its duplicate in " +
                "tools/convert_legacy_json_backup.py) to match shared/schema/schema.sql",
            actualObjects.toSortedSet(),
            BackupSchemaShape.REQUIRED_APP_OBJECTS.toSortedSet(),
        )
    }
}
