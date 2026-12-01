package com.omnibus.omnibus.data.stats.local

import android.database.SQLException
import android.util.Log
import com.omnibus.omnibus.data.libraries.ActiveLibrary
import com.omnibus.omnibus.data.libraries.readFromActiveLibrary
import com.omnibus.omnibus.data.stats.ReadingActivity
import javax.inject.Inject
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** One signed-in user of one library: whose stats a load is for. */
data class ActivityAccount(val libraryId: String, val username: String)

/** The reading activity kept on the device. Nothing is thrown: a failed read is null and a failed write is dropped. */
interface ReadingActivityStore {

    /** The active library's account, or null when there is no active library or its username isn't known. */
    suspend fun account(): ActivityAccount?

    /** The activity saved for the active library's current account, or null when there is none that can be read. */
    suspend fun read(): ReadingActivity?

    /**
     * Saves [activity] as [account]'s, replacing only what that account had. Pass the account taken before the activity
     * was requested, so an answer is filed under the account that asked for it, even if that changes while it loads.
     */
    suspend fun save(account: ActivityAccount, activity: ReadingActivity)
}

/** The [ReadingActivityStore] in the Room database. */
class DefaultReadingActivityStore @Inject constructor(
    private val activeLibrary: ActiveLibrary,
    private val dao: ReadingActivityDao,
) : ReadingActivityStore {

    override suspend fun account(): ActivityAccount? = activeLibrary.readFromActiveLibrary(TAG) { libraryId ->
        dao.usernameOf(libraryId)?.let { ActivityAccount(libraryId, it) }
    }

    override suspend fun read(): ReadingActivity? =
        activeLibrary.readFromActiveLibrary(TAG) { libraryId -> dao.read(libraryId)?.toActivity() }

    override suspend fun save(account: ActivityAccount, activity: ReadingActivity) {
        try {
            dao.upsert(
                ReadingActivityEntity(
                    // The account's library, not whichever is active by now.
                    libraryId = account.libraryId,
                    username = account.username,
                    asOfDay = activity.lastDay,
                    busiestDaySeconds = activity.busiestDaySeconds,
                    days = Json.encodeToString(DaysSerializer, activity.secondsByDay),
                ),
            )
        } catch (error: SQLException) {
            // A library removed while its activity was on the way fails the foreign key, and lands here.
            Log.w(TAG, "Unable to save the reading activity", error)
        }
    }

    private fun ReadingActivityEntity.toActivity(): ReadingActivity? =
        try {
            ReadingActivity(
                lastDay = asOfDay,
                busiestDaySeconds = busiestDaySeconds,
                secondsByDay = Json.decodeFromString(DaysSerializer, days),
            )
        } catch (error: IllegalArgumentException) {
            // SerializationException is a subtype.
            Log.w(TAG, "Unable to decode the saved reading activity", error)
            null
        }

    private companion object {
        const val TAG = "ReadingActivityStore"
        val DaysSerializer = MapSerializer(Long.serializer(), Long.serializer())
    }
}
