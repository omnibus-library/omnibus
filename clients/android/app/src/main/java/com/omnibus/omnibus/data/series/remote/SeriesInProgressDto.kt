package com.omnibus.omnibus.data.series.remote

import com.omnibus.omnibus.data.library.remote.BookDto
import com.omnibus.omnibus.data.series.SeriesProgress
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One row of `GET api/series/in-progress`: a series, the reader's state on its books, and the book to open next. */
@Serializable
internal data class SeriesInProgressDto(
    val id: Long,
    val name: String = "",
    val books: List<BookDto> = emptyList(),
    val reading: List<BookReadingDto> = emptyList(),
    @SerialName("next_book_uuid") val nextBookUuid: String,
) {
    fun toDomain(): SeriesProgress = SeriesProgress(
        id = id,
        name = name,
        books = books.map { it.toDomain() },
        read = reading.filter { it.status == "finished" }.map { it.bookUuid }.toSet(),
        started = reading.filter { it.percent != null }.map { it.bookUuid }.toSet(),
        nextBookUuid = nextBookUuid,
    )
}

/** The reader's state on one book. A book with no entry is unread, with no position. */
@Serializable
internal data class BookReadingDto(
    @SerialName("book_uuid") val bookUuid: String,
    val status: String = "unread",
    val percent: Long? = null,
)
