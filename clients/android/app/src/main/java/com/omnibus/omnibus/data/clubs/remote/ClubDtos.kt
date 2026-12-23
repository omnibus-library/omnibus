package com.omnibus.omnibus.data.clubs.remote

import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.clubs.ClubMember
import com.omnibus.omnibus.data.library.remote.BookDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** JSON for the clubs routes. Unknown keys are ignored, and a null where the book's own fields have a default reads as it. */
internal val ClubsJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** The part of a `ClubSummary` the Home widget reads. */
@Serializable
internal data class ClubDto(
    val id: Long,
    val name: String,
    @SerialName("member_count") val memberCount: Long,
    @SerialName("current_book") val currentBook: ClubBookDto? = null,
    val progress: List<ClubMemberDto> = emptyList(),
) {
    fun toDomain(): Club = Club(
        id = id,
        name = name,
        memberCount = memberCount,
        currentBook = currentBook?.book?.toDomain(),
        progress = progress.map { ClubMember(it.userId, it.percent) },
    )
}

@Serializable
internal data class ClubBookDto(val book: BookDto)

@Serializable
internal data class ClubMemberDto(
    @SerialName("user_id") val userId: Long,
    val percent: Int? = null,
)
