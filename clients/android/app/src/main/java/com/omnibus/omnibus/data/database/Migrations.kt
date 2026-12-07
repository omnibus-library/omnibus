package com.omnibus.omnibus.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds the `reading_activity` table. */
internal val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `reading_activity` (`library_id` TEXT NOT NULL, `username` TEXT NOT NULL, " +
                "`as_of_day` INTEGER NOT NULL, `busiest_day_seconds` INTEGER NOT NULL, `days` TEXT NOT NULL, " +
                "PRIMARY KEY(`library_id`, `username`), FOREIGN KEY(`library_id`) REFERENCES `libraries`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Drops the `reading_activity` table: stats are no longer kept on the device. */
internal val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `reading_activity`")
    }
}
