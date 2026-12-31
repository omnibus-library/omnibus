package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ResolvedPosition
import com.omnibus.omnibus.data.library.randomResumePoint
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class CurrentReadWidgetTest : DescribeSpec({

    fun pointAt(chapter: Int?, total: Int?, confidence: PositionConfidence) = randomResumePoint().let {
        it.copy(record = it.record.copy(resolved = ResolvedPosition(chapter, total, chapterTitle = null, percentThroughBook = null, confidence = confidence)))
    }

    describe("the chapter a card names") {
        it("is the chapter the server placed the position in, when it is sure") {
            chapterOf(pointAt(31, 45, PositionConfidence.High)) shouldBe Chapter(31, 45)
        }

        it("is none when the server is unsure of the place") {
            chapterOf(pointAt(31, 45, PositionConfidence.Low)) shouldBe null
        }

        it("is none when the server didn't count the chapters") {
            chapterOf(pointAt(31, null, PositionConfidence.High)) shouldBe null
        }

        it("is none when the position was never resolved") {
            chapterOf(randomResumePoint().let { it.copy(record = it.record.copy(resolved = null)) }) shouldBe null
        }
    }

    describe("the cards Current Read shows") {
        it("are the Continue hero's, in its order, each with its chapter") {
            val points = List(3) { randomResumePoint() }.mapIndexed { index, point ->
                point.copy(record = point.record.copy(bookUuid = point.book.uuid, resolved = ResolvedPosition(index + 1, 10, null, null, PositionConfidence.High)))
            }

            homeCardsOf(points, nowMillis = 0).map { it.chapter } shouldBe listOf(Chapter(1, 10), Chapter(2, 10), Chapter(3, 10))
        }
    }
})
