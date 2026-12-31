package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.library.randomCreator
import com.omnibus.omnibus.data.library.randomResolvedPosition
import com.omnibus.omnibus.data.library.randomResumePoint
import com.omnibus.omnibus.data.library.withRecord
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.testing.randomInt
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

/** A point whose percent is unknown, which a test gives the position it needs. */
private fun unmeasured(): ResumePoint = randomResumePoint().withRecord { copy(progressPercent = null) }

/** A point the server places in [chapter] of [chapters] with [confidence], and no percent. */
private fun inChapter(chapter: Int?, chapters: Int?, confidence: PositionConfidence): ResumePoint =
    unmeasured().withRecord {
        copy(resolved = randomResolvedPosition().copy(chapterOrdinal = chapter, chaptersTotal = chapters, confidence = confidence))
    }

/** A point with no percent and no chapter, in [part] of [parts]. */
private fun inPart(part: Int?, parts: Int?): ResumePoint =
    unmeasured().withRecord { copy(resolved = null) }.copy(audioPart = part, audioPartCount = parts)

private fun ResumePoint.byCreators(vararg creators: Creator): ResumePoint = copy(book = book.copy(creators = creators.toList()))

/** [books] finished in each month of [year]. */
private fun months(year: Int, vararg books: Int): List<MonthBooks> =
    books.mapIndexed { index, count -> MonthBooks(year, index + 1, count) }

class InProgressTest : DescribeSpec({

    describe("the readout") {

        context("when the percent is known") {

            it("reads it as a whole percent") {
                openBook(randomResumePoint().withRecord { copy(progressPercent = 31.0) }).readout shouldBe "31%"
            }

            it("rounds it to the nearest whole percent") {
                checkAll(Exhaustive.of(30.5 to "31%", 30.49 to "30%", 0.2 to "0%", 99.6 to "100%")) { (percent, readout) ->
                    openBook(randomResumePoint().withRecord { copy(progressPercent = percent) }).readout shouldBe readout
                }
            }

            it("reads it over the chapter and the part") {
                val point = inChapter(4, 30, PositionConfidence.High).withRecord { copy(progressPercent = 12.0) }
                    .copy(audioPart = 2, audioPartCount = 5)

                openBook(point).readout shouldBe "12%"
            }
        }

        context("when only the chapter is known with confidence") {

            it("reads the chapter of the total") {
                openBook(inChapter(4, 30, PositionConfidence.High)).readout shouldBe "Ch 4 of 30"
            }

            it("reads it over the part") {
                openBook(inChapter(4, 30, PositionConfidence.High).copy(audioPart = 2, audioPartCount = 5)).readout shouldBe
                    "Ch 4 of 30"
            }
        }

        context("when the chapter is known with low confidence") {

            it("falls back to the part") {
                openBook(inChapter(4, 30, PositionConfidence.Low).copy(audioPart = 2, audioPartCount = 5)).readout shouldBe
                    "Pt 2 of 5"
            }

            it("reads nothing without a part") {
                openBook(inChapter(4, 30, PositionConfidence.Low).copy(audioPart = null, audioPartCount = null))
                    .readout.shouldBeNull()
            }
        }

        context("when the chapter or its total is missing") {

            it("falls back to the part") {
                checkAll(Exhaustive.of(null to 30, 4 to null, null to null)) { (chapter, chapters) ->
                    openBook(inChapter(chapter, chapters, PositionConfidence.High).copy(audioPart = 2, audioPartCount = 5))
                        .readout shouldBe "Pt 2 of 5"
                }
            }
        }

        context("when only the part is known") {

            it("reads the part of the count") {
                openBook(inPart(2, 5)).readout shouldBe "Pt 2 of 5"
            }
        }

        context("when the audiobook is in one part") {

            it("reads nothing") {
                openBook(inPart(1, 1)).readout.shouldBeNull()
            }
        }

        context("when the part or its count is missing") {

            it("reads nothing") {
                checkAll(Exhaustive.of(null to 5, 2 to null, null to null)) { (part, parts) ->
                    openBook(inPart(part, parts)).readout.shouldBeNull()
                }
            }
        }
    }

    describe("the bar") {

        context("when the percent is known") {

            it("fills to it, rounded") {
                openBook(randomResumePoint().withRecord { copy(progressPercent = 31.4) }).percent shouldBe 31
            }

            it("stays within empty and full") {
                checkAll(Exhaustive.of(-4.0 to 0, 140.0 to 100)) { (percent, filled) ->
                    openBook(randomResumePoint().withRecord { copy(progressPercent = percent) }).percent shouldBe filled
                }
            }
        }

        context("when the percent is not known") {

            it("stays empty, whatever else is known") {
                checkAll(Exhaustive.of(inChapter(4, 30, PositionConfidence.High), inPart(2, 5), inPart(null, null))) { point ->
                    openBook(point).percent.shouldBeNull()
                }
            }
        }
    }

    describe("the author") {

        it("is the first creator with an author role") {
            val point = randomResumePoint().byCreators(
                Creator("Jenna Lamia", "nrt", null, null),
                Creator("Suzanne Collins", "aut", null, null),
                Creator("Someone Else", "aut", null, null),
            )

            openBook(point).author shouldBe "Suzanne Collins"
        }

        it("counts a creator with no role as an author") {
            val point = randomResumePoint().byCreators(
                Creator("Jenna Lamia", "nrt", null, null),
                Creator("Suzanne Collins", null, null, null),
            )

            openBook(point).author shouldBe "Suzanne Collins"
        }

        it("skips a creator with no name") {
            val point = randomResumePoint().byCreators(
                Creator(" ", "aut", null, null),
                Creator("Suzanne Collins", "aut", null, null),
            )

            openBook(point).author shouldBe "Suzanne Collins"
        }

        context("when no creator is an author") {

            it("is none") {
                val point = randomResumePoint().byCreators(randomCreator().copy(role = "nrt"), randomCreator().copy(role = "ill"))

                openBook(point).author.shouldBeNull()
            }
        }
    }

    describe("the books listed") {

        it("keeps the server's order") {
            val points = List(3) { randomResumePoint() }

            inProgress(points).books.map { it.book } shouldContainExactly points.map { it.book }
        }

        context("when the reader has no open books") {

            it("lists none, which the card says") {
                inProgress(emptyList()).books shouldBe emptyList()
            }
        }

        context("when the reader has more than three open books") {

            it("lists the three most recently opened") {
                val points = List(randomInt(4..8)) { randomResumePoint() }

                inProgress(points).books.map { it.book } shouldContainExactly points.take(3).map { it.book }
            }

            it("says there are more") {
                inProgress(List(randomInt(4..8)) { randomResumePoint() }).more.shouldBeTrue()
            }
        }

        context("when the reader has three open books or fewer") {

            it("says there are no more, whatever the number") {
                checkAll(Exhaustive.of(0, 1, 2, 3)) { count ->
                    inProgress(List(count) { randomResumePoint() }).more.shouldBeFalse()
                }
            }
        }
    }

    describe("the year's pace") {

        it("divides the year's books by the share of the year gone, rounded") {
            // 336 of 365 days in.
            yearPace(day("2026-12-02"), months(2026, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1)) shouldBe "20 books"
        }

        it("counts only this year's months") {
            val booksPerMonth = months(2025, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 9, 9) + months(2026, 3)

            yearPace(day("2026-06-30"), booksPerMonth) shouldBe "6 books"
        }

        it("says \"1 book\" for one") {
            yearPace(day("2026-12-31"), months(2026, 1)) shouldBe "1 book"
        }

        it("counts the days of a leap year") {
            // 55 of 366 days in: 30 books project to 199.6, where 365 days would give 199.1.
            yearPace(day("2028-02-24"), months(2028, 20, 10)) shouldBe "200 books"
        }

        context("when less than 15% of the year has gone") {

            it("is not shown, leap year or not") {
                // The 54th day is under 15% of 365 and of 366 days.
                checkAll(Exhaustive.of(day("2026-01-10"), day("2026-02-23"), day("2028-02-23"))) { today ->
                    yearPace(today, months(2026, 2, 3) + months(2028, 2, 3)).shouldBeNull()
                }
            }
        }

        context("when 15% of the year has gone") {

            it("is shown from that day, leap year or not") {
                // The 55th day is the first at 15% of 365 or of 366 days.
                checkAll(Exhaustive.of(day("2026-02-24"), day("2028-02-24"))) { today ->
                    (yearPace(today, months(2026, 2, 3) + months(2028, 2, 3)) != null).shouldBeTrue()
                }
            }
        }

        context("when the reader has finished no books this year") {

            it("is not shown") {
                yearPace(day("2026-12-02"), months(2026, 0, 0, 0) + months(2025, 4)).shouldBeNull()
            }
        }

        context("when there are no months") {

            it("is not shown") {
                yearPace(day("2026-12-02"), emptyList()).shouldBeNull()
            }
        }
    }
})
