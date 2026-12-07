package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.ui.graphics.luminance
import com.omnibus.omnibus.feature.stats.MonthTone
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

class BooksByMonthColorsTest : DescribeSpec({

    describe("the bars' colors") {

        it("draws the busiest month darker than the current month, in either theme") {
            checkAll(Exhaustive.of(OmnibusPalette.Atrium, OmnibusPalette.Light)) { palette ->
                palette.barColor(MonthTone.Peak).luminance() shouldBeLessThan
                    palette.barColor(MonthTone.Current).luminance()
            }
        }
    }
})
