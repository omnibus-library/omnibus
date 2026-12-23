package com.omnibus.omnibus.data.clubs

import android.util.Log
import com.omnibus.omnibus.data.clubs.remote.ClubDto
import com.omnibus.omnibus.data.clubs.remote.ClubsJson
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.network.OmnibusHttpClient
import com.omnibus.omnibus.di.IoDispatcher
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Where one member is in a club's current book.
 *
 * @property percent How far through the book, 0 to 100, or null when no position is known.
 */
data class ClubMember(val userId: Long, val percent: Int?)

/**
 * A club the reader belongs to.
 *
 * @property currentBook The book the club is reading, or null between books.
 * @property progress Where each member is in [currentBook], empty when it has none.
 */
data class Club(
    val id: Long,
    val name: String,
    val memberCount: Long,
    val currentBook: Book?,
    val progress: List<ClubMember>,
)

/** The outcome of reading the reader's clubs. */
sealed interface ClubsResult {
    data class Success(val clubs: List<Club>) : ClubsResult

    /** An admin has turned clubs off: the server answered 403 with the body `clubs_disabled`. */
    data object Disabled : ClubsResult

    /** No server is saved, so nothing was asked. */
    data object NoServer : ClubsResult

    data class Failure(val error: ClubsError) : ClubsResult
}

/** Why reading the clubs failed. A failure is never taken to mean clubs are off. */
sealed interface ClubsError {
    /** The server could not be reached. */
    data object Unreachable : ClubsError

    /** The server answered 401, so the session has expired. */
    data object SessionExpired : ClubsError

    /** Any other non-2xx answer, including a 403 that isn't `clubs_disabled`. */
    data class Http(val code: Int) : ClubsError

    /** A 2xx body that does not decode, or any other unexpected failure. */
    data object UnexpectedResponse : ClubsError
}

/** The reader's book clubs. */
interface ClubsRepository {

    /** The clubs the reader belongs to, by name. Every failure is a result, so nothing throws except cancellation. */
    suspend fun list(): ClubsResult
}

/** Default [ClubsRepository]. */
class DefaultClubsRepository @Inject constructor(
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val omnibusHttpClient: OmnibusHttpClient,
) : ClubsRepository {

    override suspend fun list(): ClubsResult = withContext(ioDispatcher) {
        val request = omnibusHttpClient.request(CLUBS_PATH)?.get()?.build() ?: return@withContext ClubsResult.NoServer
        try {
            omnibusHttpClient.execute(request).use { response ->
                val body = response.body.string()
                when {
                    response.isSuccessful ->
                        ClubsResult.Success(ClubsJson.decodeFromString<List<ClubDto>>(body).map { it.toDomain() })

                    response.code == HTTP_UNAUTHORIZED -> ClubsResult.Failure(ClubsError.SessionExpired)

                    response.code == HTTP_FORBIDDEN && body.trim() == CLUBS_DISABLED -> ClubsResult.Disabled

                    else -> ClubsResult.Failure(ClubsError.Http(response.code))
                }
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: IOException) {
            Log.w(TAG, "Unable to reach the server for the clubs", ex)
            ClubsResult.Failure(ClubsError.Unreachable)
        } catch (ex: Exception) {
            // A body that doesn't decode is an IllegalArgumentException, a subtype of Exception.
            Log.w(TAG, "Unexpected response for the clubs", ex)
            ClubsResult.Failure(ClubsError.UnexpectedResponse)
        }
    }

    private companion object {
        const val TAG = "DefaultClubsRepository"
        const val CLUBS_PATH = "api/clubs"
        const val CLUBS_DISABLED = "clubs_disabled"
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
    }
}
