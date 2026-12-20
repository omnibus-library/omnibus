package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.ResumePoint

/** A book with a fixed [uuid] and [title], so a test can name it. */
internal fun book(uuid: String, title: String) = Book(
    id = 1,
    uniqueIdentifier = uuid,
    filename = "$title.epub",
    title = title,
    creators = listOf(Creator(name = "Author", role = null, fileAs = null, id = null)),
    coverUrl = null,
    accent = null,
    formats = listOf("epub"),
    series = null,
    seriesIndex = null,
    hasPhysical = false,
    addedAt = null,
    lastInteractedAt = null,
    bookFiles = emptyList(),
)

/** The saved position that puts [book] in Current Read. */
internal fun resumePoint(book: Book) = ResumePoint(
    record = ProgressRecord(book.uuid, ProgressFormat.Reading, null, null, 10.0, 0, null, null, null, null),
    book = book,
    audioPart = null,
    audioPartCount = null,
    playbackRate = null,
)
