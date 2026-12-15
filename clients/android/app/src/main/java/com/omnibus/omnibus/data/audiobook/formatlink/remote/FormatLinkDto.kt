package com.omnibus.omnibus.data.audiobook.formatlink.remote

import com.omnibus.omnibus.data.audiobook.formatlink.AlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.AnchorPair
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.ChapterMatch
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLink
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.data.audiobook.formatlink.ListeningPlace
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

private const val MODE_SEQUENCE = "sequence"
private const val MODE_NARRATIONS = "narrations"
private const val CONFIDENCE_USER_ANCHORED = "user_anchored"

/**
 * `GET api/books/{uuid}/alignment`, with the link. Reading progress reads the same answer through its own, narrower type.
 * The mode and the confidence stay strings, so a value this version does not know cannot fail the whole read.
 */
@Serializable
internal data class LinkedAlignmentDto(
    val ebook: EbookDto? = null,
    @SerialName("audio_files") val audioFiles: List<AudioFileDto> = emptyList(),
    @SerialName("anchor_pairs") val anchorPairs: List<List<Double>> = emptyList(),
    @SerialName("anchor_match") val anchorMatch: MatchDto? = null,
    @SerialName("audio_chapter_marks") val audioChapterMarks: Int = 0,
    val reading: ReadingDto? = null,
    val listening: ListeningDto? = null,
    val link: LinkDto? = null,
) {
    @Serializable
    data class EbookDto(val chapters: List<ChapterDto> = emptyList())

    @Serializable
    data class ChapterDto(val percent: Double = 0.0)

    @Serializable
    data class AudioFileDto(
        @SerialName("book_file_id") val bookFileId: Long,
        val label: String = "",
        @SerialName("duration_seconds") val durationSeconds: Double = 0.0,
        @SerialName("chapter_starts") val chapterStarts: List<Double> = emptyList(),
    )

    @Serializable
    data class MatchDto(
        val matched: Int = 0,
        @SerialName("ebook_chapters") val ebookChapters: Int = 0,
        val confidence: String = "",
    )

    @Serializable
    data class ReadingDto(val percent: Int? = null)

    @Serializable
    data class ListeningDto(
        @SerialName("book_file_id") val bookFileId: Long? = null,
        val seconds: Double = 0.0,
    )

    @Serializable
    data class LinkDto(
        val mode: String = MODE_SEQUENCE,
        @SerialName("primary_book_file_id") val primaryBookFileId: Long? = null,
        val stale: Boolean = false,
        val follow: Boolean = false,
        @SerialName("user_anchors") val userAnchors: Int = 0,
    )

    fun toAlignment() = BookAlignment(
        ebookChapterStarts = ebook?.chapters?.map { it.percent / 100 },
        audioFiles = audioFiles.map {
            AlignedAudioFile(
                id = it.bookFileId,
                name = it.label.substringAfterLast('/').ifEmpty { it.label },
                seconds = it.durationSeconds,
                chapterStarts = it.chapterStarts,
            )
        },
        anchorPairs = anchorPairs.filter { it.size == 2 }.map { AnchorPair(ebook = it[0], audio = it[1]) },
        match = anchorMatch?.let {
            ChapterMatch(it.matched, it.ebookChapters, bySyncPoints = it.confidence == CONFIDENCE_USER_ANCHORED)
        },
        audioChapterMarks = audioChapterMarks,
        readingPercent = reading?.percent,
        listening = listening?.let { ListeningPlace(it.bookFileId, it.seconds) },
        link = link?.let { FormatLink(it.toChoice(), it.stale, it.follow, it.userAnchors) },
    )

    /** A mode this version does not know, or narrations that name no file, reads as a sequence. */
    private fun LinkDto.toChoice(): LinkChoice = when {
        mode == MODE_NARRATIONS && primaryBookFileId != null -> LinkChoice.Narration(primaryBookFileId)
        else -> LinkChoice.Sequence
    }
}

/** The body of `POST api/books/{uuid}/cross-format-link`. */
@Serializable
internal data class ConfirmLinkRequestDto(
    @SerialName("book_uuid") val bookUuid: String,
    val mode: String,
    @SerialName("primary_book_file_id") val primaryBookFileId: Long? = null,
) {
    constructor(bookUuid: String, choice: LinkChoice) : this(
        bookUuid = bookUuid,
        mode = if (choice is LinkChoice.Narration) MODE_NARRATIONS else MODE_SEQUENCE,
        primaryBookFileId = (choice as? LinkChoice.Narration)?.fileId,
    )
}

/** The body of `POST api/books/{uuid}/cross-format-follow`. */
@Serializable
internal data class FollowRequestDto(val enabled: Boolean)

/** JSON for the link's requests and answers. A null file id is left out, as the server's optional fields are. */
internal val FormatLinkJson = Json { ignoreUnknownKeys = true }

/** [body] as a JSON request body. */
internal inline fun <reified T> jsonRequest(body: T): RequestBody =
    FormatLinkJson.encodeToString(body).toRequestBody("application/json; charset=utf-8".toMediaType())
