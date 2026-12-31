package com.omnibus.omnibus.data.audiobook.playback.media3

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.data.auth.local.AuthTokenStore
import com.omnibus.omnibus.data.cover.CoverImageResult
import com.omnibus.omnibus.data.cover.CoverRepository
import com.omnibus.omnibus.data.cover.CoverSize
import com.omnibus.omnibus.data.libraries.ActiveLibrary
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.LibraryError
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.network.AuthTokenProvider
import com.omnibus.omnibus.di.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class CarContinueListeningTest {
    private val fixture = CarContinueFixture(InstrumentationRegistry.getInstrumentation().targetContext)

    @After
    fun close() = fixture.source.close()

    // Scenario: android-auto-playback › Show the same audiobook cards as Home
    @Test
    fun carCardsFilterTheAlreadyLimitedHomeList() = awaitOnMain {
        fixture.result = RecentProgressResult.Success(
            listOf(
                resumePoint(1, ProgressFormat.Reading), resumePoint(2), resumePoint(2),
                resumePoint(3, ProgressFormat.Reading), resumePoint(4), resumePoint(5), resumePoint(6),
            ),
        )
        val items = requireNotNull(fixture.source.listing(0, 10, null).value)
        assertEquals(listOf("Book 2", "Book 4", "Book 5"), items.map { it.mediaMetadata.title.toString() })
        val metadata = items.first().mediaMetadata
        assertTrue(metadata.isPlayable == true)
        assertNotNull(metadata.artworkData)
        assertEquals(0.25, requireNotNull(metadata.extras).getDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE), 0.0)
        assertEquals(CarBookSelection("2", 102L), fixture.source.selection(items.first().mediaId))
    }

    // Scenario: android-auto-playback › Open Omnibus with no recent audiobooks
    @Test
    fun readingOnlyHistoryReturnsAnEmptyList() = awaitOnMain {
        fixture.result = RecentProgressResult.Success(listOf(resumePoint(1, ProgressFormat.Reading)))
        assertTrue(requireNotNull(fixture.source.listing(0, 10, null).value).isEmpty())
    }

    // Scenario: android-auto-playback › Continue Listening is unavailable
    @Test
    fun recentProgressFailureIsNotReportedAsAnEmptyLibrary() = awaitOnMain {
        fixture.result = RecentProgressResult.Failure(LibraryError.Http(503, null))
        val result = fixture.source.listing(0, 10, null)
        assertEquals(LibraryResult.RESULT_ERROR_IO, result.resultCode)
        assertNull(result.value)
    }

    // Scenario: android-auto-playback › Refresh after an account or library change
    // Scenario: android-auto-playback › Reject a stale entry
    @Test
    fun accountAndLibraryChangesInvalidatePreviouslyPublishedCards() = awaitOnMain {
        fun firstId(items: List<androidx.media3.common.MediaItem>?) = requireNotNull(items).single().mediaId
        val first = firstId(fixture.source.listing(0, 10, null).value)
        fixture.token.value = "next-test-account"
        assertNull(fixture.source.selection(first))
        val second = firstId(fixture.source.listing(0, 10, null).value)
        fixture.libraryId = "next-test-library"
        assertNull(fixture.source.selection(second))
        val third = firstId(fixture.source.listing(0, 10, null).value)
        fixture.token.value = null
        assertNull(fixture.source.selection(third))
        assertEquals(LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED, fixture.source.listing(0, 10, null).resultCode)
    }
}

/** Real car card mapping against a synthetic account, recent progress response, and cover source. */
internal class CarContinueFixture(context: Context) {
    var libraryId = "test-library"
    val token = MutableStateFlow<String?>("test-account")
    var result: RecentProgressResult = RecentProgressResult.Success(listOf(resumePoint(1)))

    private val account = object : AuthTokenStore, AuthTokenProvider {
        override val token = this@CarContinueFixture.token
        override suspend fun token() = token.value
        override suspend fun save(token: String) { this.token.value = token }
        override suspend fun clear() { token.value = null }
        override suspend fun invalidate() = clear()
    }

    val source = CarContinueListening(
        context,
        object : LibraryRepository by entryPoint(context).libraryRepository() {
            override fun getRecentProgressFlow(limit: Int) = flowOf(result)
        },
        object : ActiveLibrary { override suspend fun id() = libraryId },
        account,
        account,
        object : CoverRepository {
            override suspend fun thumbnail(uuid: String, size: CoverSize) = CoverImageResult.NotFound
            override suspend fun invalidate(uuid: String) = Unit
            override suspend fun clear() = Unit
        },
        TimeSource { 1_000L },
        Dispatchers.IO,
    )
}

private fun resumePoint(id: Long, format: ProgressFormat = ProgressFormat.Listening): ResumePoint {
    val title = "Book $id"
    val book = Book(
        id = id, uniqueIdentifier = id.toString(), filename = title, title = title, creators = emptyList(),
        coverUrl = null, accent = null, formats = listOf(if (format == ProgressFormat.Listening) "m4b" else "epub"),
        series = null, seriesIndex = null, hasPhysical = false, addedAt = null, lastInteractedAt = null, bookFiles = emptyList(),
    )
    val record = ProgressRecord(
        bookUuid = book.uuid, format = format, epubCfi = null, audioPositionSeconds = 25.0, progressPercent = 25.0,
        updatedAt = 1, clientUpdatedAt = null, bookFileId = 100 + id, totalDurationSeconds = 100.0, resolved = null,
    )
    return ResumePoint(record, book, audioPart = null, audioPartCount = null, playbackRate = null)
}
