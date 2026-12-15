package com.omnibus.omnibus.data.audiobook.formatlink

/**
 * How a book's ebook and audiobook line up for the signed-in reader: what each holds, where the reader is in each, and
 * the link between them, if there is one. Fractions are of the whole ebook or audiobook, from 0 to 1.
 *
 * @property ebookChapterStarts Where each ebook chapter starts, or null when the server has not measured the EPUB.
 * @property audioFiles The book's audio files, in play order.
 * @property anchorPairs The ebook fractions that match an audio fraction, ascending. They belong to the saved link, or
 * to a [LinkChoice.Sequence] when there is none.
 * @property match What [anchorPairs] come from. Null when places map percent for percent.
 * @property audioChapterMarks How many chapter marks the audio has that could have matched the ebook's.
 * @property readingPercent Where the reader is in the ebook, from 0 to 100, or null when they have not opened it.
 * @property listening Where the reader last listened, or null when they have not.
 */
data class BookAlignment(
    val ebookChapterStarts: List<Double>?,
    val audioFiles: List<AlignedAudioFile>,
    val anchorPairs: List<AnchorPair>,
    val match: ChapterMatch?,
    val audioChapterMarks: Int,
    val readingPercent: Int?,
    val listening: ListeningPlace?,
    val link: FormatLink?,
)

/**
 * One audio file of the book.
 *
 * @property name The file's name, without the folders above it.
 * @property chapterStarts Where each chapter starts, in seconds from the start of this file.
 */
data class AlignedAudioFile(
    val id: Long,
    val name: String,
    val seconds: Double,
    val chapterStarts: List<Double>,
)

/** One place known in both formats. */
data class AnchorPair(val ebook: Double, val audio: Double)

/**
 * How the mapping is anchored.
 *
 * @property matched How many of the ebook's [chapters] pair with the audio's.
 * @property bySyncPoints Whether the reader's own sync points set the mapping instead.
 */
data class ChapterMatch(val matched: Int, val chapters: Int, val bySyncPoints: Boolean)

/** Where the reader last listened: [seconds] into [fileId], which an older position may not name. */
data class ListeningPlace(val fileId: Long?, val seconds: Double)

/**
 * A reader's link between the two formats.
 *
 * @property stale Whether the audio files changed since the link was confirmed, which pauses sync.
 * @property follow Whether opening one format picks up where the other left off.
 * @property syncPoints How many sync points the reader set. Unlinking discards them.
 */
data class FormatLink(val choice: LinkChoice, val stale: Boolean, val follow: Boolean, val syncPoints: Int)

/** How a book's audio files fit together. */
sealed interface LinkChoice {
    /** The files are one audiobook, played one after another. */
    data object Sequence : LinkChoice

    /** Each file is the whole book, and places sync with [fileId] only. */
    data class Narration(val fileId: Long) : LinkChoice
}
