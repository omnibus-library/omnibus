package com.omnibus.omnibus.data.audiobook.formatlink

import android.util.Log
import com.omnibus.omnibus.data.audiobook.formatlink.remote.ConfirmLinkRequestDto
import com.omnibus.omnibus.data.audiobook.formatlink.remote.FollowRequestDto
import com.omnibus.omnibus.data.audiobook.formatlink.remote.FormatLinkJson
import com.omnibus.omnibus.data.audiobook.formatlink.remote.LinkedAlignmentDto
import com.omnibus.omnibus.data.audiobook.formatlink.remote.jsonRequest
import com.omnibus.omnibus.data.network.OmnibusHttpClient
import com.omnibus.omnibus.di.ApplicationScope
import com.omnibus.omnibus.di.IoDispatcher
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Default [FormatLinkRepository]: one request per call, with no retry and no store.
 *
 * A change runs on [applicationScope], so closing the sheet cannot abandon a request the server may already be
 * applying. The caller's cancellation still cancels its wait.
 */
@Singleton
class DefaultFormatLinkRepository @Inject constructor(
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val omnibusHttpClient: OmnibusHttpClient,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : FormatLinkRepository {

    override suspend fun getAlignment(bookUuid: String): BookAlignmentResult {
        val answer = send(bookUuid, ALIGNMENT_SEGMENT, { get() }) { body ->
            FormatLinkJson.decodeFromString<LinkedAlignmentDto>(body()).toAlignment()
        }
        return when (answer) {
            is Answer.Ok -> BookAlignmentResult.Success(answer.value)
            is Answer.Err -> BookAlignmentResult.Failed(answer.error)
        }
    }

    override suspend fun confirmLink(bookUuid: String, choice: LinkChoice): FormatLinkWriteResult =
        write(bookUuid, LINK_SEGMENT) { post(jsonRequest(ConfirmLinkRequestDto(bookUuid, choice))) }

    override suspend fun unlink(bookUuid: String): FormatLinkWriteResult =
        write(bookUuid, LINK_SEGMENT) { delete() }

    override suspend fun setFollow(bookUuid: String, enabled: Boolean): FormatLinkWriteResult =
        write(bookUuid, FOLLOW_SEGMENT) { post(jsonRequest(FollowRequestDto(enabled))) }

    /** Sends one change. A 2xx answer is only a status, so its body is never read. */
    private suspend fun write(
        bookUuid: String,
        segment: String,
        method: Request.Builder.() -> Request.Builder,
    ): FormatLinkWriteResult = applicationScope.async {
        when (val answer = send(bookUuid, segment, method) {}) {
            is Answer.Ok -> FormatLinkWriteResult.Saved
            is Answer.Err -> FormatLinkWriteResult.Failed(answer.error)
        }
    }.await()

    /** One request beneath the book. [read] gets the answer's body to read, for a 2xx only. */
    private suspend fun <T> send(
        bookUuid: String,
        segment: String,
        method: Request.Builder.() -> Request.Builder,
        read: (body: () -> String) -> T,
    ): Answer<T> {
        if (bookUuid.isBlank()) return Answer.Err(FormatLinkError.BookNotFound)
        return withContext(ioDispatcher) {
            val builder = omnibusHttpClient.request(BOOKS_PATH)
                ?: return@withContext Answer.Err(FormatLinkError.NoServer)
            val url = builder.build().url.newBuilder().addPathSegment(bookUuid).addPathSegment(segment).build()
            try {
                omnibusHttpClient.execute(builder.url(url).method().build()).use { response ->
                    if (response.isSuccessful) Answer.Ok(read { response.body.string() }) else Answer.Err(errorFor(response.code))
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: IOException) {
                Log.w(TAG, "Unable to reach the server for $segment", ex)
                Answer.Err(FormatLinkError.Unreachable)
            } catch (ex: Exception) {
                Log.e(TAG, "Unexpected failure for $segment", ex)
                Answer.Err(FormatLinkError.UnexpectedResponse)
            }
        }
    }

    private fun errorFor(code: Int): FormatLinkError = when (code) {
        HTTP_BAD_REQUEST, HTTP_UNPROCESSABLE -> FormatLinkError.Rejected
        HTTP_UNAUTHORIZED -> FormatLinkError.SessionExpired
        HTTP_NOT_FOUND -> FormatLinkError.BookNotFound
        HTTP_CONFLICT -> FormatLinkError.Conflict
        else -> FormatLinkError.Http(code)
    }

    private sealed interface Answer<out T> {
        data class Ok<T>(val value: T) : Answer<T>
        data class Err(val error: FormatLinkError) : Answer<Nothing>
    }

    private companion object {
        const val TAG = "DefaultFormatLinkRepo"

        /** Relative, so it resolves beneath the server's base URL. */
        const val BOOKS_PATH = "api/books"
        const val ALIGNMENT_SEGMENT = "alignment"
        const val LINK_SEGMENT = "cross-format-link"
        const val FOLLOW_SEGMENT = "cross-format-follow"

        const val HTTP_BAD_REQUEST = 400
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_NOT_FOUND = 404
        const val HTTP_CONFLICT = 409
        const val HTTP_UNPROCESSABLE = 422
    }
}
