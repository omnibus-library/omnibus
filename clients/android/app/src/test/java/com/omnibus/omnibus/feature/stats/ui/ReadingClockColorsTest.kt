package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.ui.graphics.luminance
import com.omnibus.omnibus.feature.stats.ClockTone
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

class ReadingClockColorsTest : DescribeSpec({

    describe("the dial's tick colors") {

        it("draws a warm tick darker than the accent, in either theme") {
            checkAll(Exhaustive.of(OmnibusPalette.Atrium, OmnibusPalette.Light)) { palette ->
                palette.tickColor(ClockTone.Warm).luminance() shouldBeLessThan palette.accent.luminance()
            }
        }

        it("draws a cool tick darker than a warm one, in either theme") {
            checkAll(Exhaustive.of(OmnibusPalette.Atrium, OmnibusPalette.Light)) { palette ->
                palette.tickColor(ClockTone.Cool).luminance() shouldBeLessThan
                    palette.tickColor(ClockTone.Warm).luminance()
            }
        }
    }
})
