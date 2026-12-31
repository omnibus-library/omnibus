package com.omnibus.omnibus.data.libraries

import com.omnibus.omnibus.data.database.TestDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultLibrariesRepositoryFindByAddressTest {

    private val db = TestDatabase.inMemory()
    private val files = TestStorageFiles()

    @After
    fun tearDown() {
        db.close()
        files.delete()
    }

    // Which addresses match is SameServerAddressTest's; this proves the lookup reads the stored libraries through it.
    @Test
    fun issue371_tc23_findsTheLibraryWhoseAddressMatches() = runBlocking {
        val repository = files.librariesRepository(db, files.upgrade(db))
        val home = checkNotNull(repository.add("https://books.home.lan", activate = false))
        repository.add("http://10.0.0.12:3000", activate = true)
        val before = repository.getLibrariesFlow().first()

        assertEquals(home.id, repository.findByAddress("HTTPS://Books.Home.LAN/")?.id)
        assertNull(repository.findByAddress("https://other.lan"))
        assertEquals("finding should change nothing", before, repository.getLibrariesFlow().first())
    }
}
