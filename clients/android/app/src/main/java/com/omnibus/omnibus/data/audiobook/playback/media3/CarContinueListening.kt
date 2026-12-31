package com.omnibus.omnibus.data.audiobook.playback.media3

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.auth.local.AuthTokenStore
import com.omnibus.omnibus.data.cover.CoverImageResult
import com.omnibus.omnibus.data.cover.CoverRepository
import com.omnibus.omnibus.data.cover.CoverSize
import com.omnibus.omnibus.data.libraries.ActiveLibrary
import com.omnibus.omnibus.data.library.ContinueCard
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.PositionLabel
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.continueCardsOf
import com.omnibus.omnibus.data.library.formatDuration
import com.omnibus.omnibus.data.network.AuthTokenProvider
import com.omnibus.omnibus.di.IoDispatcher
import com.omnibus.omnibus.di.TimeSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Home Continue cards presented as audiobooks, scoped to one active library and sign-in. */
@OptIn(UnstableApi::class)
internal class CarContinueListening @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val activeLibrary: ActiveLibrary,
    private val auth: AuthTokenProvider,
    authStore: AuthTokenStore,
    private val covers: CoverRepository,
    private val time: TimeSource,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val authChanges = authStore.token.catch { error -> if (error is IOException) emit(null) else throw error }

    val section: MediaItem = MediaItem.Builder().setMediaId(CONTINUE_ID).setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(context.getString(R.string.continue_eyebrow_listening))
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .build(),
    ).build()

    private class Account(val libraryId: String, val token: String) {
        private val prefix = UUID.randomUUID().toString()
        fun mediaId(card: ContinueCard) = "$CONTINUE_ID/$prefix/${card.id}"
    }

    private var current: Account? = null

    private suspend fun account(): Account? {
        val id = activeLibrary.id()
        val token = if (id == null) null else auth.token()
        if (id == null || token == null) {
            current = null
            return null
        }
        return current?.takeIf { it.libraryId == id && it.token == token }
            ?: Account(id, token).also { current = it }
    }

    private suspend fun cards(): List<ContinueCard>? = when (val result = library.getRecentProgressFlow().first()) {
        is RecentProgressResult.Success -> continueCardsOf(result.points, time.nowMillis())
            .filter { it.medium == ProgressFormat.Listening }
        is RecentProgressResult.Failure, RecentProgressResult.NoServer -> null
    }

    suspend fun listing(page: Int, pageSize: Int, params: LibraryParams?): LibraryResult<ImmutableList<MediaItem>> {
        val account = account() ?: return LibraryResult.ofError(LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED)
        val cards = cards() ?: return unavailable()
        val offset = (page.toLong() * pageSize).coerceAtMost(cards.size.toLong()).toInt()
        val items = coroutineScope {
            cards.drop(offset).take(pageSize).map { card -> async { browseItem(account, card) } }.awaitAll()
        }
        return if (account === this.account()) LibraryResult.ofItemList(items, params) else unavailable()
    }

    private fun unavailable(): LibraryResult<ImmutableList<MediaItem>> = LibraryResult.ofError(
        SessionError(SessionError.ERROR_IO, context.getString(R.string.audiobook_car_continue_unavailable)),
    )

    suspend fun item(mediaId: String): LibraryResult<MediaItem> {
        val account = account() ?: return LibraryResult.ofError(LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED)
        val card = cards()?.firstOrNull { account.mediaId(it) == mediaId }
            ?: return LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        val item = browseItem(account, card)
        return if (account === this.account()) LibraryResult.ofItem(item, null)
        else LibraryResult.ofError(LibraryResult.RESULT_ERROR_INVALID_STATE)
    }

    suspend fun selection(mediaId: String): CarBookSelection? {
        val account = account() ?: return null
        val selected = cards()?.firstOrNull { account.mediaId(it) == mediaId } ?: return null
        if (account !== this.account()) return null
        return CarBookSelection(selected.book.uuid, selected.resumeFileId)
    }

    private suspend fun browseItem(account: Account, card: ContinueCard): MediaItem {
        val book = card.book
        val author = book.authorDisplay
        val artwork = artwork(card)
        val extras = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            card.fraction?.let { progress ->
                putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, progress)
                val status = when (progress) {
                    0.0 -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
                    1.0 -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                    else -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                }
                putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, status)
            }
        }
        return MediaItem.Builder().setMediaId(account.mediaId(card)).setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(book.displayTitle)
                .setArtist(author)
                .setSubtitle("$author · ${positionText(card.position)}")
                .setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .setExtras(extras)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .build(),
        ).build()
    }

    private fun positionText(position: PositionLabel): String = when (position) {
        is PositionLabel.Chapter -> context.getString(R.string.continue_chapter_of, position.number, position.total)
        is PositionLabel.Part -> context.getString(R.string.continue_part_of, position.number, position.total)
        is PositionLabel.TimeLeft -> context.getString(R.string.continue_time_left, formatDuration(position.seconds))
        is PositionLabel.PercentRead -> context.getString(R.string.continue_percent_read, position.percent)
        PositionLabel.InProgress -> context.getString(R.string.continue_in_progress)
    }

    private suspend fun artwork(card: ContinueCard): ByteArray = withContext(io) {
        val cover = covers.thumbnail(card.book.uuid, CoverSize.Sm) as? CoverImageResult.Found
        val bytes = cover?.image?.toByteArray()
        val thumbnail = when {
            cover == null || bytes == null -> null
            cover.size == CoverSize.Sm && bytes.size <= MAX_ARTWORK_BYTES -> bytes
            else -> {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = (cover.size.heightPx / CoverSize.Sm.heightPx).coerceAtLeast(1)
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let { bitmap ->
                    try {
                        ByteArrayOutputStream().use { output ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, output)
                            output.toByteArray().takeIf { it.size <= MAX_ARTWORK_BYTES }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
        thumbnail ?: ArtworkPlate.render(card.book.uuid, card.book.displayTitle, CoverSize.Sm.widthPx)
    }

    /** Refresh subscribers after sign-out or sign-in, so an open launcher drops the old cards. */
    fun observeAccount(onChanged: () -> Unit) {
        scope.launch { authChanges.collect { onChanged() } }
    }

    /** Adapt a read to Media3's cancellable future on the service's lifetime. */
    fun <T> request(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        val job = scope.launch {
            try {
                result.set(block())
            } catch (cancelled: CancellationException) {
                result.cancel(false)
                throw cancelled
            } catch (error: Exception) {
                result.setException(error)
            }
        }
        job.invokeOnCompletion { error -> if (error != null) result.setException(error) }
        result.addListener({ if (result.isCancelled) job.cancel() }, MoreExecutors.directExecutor())
        return result
    }

    fun close() = scope.cancel()

    companion object {
        const val CONTINUE_ID = "omnibus-continue-listening"
        private const val MAX_ARTWORK_BYTES = 80 * 1024
    }
}

/** A server-validated selection for the audiobook controller, passed inside the service only. */
internal data class CarBookSelection(val bookUuid: String, val bookFileId: Long?)
