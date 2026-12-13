package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.ui.graphics.compositeOver
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.contrastRatio
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class SearchMatchStyleTest : DescribeSpec({

    fun contrastOnCard(palette: OmnibusPalette): Double {
        val style = searchMatchStyle(palette)
        return contrastRatio(style.color, style.background.compositeOver(palette.bg1))
    }

    describe("a search match on a card") {

        context("in the dark theme") {
            it("reads at 4.5:1 or more") {
                (contrastOnCard(OmnibusPalette.Atrium) >= 4.5) shouldBe true
            }
        }

        context("in the light theme") {
            it("reads at 4.5:1 or more") {
                (contrastOnCard(OmnibusPalette.Light) >= 4.5) shouldBe true
            }
        }
    }
})
