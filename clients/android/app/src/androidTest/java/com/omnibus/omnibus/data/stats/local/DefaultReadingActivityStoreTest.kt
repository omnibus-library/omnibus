package com.omnibus.omnibus.data.stats.local

import com.omnibus.omnibus.data.database.TestDatabase
import com.omnibus.omnibus.data.database.countAll
import com.omnibus.omnibus.data.database.insertLibrary
import com.omnibus.omnibus.data.libraries.TestActiveLibrary
import com.omnibus.omnibus.data.stats.ReadingActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val ACTIVITY = ReadingActivity(
    lastDay = 20_527L,
    busiestDaySeconds = 14_400L,
    secondsByDay = mapOf(20_400L to 60L, 20_527L to 3_600L),
)

class DefaultReadingActivityStoreTest {

    private val db = TestDatabase.inMemory()
    private val activeLibrary = TestActiveLibrary()
    private val store = DefaultReadingActivityStore(activeLibrary, db.readingActivityDao())

    @After
    fun closeDatabase() {
        db.close()
    }

    /** A new active library signed in as [username], or with no username recorded when it is null. */
    private suspend fun signedIn(username: String? = "reader"): String {
        val libraryId = db.insertLibrary()
        if (username != null) db.librariesDao().setUsername(libraryId, username)
        activeLibrary.current = libraryId
        return libraryId
    }

    private suspend fun saveForCurrentAccount(activity: ReadingActivity = ACTIVITY) =
        store.save(checkNotNull(store.account()), activity)

    @Test
    fun readsBackWhatItSaved() = runBlocking {
        signedIn()

        saveForCurrentAccount()

        assertEquals(ACTIVITY, store.read())
    }

    @Test
    fun readsBackAnActivityWithNoActiveDays() = runBlocking {
        signedIn()
        val quiet = ReadingActivity(lastDay = 20_527L, busiestDaySeconds = 0L, secondsByDay = emptyMap())

        saveForCurrentAccount(quiet)

        assertEquals(quiet, store.read())
    }

    @Test
    fun keepsOnlyTheLatestSave() = runBlocking {
        signedIn()
        saveForCurrentAccount()
        val newer = ACTIVITY.copy(lastDay = ACTIVITY.lastDay + 1)

        saveForCurrentAccount(newer)

        assertEquals(newer, store.read())
        assertEquals(1, db.countAll("reading_activity"))
    }

    @Test
    fun keepsAUsersActivityWhenAnotherUserOfTheLibrarySaves() = runBlocking {
        val libraryId = signedIn(username = "first")
        saveForCurrentAccount()
        db.librariesDao().setUsername(libraryId, "second")
        saveForCurrentAccount(ACTIVITY.copy(lastDay = ACTIVITY.lastDay + 1))

        db.librariesDao().setUsername(libraryId, "first")

        assertEquals(ACTIVITY, store.read())
    }

    @Test
    fun readsNothingInAnotherLibrary() = runBlocking {
        signedIn(username = "reader")
        saveForCurrentAccount()

        signedIn(username = "reader")

        assertNull(store.read())
    }

    @Test
    fun readsNothingForAnotherUserOfTheLibrary() = runBlocking {
        val libraryId = signedIn(username = "first")
        saveForCurrentAccount()

        db.librariesDao().setUsername(libraryId, "second")

        assertNull(store.read())
    }

    @Test
    fun hasNoAccountWithoutAUsername() = runBlocking {
        signedIn(username = null)

        assertNull(store.account())
    }

    @Test
    fun hasNoAccountWithoutAnActiveLibrary() = runBlocking {
        assertNull(store.account())
    }

    @Test
    fun savesUnderTheAccountsLibraryAfterAnotherBecomesActive() = runBlocking {
        val asked = signedIn()
        val account = checkNotNull(store.account())
        signedIn()

        store.save(account, ACTIVITY)

        assertNull(store.read())
        activeLibrary.current = asked
        assertEquals(ACTIVITY, store.read())
    }

    @Test
    fun dropsASaveForALibraryThatWasRemoved() = runBlocking {
        val libraryId = signedIn()
        val account = checkNotNull(store.account())
        db.librariesDao().delete(libraryId)

        store.save(account, ACTIVITY)

        assertEquals(0, db.countAll("reading_activity"))
    }

    @Test
    fun deletingALibraryDeletesEveryUsersActivityInIt() = runBlocking {
        val removed = signedIn(username = "first")
        saveForCurrentAccount()
        db.librariesDao().setUsername(removed, "second")
        saveForCurrentAccount()
        val kept = signedIn()
        saveForCurrentAccount()

        db.librariesDao().delete(removed)

        assertEquals(1, db.countAll("reading_activity"))
        activeLibrary.current = kept
        assertEquals(ACTIVITY, store.read())
    }

    @Test
    fun readsARowItCannotDecodeAsAbsent() = runBlocking {
        signedIn()
        saveForCurrentAccount()

        db.openHelper.writableDatabase.execSQL("UPDATE reading_activity SET days = 'not json'")

        assertNull(store.read())
    }
}
