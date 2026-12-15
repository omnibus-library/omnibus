package com.omnibus.omnibus.feature.bookdetail.files.link

import com.omnibus.omnibus.data.audiobook.formatlink.AnchorPair
import com.omnibus.omnibus.data.audiobook.formatlink.ChapterMatch
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.data.audiobook.formatlink.ListeningPlace
import com.omnibus.omnibus.data.audiobook.formatlink.randomAlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.randomBookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.randomFormatLink
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveAtMostSize
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

private const val HOUR = 3600.0

/** The cases every client's preview is held to, from the link-formats design's table. */
class LinkPreviewTest : DescribeSpec({

    val first = randomAlignedAudioFile(id = 1, seconds = 2 * HOUR, chapterStarts = listOf(0.0, HOUR))
    val second = randomAlignedAudioFile(id = 2, seconds = 3 * HOUR, chapterStarts = listOf(0.0))
    val third = randomAlignedAudioFile(id = 3, seconds = 5 * HOUR, chapterStarts = listOf(0.0))
    val three = listOf(first, second, third)
    val anchors = listOf(AnchorPair(0.2, 0.3), AnchorPair(0.6, 0.7))
    val match = ChapterMatch(22, 24, bySyncPoints = false)

    fun Double?.shouldBeAbout(expected: Double) = shouldNotBeNull() shouldBe (expected plusOrMinus 1e-9)

    describe("the mapped place") {
        val book = randomBookAlignment(
            audioFiles = three, anchorPairs = anchors, match = match, readingPercent = 38, link = randomFormatLink(),
        )

        it("goes by the anchors for the saved choice") {
            val preview = linkPreview(book, LinkChoice.Sequence)
            preview.reading shouldBe 0.38
            preview.mapped?.at.shouldBeAbout(0.48)
            preview.mapped?.seconds.shouldBeAbout(4.8 * HOUR)
        }

        it("goes percent for percent for a choice that isn't saved") {
            val preview = linkPreview(book, LinkChoice.Narration(2))
            preview.mapped?.at.shouldBeAbout(0.38)
            preview.mapped?.seconds.shouldBeAbout(0.38 * 3 * HOUR)
            preview.note shouldBe LinkNote.UnsavedChoice
        }

        it("goes by the anchors again when the choice goes back") {
            linkPreview(book, LinkChoice.Sequence).note shouldBe LinkNote.Matched(22, 24)
        }

        it("is the reading place with no anchors") {
            linkPreview(book.copy(anchorPairs = emptyList()), LinkChoice.Sequence).mapped?.at.shouldBeAbout(0.38)
        }

        it("heads for the end of the book past the last anchor") {
            linkPreview(book.copy(readingPercent = 80), LinkChoice.Sequence).mapped?.at.shouldBeAbout(0.85)
        }

        it("goes percent for percent while the link is stale") {
            val preview = linkPreview(book.copy(link = randomFormatLink(stale = true)), LinkChoice.Sequence)
            preview.mapped?.at.shouldBeAbout(0.38)
            preview.note shouldBe LinkNote.FilesChanged
        }

        it("is missing when the audio has no known length") {
            val silent = book.copy(audioFiles = listOf(first.copy(seconds = 0.0)))
            val preview = linkPreview(silent, LinkChoice.Sequence)
            preview.mapped.shouldBeNull()
            preview.audio shouldBe Lane(emptyList())
        }
    }

    describe("the note") {
        val book = randomBookAlignment(audioFiles = three)

        it("says the reader's sync points set the mapping, never 0 chapters matched") {
            linkPreview(book.copy(match = ChapterMatch(0, 24, bySyncPoints = true)), LinkChoice.Sequence).note shouldBe
                LinkNote.SyncPoints
        }

        it("counts the chapters that matched") {
            linkPreview(book.copy(match = match), LinkChoice.Sequence).note shouldBe LinkNote.Matched(22, 24)
        }

        it("tells marks that don't align from none at all") {
            linkPreview(book.copy(audioChapterMarks = randomInt(1..50)), LinkChoice.Sequence).note shouldBe
                LinkNote.MarksDontAlign
            linkPreview(book, LinkChoice.Sequence).note shouldBe LinkNote.NoMarks
        }

        it("puts changed files ahead of an unsaved choice") {
            linkPreview(book.copy(link = randomFormatLink(stale = true)), LinkChoice.Narration(1)).note shouldBe
                LinkNote.FilesChanged
        }

        it("never calls a one-file book unsaved, however it was linked") {
            val one = randomBookAlignment(
                audioFiles = listOf(first), match = match, link = randomFormatLink(LinkChoice.Narration(1)),
            )
            linkPreview(one, savedChoice(one)).note shouldBe LinkNote.Matched(22, 24)
        }
    }

    describe("where the reader last listened") {
        val book = randomBookAlignment(audioFiles = three, listening = ListeningPlace(2, HOUR))

        it("counts the files before it in a sequence") {
            val listened = linkPreview(book, LinkChoice.Sequence).listened
            listened?.seconds.shouldBeAbout(3 * HOUR)
            listened?.at.shouldBeAbout(0.3)
        }

        it("shows in the narration it was heard in, and in no other") {
            linkPreview(book, LinkChoice.Narration(2)).listened?.seconds.shouldBeAbout(HOUR)
            linkPreview(book, LinkChoice.Narration(1)).listened.shouldBeNull()
        }

        it("is known without a file only when the book has one") {
            val nameless = ListeningPlace(null, HOUR)
            linkPreview(book.copy(listening = nameless), LinkChoice.Sequence).listened.shouldBeNull()
            linkPreview(book.copy(listening = nameless, audioFiles = listOf(first)), LinkChoice.Sequence)
                .listened?.at.shouldBeAbout(0.5)
        }
    }

    describe("the choice the sheet opens on") {
        it("is a sequence with no link") {
            savedChoice(randomBookAlignment(audioFiles = three)) shouldBe LinkChoice.Sequence
        }

        it("is the saved narration, or the first file when that one is gone") {
            val book = randomBookAlignment(audioFiles = three, link = randomFormatLink(LinkChoice.Narration(3)))
            savedChoice(book) shouldBe LinkChoice.Narration(3)
            savedChoice(book.copy(audioFiles = listOf(first, second))) shouldBe LinkChoice.Narration(1)
        }

        it("is a sequence for a one-file book, whatever was saved") {
            val book = randomBookAlignment(audioFiles = listOf(first), link = randomFormatLink(LinkChoice.Narration(1)))
            savedChoice(book) shouldBe LinkChoice.Sequence
        }
    }

    describe("the lanes") {
        it("mark where each file and chapter starts in a sequence") {
            val audio = linkPreview(randomBookAlignment(audioFiles = three), LinkChoice.Sequence).audio
            audio.ticks shouldBe listOf(0.0, 0.1, 0.2, 0.5)
            audio.boundaries shouldBe listOf(0.2, 0.5)
        }

        it("draw only the chosen narration") {
            val audio = linkPreview(randomBookAlignment(audioFiles = three), LinkChoice.Narration(1)).audio
            audio.ticks shouldBe listOf(0.0, 0.5)
            audio.boundaries shouldBe emptyList()
        }

        it("thin ticks the lane can't separate") {
            val chapters = List(200) { it / 200.0 }
            linkPreview(randomBookAlignment(ebookChapterStarts = chapters), LinkChoice.Sequence)
                .ebook.ticks shouldHaveAtMostSize 48
            linkPreview(randomBookAlignment(ebookChapterStarts = chapters.take(48)), LinkChoice.Sequence)
                .ebook.ticks shouldBe chapters.take(48)
        }

        it("say what they measure") {
            val name = randomString()
            val files = listOf(first.copy(name = name), second)
            val book = randomBookAlignment(ebookChapterStarts = listOf(0.0, 0.5), audioFiles = files)
            linkPreview(book, LinkChoice.Sequence).ebookLabel shouldBe EbookLabel.Chapters(2)
            linkPreview(book.copy(ebookChapterStarts = null), LinkChoice.Sequence).ebookLabel shouldBe
                EbookLabel.PercentOfText
            linkPreview(book, LinkChoice.Sequence).audioLabel shouldBe AudioLabel.Files(2, 5 * HOUR)
            linkPreview(book, LinkChoice.Narration(1)).audioLabel shouldBe AudioLabel.Narration(name, 2 * HOUR)
            linkPreview(book.copy(audioFiles = listOf(first)), LinkChoice.Sequence).audioLabel shouldBe
                AudioLabel.OneFile(2 * HOUR)
        }

        it("carry no markers for a book opened in neither format") {
            val preview = linkPreview(randomBookAlignment(), LinkChoice.Sequence)
            preview.hasPlaces shouldBe false
            preview.mapped.shouldBeNull()
        }
    }
})
