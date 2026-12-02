package com.omnibus.omnibus.data.stats.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

/** The `reading_activity` table, one row per library and username. */
@Dao
interface ReadingActivityDao {

    /** The username library [libraryId] is signed in to, or null when none is known or there is no such library. */
    @Query("SELECT username FROM libraries WHERE id = :libraryId")
    suspend fun usernameOf(libraryId: String): String?

    /** Library [libraryId]'s row, only when it was loaded for the username the library is signed in to now. */
    @Query(
        """
        SELECT a.* FROM reading_activity a JOIN libraries l ON l.id = a.library_id
        WHERE a.library_id = :libraryId AND a.username = l.username
        """,
    )
    suspend fun read(libraryId: String): ReadingActivityEntity?

    @Upsert
    suspend fun upsert(activity: ReadingActivityEntity)
}
