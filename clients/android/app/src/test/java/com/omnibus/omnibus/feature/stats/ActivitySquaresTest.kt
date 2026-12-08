package com.omnibus.omnibus.feature.stats

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

private const val MIN_SIDE = 11f

/** Seven squares and six gaps of 3/11 of a square. */
private const val ROWS_IN_SIDES = 7f + 6f * 3f / 11f

class ActivitySquaresTest : DescribeSpec({

    describe("a square's side") {

        context("when the card is asked for its natural size") {

            it("is the smallest side") {
                activitySquareSide(contentHeight = 0f, fixedHeight = 80f, minSide = MIN_SIDE) shouldBe MIN_SIDE
            }
        }

        context("when the card is shorter than the chart needs") {

            it("is the smallest side") {
                activitySquareSide(contentHeight = 120f, fixedHeight = 80f, minSide = MIN_SIDE) shouldBe MIN_SIDE
            }
        }

        context("when the card is taller than the chart needs") {

            it("grows so the squares and their gaps fill what the fixed parts leave") {
                val side = activitySquareSide(contentHeight = 400f, fixedHeight = 80f, minSide = MIN_SIDE)

                side * ROWS_IN_SIDES shouldBe (320f plusOrMinus 0.01f)
            }

            it("takes the label, month labels and legend off before it grows") {
                val withMore = activitySquareSide(contentHeight = 400f, fixedHeight = 120f, minSide = MIN_SIDE)
                val withLess = activitySquareSide(contentHeight = 400f, fixedHeight = 80f, minSide = MIN_SIDE)

                (withLess - withMore) * ROWS_IN_SIDES shouldBe (40f plusOrMinus 0.01f)
            }
        }
    }

    describe("the gap between squares") {

        it("is 3/11 of a side") {
            ACTIVITY_GAP_SHARE * 11f shouldBe (3f plusOrMinus 0.0001f)
        }
    }
})
