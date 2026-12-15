package com.omnibus.omnibus.data.audiobook.formatlink

import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomDouble
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString

/** An audio file with no chapters unless given. */
fun randomAlignedAudioFile(
    id: Long = randomLong(),
    name: String = randomString(),
    seconds: Double = randomDouble(60.0, 36_000.0),
    chapterStarts: List<Double> = emptyList(),
) = AlignedAudioFile(id, name, seconds, chapterStarts)

/** A link confirmed as a sequence, not stale, unless given. */
fun randomFormatLink(
    choice: LinkChoice = LinkChoice.Sequence,
    stale: Boolean = false,
    follow: Boolean = randomBoolean(),
    syncPoints: Int = 0,
) = FormatLink(choice, stale, follow, syncPoints)

/** An unlinked book with one audio file, opened in neither format, unless given. */
fun randomBookAlignment(
    ebookChapterStarts: List<Double>? = List(randomInt(1..10)) { it / 10.0 },
    audioFiles: List<AlignedAudioFile> = listOf(randomAlignedAudioFile()),
    anchorPairs: List<AnchorPair> = emptyList(),
    match: ChapterMatch? = null,
    audioChapterMarks: Int = 0,
    readingPercent: Int? = null,
    listening: ListeningPlace? = null,
    link: FormatLink? = null,
) = BookAlignment(
    ebookChapterStarts, audioFiles, anchorPairs, match, audioChapterMarks, readingPercent, listening, link,
)

/** Any [FormatLinkError] that means the server was reached and said no. */
fun randomFormatLinkRefusal(): FormatLinkError = FormatLinkError.Http(randomInt(500..599))
