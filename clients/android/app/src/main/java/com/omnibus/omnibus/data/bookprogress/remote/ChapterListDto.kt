package com.omnibus.omnibus.data.bookprogress.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET api/ebooks/{uuid}/chapters`: the book's table of contents, each entry with the spine document it points to. */
@Serializable
internal data class ChapterListDto(
    @SerialName("has_text")
    val hasText: Boolean = false,
    @SerialName("spine_count")
    val spineCount: Int = 0,
    val chapters: List<ChapterListEntryDto> = emptyList(),
)

/** One table-of-contents entry. */
@Serializable
internal data class ChapterListEntryDto(
    val title: String = "",
    @SerialName("spine_index")
    val spineIndex: Int = 0,
)
