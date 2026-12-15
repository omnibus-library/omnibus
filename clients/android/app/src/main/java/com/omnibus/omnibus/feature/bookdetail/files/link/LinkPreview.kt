package com.omnibus.omnibus.feature.bookdetail.files.link

import com.omnibus.omnibus.data.audiobook.formatlink.AlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.AnchorPair
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import kotlin.math.abs

/**
 * What the Position sync sheet draws for a choice of audio files. The web and iOS build the same preview from the same
 * cases, which are the format-linking spec's scenarios. The text is put together where it is drawn.
 *
 * @property mapped Where the reading place lands in the audio. Drawn dashed, as it is never exact.
 * @property listened Where the reader last listened, or null when that was in a file the audio lane does not show.
 */
internal data class LinkPreview(
    val ebook: Lane,
    val ebookLabel: EbookLabel,
    val audio: Lane,
    val audioLabel: AudioLabel,
    val readingPercent: Int?,
    val mapped: AudioPlace?,
    val listened: AudioPlace?,
    val note: LinkNote,
) {
    /** Where the reader is on the ebook lane. */
    val reading: Double? get() = readingPercent?.let { it / 100.0 }

    /** Whether there is a place to check. Without one, the lanes carry no markers. */
    val hasPlaces: Boolean get() = readingPercent != null || listened != null
}

/**
 * One format from start to end. Every place on it is a fraction of its length.
 *
 * @property ticks Where chapters start, thinned to what the lane can separate.
 * @property boundaries Where one audio file ends and the next begins.
 */
internal data class Lane(val ticks: List<Double>, val boundaries: List<Double> = emptyList())

/** A place on the audio lane, as a fraction of it and as the time that fraction stands for. */
internal data class AudioPlace(val at: Double, val seconds: Double)

/** What the ebook lane measures. */
internal sealed interface EbookLabel {
    data class Chapters(val count: Int) : EbookLabel

    /** The server has not measured the EPUB's chapters. */
    data object PercentOfText : EbookLabel
}

/** What the audio lane measures, and how long that is. */
internal sealed interface AudioLabel {
    val seconds: Double

    data class OneFile(override val seconds: Double) : AudioLabel

    data class Files(val count: Int, override val seconds: Double) : AudioLabel

    data class Narration(val name: String, override val seconds: Double) : AudioLabel
}

/** How exact a jump will be, or why there is none. */
internal sealed interface LinkNote {
    data object FilesChanged : LinkNote

    /** The choice on screen is not the one the server matched chapters for. */
    data object UnsavedChoice : LinkNote

    data object SyncPoints : LinkNote

    data class Matched(val matched: Int, val chapters: Int) : LinkNote

    data object MarksDontAlign : LinkNote

    data object NoMarks : LinkNote
}

/** Past this many, ticks merge into a smear. */
private const val MAX_TICKS = 48

private const val SAME_PLACE = 1e-12

/** The choice the sheet opens on: the saved one, with the first file standing in for a narration that is gone. */
internal fun savedChoice(alignment: BookAlignment): LinkChoice {
    val files = alignment.audioFiles
    val saved = alignment.link?.choice as? LinkChoice.Narration
    // One file has nothing to choose, so it never confirms a mode the reader can't see.
    if (saved == null || files.size < 2) return LinkChoice.Sequence
    return if (files.any { it.id == saved.fileId }) saved else LinkChoice.Narration(files.first().id)
}

/** Both lanes, the reader's places on them, and how exact a jump would be, for the [choice] on screen. */
internal fun linkPreview(alignment: BookAlignment, choice: LinkChoice): LinkPreview {
    val files = when (choice) {
        LinkChoice.Sequence -> alignment.audioFiles
        is LinkChoice.Narration -> alignment.audioFiles.filter { it.id == choice.fileId }
    }
    val total = files.sumOf { it.seconds }
    val served = isServed(alignment, choice)
    val stale = alignment.link?.stale == true
    val percent = alignment.readingPercent
    val mapped = percent?.takeIf { total > 0 }?.let { read ->
        interpolate(if (served && !stale) alignment.anchorPairs else emptyList(), read / 100.0)
    }
    val starts = files.runningFold(0.0) { start, file -> start + file.seconds }

    return LinkPreview(
        ebook = Lane(ticks = thinned(alignment.ebookChapterStarts.orEmpty())),
        ebookLabel = alignment.ebookChapterStarts?.let { EbookLabel.Chapters(it.size) } ?: EbookLabel.PercentOfText,
        audio = if (total <= 0) {
            Lane(ticks = emptyList())
        } else {
            Lane(
                ticks = thinned(files.flatMapIndexed { i, file -> file.chapterStarts.map { (starts[i] + it) / total } }),
                boundaries = starts.subList(1, files.size).map { it / total },
            )
        },
        audioLabel = when {
            choice is LinkChoice.Narration -> AudioLabel.Narration(files.firstOrNull()?.name.orEmpty(), total)
            files.size > 1 -> AudioLabel.Files(files.size, total)
            else -> AudioLabel.OneFile(total)
        },
        readingPercent = percent,
        mapped = mapped?.let { AudioPlace(it, it * total) },
        listened = listenedPlace(alignment, files, starts, total),
        note = noteFor(alignment, served, stale),
    )
}

/** Whether the server worked its anchors out for [choice]: it does so for the saved link, or a sequence without one. */
private fun isServed(alignment: BookAlignment, choice: LinkChoice): Boolean =
    alignment.audioFiles.size < 2 || choice == (alignment.link?.choice ?: LinkChoice.Sequence)

/** Where the reader last listened, when that was in one of the [files] on the lane. */
private fun listenedPlace(
    alignment: BookAlignment,
    files: List<AlignedAudioFile>,
    starts: List<Double>,
    total: Double,
): AudioPlace? {
    val listening = alignment.listening ?: return null
    // A position naming no file could be in any of several.
    val fileId = listening.fileId ?: alignment.audioFiles.singleOrNull()?.id ?: return null
    val index = files.indexOfFirst { it.id == fileId }
    if (index < 0 || total <= 0) return null
    val seconds = (starts[index] + listening.seconds).coerceIn(0.0, total)
    return AudioPlace(seconds / total, seconds)
}

/** Where [fraction] of the ebook lands in the audio, going straight between the [pairs] and the two ends. */
private fun interpolate(pairs: List<AnchorPair>, fraction: Double): Double {
    val at = fraction.coerceIn(0.0, 1.0)
    var previous = AnchorPair(0.0, 0.0)
    for (next in pairs + AnchorPair(1.0, 1.0)) {
        if (at <= next.ebook) {
            val span = next.ebook - previous.ebook
            if (abs(span) < SAME_PLACE) return previous.audio
            val along = (at - previous.ebook) / span
            return (previous.audio + along * (next.audio - previous.audio)).coerceIn(0.0, 1.0)
        }
        previous = next
    }
    return at
}

private fun thinned(ticks: List<Double>): List<Double> {
    val step = (ticks.size + MAX_TICKS - 1) / MAX_TICKS
    return if (step > 1) ticks.filterIndexed { index, _ -> index % step == 0 } else ticks
}

private fun noteFor(alignment: BookAlignment, served: Boolean, stale: Boolean): LinkNote {
    val match = alignment.match
    return when {
        stale -> LinkNote.FilesChanged
        !served -> LinkNote.UnsavedChoice
        match?.bySyncPoints == true -> LinkNote.SyncPoints
        match != null -> LinkNote.Matched(match.matched, match.chapters)
        alignment.audioChapterMarks > 0 -> LinkNote.MarksDontAlign
        else -> LinkNote.NoMarks
    }
}
