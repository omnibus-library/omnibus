package com.omnibus.omnibus.data.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OmnibusDatabaseSchemaTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, OmnibusDatabase::class.java)

    @After
    fun deleteDatabase() {
        instrumentation.targetContext.deleteDatabase(DATABASE_NAME)
    }

    @Test
    fun matchesTheExportedVersion3Schema() = runBlocking {
        // The exported version 3 schema, written as Room creates it, then opened by the current code.
        helper.createDatabase(DATABASE_NAME, 3).close()
        val database = Room.databaseBuilder(instrumentation.targetContext, OmnibusDatabase::class.java, DATABASE_NAME)
            .build()

        val tables = mutableListOf<String>()
        database.openHelper.readableDatabase.query(
            """
            SELECT name FROM sqlite_master WHERE type = 'table'
                AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table')
            """,
        ).use { cursor ->
            while (cursor.moveToNext()) tables += cursor.getString(0)
        }
        database.close()

        assertEquals(EXPECTED_TABLES, tables.sorted())
    }

    @Test
    fun migratingFromVersion1MatchesTheExportedVersion3Schema() {
        helper.createDatabase(DATABASE_NAME, 1).close()

        // Throws when the migrated tables differ from the exported schema.
        helper.runMigrationsAndValidate(DATABASE_NAME, 3, true, *OmnibusDatabase.MIGRATIONS).close()
    }

    @Test
    fun migratingFromVersion2MatchesTheExportedVersion3Schema() {
        helper.createDatabase(DATABASE_NAME, 2).close()

        helper.runMigrationsAndValidate(DATABASE_NAME, 3, true, *OmnibusDatabase.MIGRATIONS).close()
    }

    @Test
    fun migratingFromVersion2DropsTheSavedReadingActivity() {
        helper.createDatabase(DATABASE_NAME, 2).use { database ->
            VERSION_1_ROWS.values.forEach { database.execSQL(it) }
            database.execSQL(READING_ACTIVITY_ROW)
        }

        helper.runMigrationsAndValidate(DATABASE_NAME, 3, true, *OmnibusDatabase.MIGRATIONS).use { database ->
            database.query("SELECT COUNT(*) FROM sqlite_master WHERE name = 'reading_activity'").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migratingFromVersion2KeepsEveryOtherRow() {
        helper.createDatabase(DATABASE_NAME, 2).use { database ->
            VERSION_1_ROWS.values.forEach { database.execSQL(it) }
            database.execSQL(READING_ACTIVITY_ROW)
        }

        helper.runMigrationsAndValidate(DATABASE_NAME, 3, true, *OmnibusDatabase.MIGRATIONS).use { database ->
            for (table in VERSION_1_ROWS.keys) {
                database.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    cursor.moveToFirst()
                    assertEquals("rows of $table", 1, cursor.getInt(0))
                }
            }
        }
    }

    @Test
    fun migratingFromVersion1KeepsEveryRow() {
        helper.createDatabase(DATABASE_NAME, 1).use { database ->
            VERSION_1_ROWS.values.forEach { database.execSQL(it) }
        }

        helper.runMigrationsAndValidate(DATABASE_NAME, 3, true, *OmnibusDatabase.MIGRATIONS).use { database ->
            for (table in VERSION_1_ROWS.keys) {
                database.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    cursor.moveToFirst()
                    assertEquals("rows of $table", 1, cursor.getInt(0))
                }
            }
        }
    }

    @Test
    fun theAppsDatabaseOpensAVersion1File() {
        helper.createDatabase(DATABASE_NAME, 1).close()
        val database = Room.databaseBuilder(instrumentation.targetContext, OmnibusDatabase::class.java, DATABASE_NAME)
            .addMigrations(*OmnibusDatabase.MIGRATIONS)
            .build()

        // Opening runs the migrations and checks the result.
        assertEquals(3, database.openHelper.writableDatabase.version)

        database.close()
    }

    private companion object {
        /** One row for each version 1 table, in an order its foreign keys allow. */
        val VERSION_1_ROWS = linkedMapOf(
            "libraries" to "INSERT INTO libraries (id, address, name, username, added_at, last_used_at, is_active) " +
                "VALUES ('lib', 'https://a.example', 'A', 'reader', 1, 2, 1)",
            "books" to "INSERT INTO books (id, library_id, book_uuid) VALUES (1, 'lib', 'book')",
            "reading_positions" to "INSERT INTO reading_positions (book_id, client_updated_at) VALUES (1, 3)",
            "listening_positions" to "INSERT INTO listening_positions " +
                "(book_id, position_seconds, book_file_id, client_updated_at) VALUES (1, 4.0, 5, 6)",
            "listening_sessions" to "INSERT INTO listening_sessions (client_id, book_id, queue_order, started_at, " +
                "ended_at, progress_units, utc_offset_minutes, time_zone) VALUES ('s', 1, 1, 7, 8, 9, 0, 'UTC')",
            "playback_rates" to "INSERT INTO playback_rates (book_id, rate) VALUES (1, 1.5)",
            "dismissed_resume_offers" to "INSERT INTO dismissed_resume_offers (book_id, source_clock) VALUES (1, 10)",
        )

        const val READING_ACTIVITY_ROW = "INSERT INTO reading_activity " +
            "(library_id, username, as_of_day, busiest_day_seconds, days) VALUES ('lib', 'reader', 1, 2, '{}')"

        const val DATABASE_NAME = "schema-test.db"

        val EXPECTED_TABLES = listOf(
            "books",
            "dismissed_resume_offers",
            "libraries",
            "listening_positions",
            "listening_sessions",
            "playback_rates",
            "reading_positions",
        )
    }
}
