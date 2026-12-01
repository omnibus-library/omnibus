package com.omnibus.omnibus.data.stats.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import com.omnibus.omnibus.data.libraries.local.LibraryEntity

/**
 * A row of the `reading_activity` table: the reading activity last loaded for one username on one library. The key holds
 * both, because the activity is a user's own and a username only names someone within its library. Deleting the library
 * deletes its rows.
 *
 * @property username Who the activity was loaded for. It is only read back while the library is signed in to them.
 * @property asOfDay The chart's last day, in days since 1970-01-01.
 * @property days The chart's active days as a JSON object from day to seconds. They are only read and written together.
 */
@Entity(
    tableName = "reading_activity",
    primaryKeys = ["library_id", "username"],
    foreignKeys = [
        ForeignKey(
            entity = LibraryEntity::class,
            parentColumns = ["id"],
            childColumns = ["library_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReadingActivityEntity(
    @ColumnInfo(name = "library_id") val libraryId: String,
    val username: String,
    @ColumnInfo(name = "as_of_day") val asOfDay: Long,
    @ColumnInfo(name = "busiest_day_seconds") val busiestDaySeconds: Long,
    val days: String,
)
