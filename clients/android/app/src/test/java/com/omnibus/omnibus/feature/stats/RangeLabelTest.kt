package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.StatsRange
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.util.TimeZone

/** Wednesday 2 December 2026. */
private const val WED_2_DEC_2026 = 20_789L

class RangeLabelTest : DescribeSpec({

    describe("the week's label") {

        it("names the Monday the week started on") {
            rangeLabel(StatsRange.Week, WED_2_DEC_2026) shouldBe "Week of 30 Nov 2026 · to date"
        }

        context("when today is a Monday") {

            it("names today") {
                rangeLabel(StatsRange.Week, 20_514L) shouldBe "Week of 2 Mar 2026 · to date"
            }
        }

        context("when today is a Sunday") {

            it("names the Monday six days before") {
                rangeLabel(StatsRange.Week, 20_513L) shouldBe "Week of 23 Feb 2026 · to date"
            }
        }

        context("when the week started in the year before") {

            it("names the Monday in that year") {
                rangeLabel(StatsRange.Week, 20_454L) shouldBe "Week of 29 Dec 2025 · to date"
            }
        }
    }

    describe("the month's label") {

        it("names the month and year") {
            rangeLabel(StatsRange.Month, WED_2_DEC_2026) shouldBe "December 2026 · month to date"
        }
    }

    describe("the year's label") {

        it("names the year") {
            rangeLabel(StatsRange.Year, WED_2_DEC_2026) shouldBe "2026 · year to date"
        }
    }

    describe("Lifetime's label") {

        it("names everything tracked") {
            rangeLabel(StatsRange.Lifetime, WED_2_DEC_2026) shouldBe "Everything you have tracked"
        }
    }

    describe("the label in another time zone") {

        it("names the same day, whatever the device's time zone") {
            val original = TimeZone.getDefault()
            try {
                checkAll(Exhaustive.of("Pacific/Kiritimati", "America/Los_Angeles", "Asia/Kolkata", "UTC")) { zone ->
                    TimeZone.setDefault(TimeZone.getTimeZone(zone))

                    rangeLabel(StatsRange.Week, WED_2_DEC_2026) shouldBe "Week of 30 Nov 2026 · to date"
                }
            } finally {
                TimeZone.setDefault(original)
            }
        }
    }
})
